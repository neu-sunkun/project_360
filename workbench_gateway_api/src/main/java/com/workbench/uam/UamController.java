package com.workbench.uam;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/uam")
public class UamController {
  final Env env;
  final ModuleRegistry registry;
  final ECKey key;

  public UamController(Env env, ModuleRegistry registry) {
    this.env = env;
    this.registry = registry;
    try {
      if (!env.get("UAM_HOST_SIGNING_JWK").isEmpty()) {
        ECKey configured = ECKey.parse(env.get("UAM_HOST_SIGNING_JWK"));
        if (!configured.getCurve().equals(Curve.P_256) || !configured.isPrivate())
          throw new IllegalArgumentException();
        key =
            configured.getKeyID() != null
                ? configured
                : new ECKey.Builder(configured)
                    .keyID(configured.computeThumbprint().toString())
                    .build();
      } else
        key =
            env.get("NODE_ENV").equals("production")
                ? null
                : new ECKeyGenerator(Curve.P_256)
                    .keyID("workbench-dev-" + UUID.randomUUID())
                    .generate();
    } catch (Exception e) {
      throw new IllegalStateException("UAM signing key configuration invalid");
    }
  }

  @GetMapping("/jwks.json")
  public Object jwks(HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    if (key == null) return Json.map("keys", List.of());
    Map<String, Object> publicKey = new LinkedHashMap<>(key.toPublicJWK().toJSONObject());
    publicKey.put("alg", "ES256");
    publicKey.put("use", "sig");
    return Json.map("keys", List.of(publicKey));
  }

  @PostMapping("/host-token")
  public Object token(HttpServletRequest request, HttpServletResponse response) {
    User user = User.from(request);
    boolean visible =
        registry.all(user).stream()
            .anyMatch(
                m ->
                    "uam".equals(m.get("key"))
                        && (!m.containsKey("roles")
                            || Json.array(m.get("roles")).stream()
                                .anyMatch(r -> user.has(Json.text(r)))));
    if (!visible)
      throw new ApiException(403, "The UAM Customer Portal is not available to this user.");
    List<String> scopes =
        env.list("UAM_HOST_TOKEN_SCOPES", "bulk.submit,bulk.read").stream().distinct().toList();
    if (key == null || scopes.isEmpty())
      throw new ApiException(503, "UAM host token signing is not configured.");
    try {
      Date now = new Date();
      JWTClaimsSet claims =
          new JWTClaimsSet.Builder()
              .issuer(env.get("UAM_HOST_ISSUER", "workbench-local"))
              .audience("uam")
              .subject(user.ownerKey())
              .jwtID(UUID.randomUUID().toString())
              .issueTime(now)
              .expirationTime(new Date(now.getTime() + 60_000))
              .claim("scope", scopes)
              .build();
      SignedJWT token =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.ES256)
                  .type(JOSEObjectType.JWT)
                  .keyID(key.getKeyID())
                  .build(),
              claims);
      token.sign(new ECDSASigner(key));
      response.setHeader("Cache-Control", "no-store");
      return Json.map(
          "token",
          token.serialize(),
          "expiresIn",
          60,
          "apiBase",
          env.get("UAM_API_BASE_URL", "http://127.0.0.1:3000/uam/v1"));
    } catch (Exception e) {
      throw new ApiException(503, "UAM host token signing is unavailable");
    }
  }
}
