package com.workbench.security;

import com.nimbusds.jwt.SignedJWT;
import com.workbench.shared.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
public class TokenVerifier {
  private final Env env;
  private final Map<String, NimbusJwtDecoder> decoders = new ConcurrentHashMap<>();

  record Provider(
      String name,
      String issuer,
      String keys,
      List<String> audiences,
      String version,
      String tenant) {}

  public TokenVerifier(Env env) {
    this.env = env;
    String role = env.get("ENTRA_DEV_DEFAULT_ROLE");
    if (!role.isBlank() && (!"sup".equals(role) || !"development".equals(env.get("NODE_ENV"))))
      throw new IllegalStateException("ENTRA_DEV_DEFAULT_ROLE=sup is development-only");
  }

  List<Provider> providers() {
    List<Provider> result = new ArrayList<>();
    List<String> enabled =
        env.list("AUTH_PROVIDERS", "entra").stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
    if (enabled.contains("entra")) {
      String tenant = env.get("ENTRA_TENANT_ID");
      for (String version : env.list("ENTRA_API_TOKEN_VERSIONS", "2.0")) {
        if (!List.of("1.0", "2.0").contains(version))
          throw new IllegalStateException("Invalid Entra token version configuration");
        if (!tenant.isEmpty()) {
          if ("2.0".equals(version))
            result.add(
                new Provider(
                    "entra",
                    env.get(
                        "ENTRA_ISSUER", "https://login.microsoftonline.com/" + tenant + "/v2.0"),
                    env.get(
                        "ENTRA_JWKS_URI",
                        "https://login.microsoftonline.com/" + tenant + "/discovery/v2.0/keys"),
                    List.of(env.get("ENTRA_API_AUDIENCE")),
                    version,
                    tenant));
          else if (!env.get("ENTRA_API_V1_AUDIENCE").isEmpty()
              && !env.get("ENTRA_API_AUDIENCE").isEmpty())
            result.add(
                new Provider(
                    "entra",
                    "https://sts.windows.net/" + tenant + "/",
                    "https://login.microsoftonline.com/" + tenant + "/discovery/keys",
                    List.of(env.get("ENTRA_API_V1_AUDIENCE"), env.get("ENTRA_API_AUDIENCE")),
                    version,
                    tenant));
        }
      }
      if (env.list("ENTRA_API_TOKEN_VERSIONS", "2.0").contains("1.0")
          && (env.get("ENTRA_API_V1_AUDIENCE").isBlank()
              || env.get("ENTRA_API_AUDIENCE").isBlank()))
        result.removeIf(p -> p.name.equals("entra"));
    }
    if (enabled.contains("keycloak")) {
      String base =
          env.get("KEYCLOAK_BASE_URL") + "/realms/" + env.get("KEYCLOAK_REALM", "workbench");
      result.add(
          new Provider(
              "keycloak",
              env.get("KEYCLOAK_ISSUER", base),
              env.get("KEYCLOAK_JWKS_URI", base + "/protocol/openid-connect/certs"),
              List.of(env.get("KEYCLOAK_API_AUDIENCE")),
              null,
              null));
    }
    return result;
  }

  public User verify(String token, boolean delegated) {
    try {
      String issuer = SignedJWT.parse(token).getJWTClaimsSet().getIssuer();
      Provider provider =
          providers().stream()
              .filter(p -> p.issuer.equals(issuer) && !p.audiences.contains(""))
              .findFirst()
              .orElseThrow();
      NimbusJwtDecoder decoder =
          decoders.computeIfAbsent(
              provider.issuer,
              k -> {
                NimbusJwtDecoder d = NimbusJwtDecoder.withJwkSetUri(provider.keys).build();
                d.setJwtValidator(
                    new org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator<>(
                        new JwtTimestampValidator(java.time.Duration.ZERO),
                        new JwtIssuerValidator(provider.issuer)));
                return d;
              });
      Jwt jwt = decoder.decode(token);
      Map<String, Object> claims = jwt.getClaims();
      if (Collections.disjoint(jwt.getAudience(), provider.audiences))
        throw new IllegalArgumentException();
      if ("entra".equals(provider.name)
          && (!provider.version.equals(claims.get("ver"))
              || !provider.tenant.equals(claims.get("tid")))) throw new IllegalArgumentException();
      Object roleValue =
          claims.getOrDefault("roles", Json.object(claims.get("realm_access")).get("roles"));
      List<String> roles = Json.array(roleValue).stream().map(Json::text).toList();
      if (delegated && "entra".equals(provider.name)) {
        String scope = env.get("ENTRA_API_SCOPE");
        List<String> allowed = env.list("ENTRA_ALLOWED_CLIENT_IDS", "");
        if (scope.isEmpty() || allowed.isEmpty())
          throw new ApiException(503, "Entra API access configuration is incomplete");
        String required = scope.substring(scope.lastIndexOf('/') + 1);
        Object scp = claims.get("scp");
        if (claims.get("oid") == null || !(scp instanceof String))
          throw new ApiException(403, "A delegated Entra user access token is required");
        if (!Arrays.asList(Json.text(scp).split("\\s+")).contains(required))
          throw new ApiException(403, "Required workbench API scope is missing");
        if (!allowed.contains(
            Json.text(claims.get("1.0".equals(provider.version) ? "appid" : "azp"))))
          throw new ApiException(403, "Entra client is not permitted to call this API");
        if ("sup".equals(env.get("ENTRA_DEV_DEFAULT_ROLE"))) {
          roles = new ArrayList<>(roles);
          if (!roles.contains("sup")) roles.add("sup");
        }
      }
      String key =
          claims.get("sid") != null
              ? Json.text(claims.get("sid"))
              : Json.sha256(
                  issuer + "|" + claims.get("sub") + "|" + jwt.getIssuedAt().getEpochSecond());
      String username = null;
      for (String name : List.of("preferred_username", "upn", "email", "unique_name")) {
        if (claims.get(name) != null) {
          username = Json.text(claims.get(name));
          break;
        }
      }
      return new User(
          provider.name,
          Json.text(claims.getOrDefault("oid", claims.get("sub"))),
          Json.nullableText(claims.get("name")),
          username,
          roles,
          claims,
          key);
    } catch (ApiException e) {
      throw e;
    } catch (Exception e) {
      throw new ApiException(401, "Invalid, expired, or revoked session");
    }
  }

  public User mock() {
    return new User(
        "bypass",
        "00000000-bypass-user-0000-000000000000",
        env.get("BYPASS_USER_NAME", "Local Dev User"),
        env.get("BYPASS_USER_UPN", "dev@localhost"),
        env.list("BYPASS_USER_ROLES", "sup"),
        Json.map("bypass", true),
        "bypass");
  }
}
