package com.uobkh.pif.common;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Feature protocol v2 sender for pif-service's one outbound feature permission: Client 360's account contact lookup
 * ({@code GET /internal/accounts/{accountNumber}/contact}). Each call gets a fresh one-minute ES256 assertion with
 * header {@code alg/typ/kid} ({@code workbench-feature+jwt}, kid {@code pif-service}) and claims iss
 * {@code workbench-feature:pif-service}, sub, aud, iat = nbf, exp, jti, method and the exact raw target; never an
 * actor, since only the gateway may forward a user. The private P-256 JWK ({@code FEATURE_SIGNING_KEY_FILE}) is read on
 * first use; a missing or unusable key, or {@code FEATURE_SERVICE_ID} other than {@code pif-service}, fails closed with
 * {@link Unavailable} and nothing is sent. This signer never takes part in verifying the portal's incoming assertions
 * (portal/PortalAssertions trusts only the pinned gateway key). Keys and assertions are never logged.
 */
@Component
public class FeatureSigner {
    public static final String HEADER = "X-Workbench-Feature-Authorization";
    static final String SERVICE_ID = "pif-service";
    private static final JOSEObjectType TYPE = new JOSEObjectType("workbench-feature+jwt");

    private final String serviceId;
    private final String signingKeyFile;
    private final Clock clock;
    private volatile ECKey signing;

    @Autowired
    public FeatureSigner(Environment env, Clock clock) {
        this(env.getProperty("FEATURE_SERVICE_ID", ""), env.getProperty("FEATURE_SIGNING_KEY_FILE", ""), clock);
    }

    public FeatureSigner(String serviceId, String signingKeyFile, Clock clock) {
        this.serviceId = serviceId;
        this.signingKeyFile = signingKeyFile;
        this.clock = clock;
    }

    /** {@code Bearer <jwt>} for this one request; throws {@link Unavailable} for anything outside the permission. */
    public String authorization(String audience, String method, String target) {
        if (!allowed(audience, method, target)) throw new Unavailable("Feature operation is not permitted");
        ECKey key = signing();
        try {
            Instant now = clock.instant();
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer("workbench-feature:" + SERVICE_ID).subject(SERVICE_ID)
                    .audience(audience).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(60))).jwtID(UUID.randomUUID().toString())
                    .claim("method", method).claim("target", target).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(TYPE).keyID(SERVICE_ID).build(),
                    claims);
            jwt.sign(new ECDSASigner(key));
            return "Bearer " + jwt.serialize();
        } catch (Exception failed) {
            throw new Unavailable("Feature authentication unavailable");
        }
    }

    /** The single outbound permission: GET one account's contact from client360, no query. */
    static boolean allowed(String audience, String method, String target) {
        return "client360".equals(audience) && "GET".equals(method) && target != null
                && target.matches("/internal/accounts/[A-Za-z0-9%._~*-]+/contact");
    }

    private synchronized ECKey signing() {
        if (signing != null) return signing;
        try {
            if (!SERVICE_ID.equals(serviceId)) throw new IllegalStateException("service id");
            ECKey key = ECKey.parse(Files.readString(Path.of(signingKeyFile)));
            if (!key.isPrivate() || !Curve.P_256.equals(key.getCurve())) throw new IllegalStateException("key");
            signing = key;
            return key;
        } catch (Exception unavailable) {
            throw new Unavailable("Feature signing credentials are not configured");
        }
    }

    /** No feature credential now; the caller treats the dependency as unavailable and retries later. */
    public static final class Unavailable extends RuntimeException {
        public Unavailable(String message) { super(message); }
    }
}
