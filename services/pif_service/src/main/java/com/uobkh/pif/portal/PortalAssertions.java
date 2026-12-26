package com.uobkh.pif.portal;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jwt.SignedJWT;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Feature protocol v2 receiver snapshot: only Gateway may assert a portal actor. */
@Component
public class PortalAssertions {
    public static final String HEADER="X-Workbench-Feature-Authorization";
    private static final JOSEObjectType TYPE=new JOSEObjectType("workbench-feature+jwt");
    private final Environment env;
    private final JsonMapper json;
    private volatile ECKey gatewayKey;
    public PortalAssertions(Environment env,JsonMapper json) { this.env=env;this.json=json; }
    private synchronized ECKey trust() {
        if(gatewayKey!=null)return gatewayKey;
        try {
            var document=json.readTree(Files.readString(Path.of(env.getRequiredProperty("FEATURE_TRUST_FILE"))));
            var key=ECKey.parse(json.writeValueAsString(document.path("gateway")));
            if(key.isPrivate() || !Curve.P_256.equals(key.getCurve()))throw new IllegalArgumentException();
            gatewayKey=key;return key;
        } catch(Exception invalid) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"FEATURE_CHANNEL_NOT_CONFIGURED","Gateway public trust is not configured");
        }
    }
    public JsonNode authenticate(HttpServletRequest request) {
        try {
            if(request.getHeader(GatewayAuthentication.KEY)!=null || request.getHeader(GatewayAuthentication.IDENTITY)!=null)
                throw new IllegalArgumentException();
            var headers=Collections.list(request.getHeaders(HEADER));
            if(headers.size()!=1 || !headers.getFirst().startsWith("Bearer ") || headers.getFirst().length()>16000)
                throw new IllegalArgumentException();
            var key=trust();var jwt=SignedJWT.parse(headers.getFirst().substring(7));var h=jwt.getHeader();
            if(!JWSAlgorithm.ES256.equals(h.getAlgorithm()) || !TYPE.equals(h.getType()) || !"gateway".equals(h.getKeyID())
                    || !Set.of("alg","typ","kid").containsAll(h.toJSONObject().keySet())
                    || !jwt.verify(new ECDSAVerifier(key)))throw new IllegalArgumentException();
            var claims=jwt.getJWTClaimsSet();
            Instant now=Instant.now(),issued=claims.getIssueTime().toInstant(),expires=claims.getExpirationTime().toInstant();
            String path=request.getRequestURI(),target=path+(request.getQueryString()==null?"":"?"+request.getQueryString());
            if(!"workbench-feature:gateway".equals(claims.getIssuer()) || !"gateway".equals(claims.getSubject())
                    || !List.of("pif-service").equals(claims.getAudience()) || claims.getJWTID()==null
                    || issued.isAfter(now.plusSeconds(5)) || claims.getNotBeforeTime().toInstant().isAfter(now.plusSeconds(5))
                    || !expires.isAfter(now) || !expires.isAfter(issued) || expires.isAfter(issued.plusSeconds(60))
                    || !request.getMethod().equals(claims.getStringClaim("method")) || !target.equals(claims.getStringClaim("target")))
                throw new IllegalArgumentException();
            String lower=path.toLowerCase(Locale.ROOT);
            if(lower.matches(".*%(2f|5c|2e|3b).*" ) || path.contains("\\") || path.contains(";") || path.contains("//") || path.contains("..")
                    || !Set.of("GET","HEAD","POST","PUT").contains(request.getMethod()))throw new IllegalArgumentException();
            String application=path.startsWith("/api/portal/tr/")?"pif-tr":path.startsWith("/api/portal/eam/")?"pif-eam":"";
            if(application.isEmpty() || !(claims.getClaim("actor") instanceof Map<?,?> actor)
                    || !application.equals(actor.get("application")))throw new IllegalArgumentException();
            return json.valueToTree(actor);
        } catch(ApiException rejected) { throw rejected; }
        catch(Exception invalid) {
            throw new ApiException(HttpStatus.UNAUTHORIZED,"SIGNED_FEATURE_AUTHENTICATION_REQUIRED","Signed feature authentication required");
        }
    }
}
