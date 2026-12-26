package com.uobkh.workflowplatform.serviceoperation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.SignedJWT;
import com.uobkh.workflowplatform.common.api.ApiException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class UserProofVerifier {
    public static final String HEADER = "X-Workbench-User-Proof";
    private static final String TYPE = "workbench-user-proof+jwt";
    private static final Set<String> APPLICATIONS = Set.of("pif-tr", "pif-eam", "workbench");
    private final String trustFile;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public UserProofVerifier(@Value("${workflow-task-delegation.gateway-trust-file:}") String trustFile,
                             ObjectMapper json, JdbcTemplate jdbc, Clock clock) {
        this.trustFile = trustFile;
        this.json = json;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public UserProof verify(String headerValue) {
        if (headerValue == null || headerValue.length() > 16000 || !headerValue.startsWith("Bearer ")
                || headerValue.length() == 7) throw required();
        var key = gatewayKey();
        try {
            var token = SignedJWT.parse(headerValue.substring(7));
            var header = token.getHeader();
            if (!header.getIncludedParams().equals(Set.of("alg", "typ", "kid"))
                    || !JWSAlgorithm.ES256.equals(header.getAlgorithm())
                    || header.getType() == null || !TYPE.equals(header.getType().toString())
                    || !"gateway".equals(header.getKeyID())
                    || !token.verify(new ECDSAVerifier(key))) throw required();
            var claims = token.getJWTClaimsSet();
            if (!"workbench-feature:gateway".equals(claims.getIssuer()) || !"gateway".equals(claims.getSubject())
                    || !List.of("workflow-service").equals(claims.getAudience())) throw required();
            var issued = claims.getIssueTime().toInstant();
            var notBefore = claims.getNotBeforeTime().toInstant();
            var expires = claims.getExpirationTime().toInstant();
            var now = clock.instant();
            if (!notBefore.equals(issued) || issued.isAfter(now.plusSeconds(5))
                    || !expires.isAfter(issued) || expires.isAfter(issued.plusSeconds(60))) throw required();
            Map<String, Object> action = claims.getJSONObjectClaim("action");
            var signedAction = new Action(claim(action, "method"), claim(action, "target"));
            Map<String, Object> actor = claims.getJSONObjectClaim("actor");
            String application = claim(actor, "application");
            if (!APPLICATIONS.contains(application)) throw required();
            String canonicalActor = "entra-" + uuid(claim(actor, "tid")) + "-" + uuid(claim(actor, "oid"));
            String jti = uuid(claims.getJWTID());
            if (!expires.isAfter(now)) throw new ApiException(HttpStatus.UNAUTHORIZED, "USER_PROOF_EXPIRED",
                    "The user proof has expired");
            return new UserProof(jti, canonicalActor, application, expires, signedAction);
        } catch (ApiException failure) {
            throw failure;
        } catch (Exception invalid) {
            throw required();
        }
    }

    private ECKey gatewayKey() {
        if (!trustFile.isBlank()) {
            try {
                var entry = json.readTree(Path.of(trustFile).toFile()).get("gateway");
                var key = ECKey.parse(entry.toString());
                if (Curve.P_256.equals(key.getCurve()) && !key.isPrivate()) return key;
            } catch (Exception unavailable) {
                // Report only the configuration problem.
            }
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "USER_PROOF_NOT_CONFIGURED",
                "The Gateway user proof trust file is unavailable");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void consume(UserProof proof) {
        jdbc.update("DELETE FROM application.used_user_proof WHERE expires_at < ?",
                OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        try {
            jdbc.update("INSERT INTO application.used_user_proof(jti, expires_at) VALUES (?, ?)", proof.jti(),
                    OffsetDateTime.ofInstant(proof.expiresAt().plusSeconds(300), ZoneOffset.UTC));
        } catch (DuplicateKeyException replay) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "USER_PROOF_REPLAYED", "The user proof was already used");
        }
    }

    private static String claim(Map<String, Object> object, String key) {
        if (object == null || !(object.get(key) instanceof String value) || value.isBlank()) throw required();
        return value;
    }

    private static String uuid(String value) {
        String canonical = UUID.fromString(value).toString();
        if (!canonical.equalsIgnoreCase(value)) throw required();
        return canonical;
    }

    private static ApiException required() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "USER_PROOF_REQUIRED", "A valid Gateway user proof is required");
    }

    public record Action(String method, String target) {
        public boolean targetsReference(String reference) {
            if (reference == null || reference.isBlank()) return false;
            try {
                var uri = java.net.URI.create(target);
                String path = uri.getRawPath();
                return !uri.isAbsolute() && uri.getRawAuthority() == null && path != null && path.startsWith("/")
                        && java.util.Arrays.asList(path.split("/")).contains(reference);
            } catch (IllegalArgumentException invalid) {
                return false;
            }
        }
    }

    public record UserProof(String jti, String actor, String application, Instant expiresAt, Action action) { }
}
