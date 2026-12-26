package com.uobkh.workflowplatform.delegation;

import com.nimbusds.jwt.SignedJWT;
import com.uobkh.workflowplatform.common.api.ApiException;
import java.time.Duration;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import static com.uobkh.workflowplatform.delegation.DelegationAuthorization.error;

/** Tenant-specific public signing keys; never fetch an issuer/key URL supplied by a caller. */
@Component
public class DelegationEntraTokens {
    private static final java.util.regex.Pattern ACTOR=java.util.regex.Pattern.compile("entra-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    public static boolean isActor(String actor) { return actor!=null&&ACTOR.matcher(actor).matches(); }
    public record Identity(String actor, String roles) { }
    private final Environment env;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.WorkbenchRbac rbac;
    private final Map<String, JwtDecoder> decoders = new HashMap<>();
    private static final String UUID_PATTERN = "[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}";

    public DelegationEntraTokens(Environment env) {
        this.env = env;
    }

    String setting(String name) { return env.getProperty("delegation.entra." + name, "").trim(); }
    static List<String> csv(String value) { return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList(); }

    protected JwtDecoder decoder(String version, String tenant, String issuer) {
        synchronized (decoders) {
            return decoders.computeIfAbsent(version, ignored -> {
                var factory = new SimpleClientHttpRequestFactory();
                factory.setConnectTimeout(Duration.ofSeconds(3));
                factory.setReadTimeout(Duration.ofSeconds(5));
                var decoder = NimbusJwtDecoder.withJwkSetUri("https://login.microsoftonline.com/" + tenant
                        + (version.equals("1.0") ? "/discovery/keys" : "/discovery/v2.0/keys"))
                        .restOperations(new RestTemplate(factory)).build();
                decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                        new JwtTimestampValidator(Duration.ZERO), new JwtIssuerValidator(issuer)));
                return decoder;
            });
        }
    }

    public Identity verify(String header) {
        String tenant = setting("tenant-id"), audience = setting("audience"), scope = setting("scope");
        List<String> clients = csv(setting("allowed-client-ids")), versions = csv(setting("token-versions"));
        if (!tenant.matches(UUID_PATTERN) || audience.isEmpty() || scope.isEmpty() || clients.isEmpty()
                || versions.isEmpty() || !List.of("1.0", "2.0").containsAll(versions)
                || (versions.contains("1.0") && setting("v1-audience").isEmpty()))
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "DELEGATION_ENTRA_NOT_CONFIGURED", "Delegation Entra configuration is incomplete");
        if (header == null || !header.startsWith("Bearer ") || header.length() > 32768)
            throw error(HttpStatus.UNAUTHORIZED, "DELEGATION_TOKEN_REQUIRED", "An Entra user access token is required");
        try {
            String token = header.substring(7);
            String version = SignedJWT.parse(token).getJWTClaimsSet().getStringClaim("ver");
            if (!versions.contains(version)) throw new IllegalArgumentException();
            String issuer = version.equals("1.0") ? "https://sts.windows.net/" + tenant + "/"
                    : "https://login.microsoftonline.com/" + tenant + "/v2.0";
            Jwt jwt = decoder(version, tenant, issuer).decode(token);
            List<String> audiences = version.equals("1.0") ? List.of(audience, setting("v1-audience")) : List.of(audience);
            String oid = jwt.getClaimAsString("oid");
            if (!issuer.equals(jwt.getClaimAsString("iss")) || !version.equals(jwt.getClaimAsString("ver"))
                    || !tenant.equals(jwt.getClaimAsString("tid")) || Collections.disjoint(jwt.getAudience(), audiences)
                    || jwt.getExpiresAt() == null || jwt.getIssuedAt() == null || oid == null || !oid.matches(UUID_PATTERN)
                    || "app".equals(jwt.getClaimAsString("idtyp"))) throw new IllegalArgumentException();
            String scopes = jwt.getClaimAsString("scp");
            String requiredScope = scope.substring(scope.lastIndexOf('/') + 1);
            if (scopes == null || !Arrays.asList(scopes.split("\\s+")).contains(requiredScope)
                    || !clients.contains(jwt.getClaimAsString(version.equals("1.0") ? "appid" : "azp")))
                throw error(HttpStatus.FORBIDDEN, "DELEGATION_TOKEN_FORBIDDEN", "A permitted Entra user token with the API scope is required");
            String actor="entra-" + tenant.toLowerCase(Locale.ROOT) + "-" + oid.toLowerCase(Locale.ROOT);
            if (rbac == null) throw error(HttpStatus.SERVICE_UNAVAILABLE, "RBAC_UNAVAILABLE", "Workbench RBAC is unavailable");
            Set<String> roles = new TreeSet<>(rbac.context(actor).roles());
            if (roles.contains("superadmin")) roles.add("sup");
            return new Identity(actor, String.join(",", roles));
        } catch (ApiException e) { throw e; }
        catch (Exception e) {
            throw error(HttpStatus.UNAUTHORIZED, "DELEGATION_TOKEN_INVALID", "Invalid or expired Entra access token");
        }
    }
}
