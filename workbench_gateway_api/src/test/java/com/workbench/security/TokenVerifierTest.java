package com.workbench.security;

import static org.junit.jupiter.api.Assertions.*;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.shared.*;
import java.net.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.core.env.*;

class TokenVerifierTest {
  static final String TENANT = "11111111-1111-4111-8111-111111111111",
      OID = "22222222-2222-4222-8222-222222222222",
      CLIENT = "33333333-3333-4333-8333-333333333333";
  static RSAKey key;
  static HttpServer server;
  static String keys;

  @BeforeAll
  static void start() throws Exception {
    key = new RSAKeyGenerator(2048).keyID("fixture-key").generate();
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/keys",
        exchange -> {
          byte[] json =
              Json.encode(Json.map("keys", List.of(key.toPublicJWK().toJSONObject())))
                  .getBytes(java.nio.charset.StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, json.length);
          exchange.getResponseBody().write(json);
          exchange.close();
        });
    server.start();
    keys = "http://127.0.0.1:" + server.getAddress().getPort() + "/keys";
  }

  @AfterAll
  static void stop() {
    server.stop(0);
  }

  Env environment(Map<String, Object> changes) {
    Map<String, Object> settings =
        Json.map(
            "AUTH_PROVIDERS",
            "entra",
            "ENTRA_TENANT_ID",
            TENANT,
            "ENTRA_API_AUDIENCE",
            CLIENT,
            "ENTRA_API_V1_AUDIENCE",
            "api://" + CLIENT,
            "ENTRA_API_SCOPE",
            "api://" + CLIENT + "/access",
            "ENTRA_ALLOWED_CLIENT_IDS",
            CLIENT,
            "ENTRA_API_TOKEN_VERSIONS",
            "1.0,2.0",
            "ENTRA_JWKS_URI",
            keys,
            "ENTRA_DEV_DEFAULT_ROLE",
            "");
    settings.putAll(changes);
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture", settings));
    return new Env(environment);
  }

  TokenVerifier verifier(Env env) {
    return new TokenVerifier(env) {
      @Override
      List<Provider> providers() {
        return super.providers().stream()
            .map(
                p ->
                    new Provider(
                        p.name(), p.issuer(), keys, p.audiences(), p.version(), p.tenant()))
            .toList();
      }
    };
  }

  String token(String version, Map<String, Object> changes) throws Exception {
    long now = System.currentTimeMillis();
    Map<String, Object> claims =
        Json.map(
            "iss",
            version.equals("1.0")
                ? "https://sts.windows.net/" + TENANT + "/"
                : "https://login.microsoftonline.com/" + TENANT + "/v2.0",
            "sub",
            "fixture-subject",
            "oid",
            OID,
            "tid",
            TENANT,
            "ver",
            version,
            "aud",
            version.equals("1.0") ? "api://" + CLIENT : CLIENT,
            "iat",
            now / 1000,
            "exp",
            now / 1000 + 600,
            "name",
            "Fixture User",
            "preferred_username",
            "fixture@example.invalid",
            "roles",
            List.of("tr"),
            "scp",
            "access",
            version.equals("1.0") ? "appid" : "azp",
            CLIENT);
    claims.putAll(changes);
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
            JWTClaimsSet.parse(claims));
    jwt.sign(new RSASSASigner(key));
    return jwt.serialize();
  }

  @Test
  void signedV1AndV2PreserveIdentityAndDelegatedAccess() throws Exception {
    TokenVerifier verifier = verifier(environment(Json.map()));
    for (String version : List.of("1.0", "2.0")) {
      User user = verifier.verify(token(version, Json.map()), true);
      assertEquals(OID, user.oid());
      assertEquals("entra", user.provider());
      assertEquals(List.of("tr"), user.roles());
    }
    assertEquals(OID, verifier.verify(token("1.0", Json.map("aud", CLIENT)), true).oid());
  }

  @Test
  void signatureIssuerAudienceTenantScopeClientAndVersionAreValidated() throws Exception {
    TokenVerifier verifier = verifier(environment(Json.map()));
    for (Map<String, Object> claims :
        List.of(
            Json.map("iss", "https://untrusted.invalid/"),
            Json.map("aud", "wrong-api"),
            Json.map("tid", OID),
            Json.map("scp", "other"),
            Json.map("azp", OID),
            Json.map("ver", "1.0"),
            Json.map("exp", 1))) {
      String jwt = token("2.0", claims);
      assertThrows(ApiException.class, () -> verifier.verify(jwt, true));
    }
    String jwt = token("2.0", Json.map());
    String[] pieces = jwt.split("\\.");
    String forged =
        pieces[0]
            + "."
            + Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                    Json.encode(
                            Json.map(
                                "iss",
                                "https://login.microsoftonline.com/" + TENANT + "/v2.0",
                                "oid",
                                "forged"))
                        .getBytes())
            + "."
            + pieces[2];
    assertThrows(ApiException.class, () -> verifier.verify(forged, true));
  }

  @Test
  void appOnlyTokensCannotBecomeInteractiveUsersAndDevRolesStayLocal() throws Exception {
    Map<String, Object> app = Json.map("scp", null, "roles", List.of("notifications.publish"));
    String jwt = token("2.0", app);
    assertThrows(ApiException.class, () -> verifier(environment(Json.map())).verify(jwt, true));
    assertNotNull(verifier(environment(Json.map())).verify(jwt, false));
    assertThrows(
        IllegalStateException.class,
        () ->
            new TokenVerifier(
                environment(Json.map("ENTRA_DEV_DEFAULT_ROLE", "sup", "NODE_ENV", "production"))));
    User user =
        verifier(environment(Json.map("ENTRA_DEV_DEFAULT_ROLE", "sup", "NODE_ENV", "development")))
            .verify(token("2.0", Json.map()), true);
    assertTrue(user.has("sup", "SUP"));
  }

  @Test
  void sessionOwnershipAndStreamValidationDoNotRefreshIdleActivity() {
    Env env = environment(Json.map("REDIS_URL", ""));
    Sessions sessions = new Sessions(env);
    User user =
        new User(
            "entra",
            OID,
            "Fixture",
            "fixture@example.invalid",
            List.of("tr"),
            Json.map(),
            "token-subject");
    Map<String, Object> session = sessions.authenticate(user, null, false);
    String id = Json.text(session.get("sessionId"));
    Object activity = session.get("lastActivityAt");
    assertEquals(activity, sessions.authenticate(user, id, true).get("lastActivityAt"));
    User other =
        new User(
            "entra",
            CLIENT,
            "Other",
            "other@example.invalid",
            List.of("sup"),
            Json.map(),
            "another-token");
    assertThrows(ApiException.class, () -> sessions.authenticate(other, id, false));
    sessions.revoke(id);
    assertThrows(ApiException.class, () -> sessions.authenticate(user, id, true));
    assertThrows(ApiException.class, () -> sessions.authenticate(user, id, false));
  }
}
