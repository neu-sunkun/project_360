package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.shared.*;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.core.env.*;
import org.springframework.mock.web.*;

/** Fixture JWKS served from a loopback HttpServer; tokens are signed with a throwaway P-256 key. */
class ServiceTokenVerifierTest {
  static final String SERVICE = "pif-service", WORKLOAD = "system:serviceaccount:dev:pif-service";
  HttpServer server;
  ECKey signing;
  AtomicInteger keyReads = new AtomicInteger();
  ServiceTokenVerifier verifier;

  @BeforeEach
  void setup() throws Exception {
    signing = new ECKeyGenerator(Curve.P_256).keyID("fixture-key").generate();
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/api/service-auth/jwks.json", exchange -> {
      keyReads.incrementAndGet();
      byte[] body = new JWKSet(signing.toPublicJWK()).toString().getBytes();
      exchange.sendResponseHeaders(200, body.length);
      try (var output = exchange.getResponseBody()) { output.write(body); }
    });
    server.start();
    verifier = new ServiceTokenVerifier(env(settings()));
  }

  @AfterEach
  void close() { server.stop(0); }

  String origin() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

  Map<String, Object> settings() {
    return new HashMap<>(Map.of("SERVICE_AUTH_ISSUER", "fixture-issuer", "SERVICE_AUTH_GATEWAY_URL", origin(),
        "SERVICE_AUTH_TRANSPORT", "insecure-http-test", "SERVICE_AUTH_HTTP_TEST_NAMESPACE", "dev",
        "SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS", origin(),
        "PIF_DIRECTORY_CALLER_SERVICE", SERVICE, "PIF_DIRECTORY_CALLER_WORKLOAD", WORKLOAD));
  }

  static Env env(Map<String, Object> values) {
    var source = new StandardEnvironment();
    source.getPropertySources().addFirst(new MapPropertySource("fixture", values));
    return new Env(source);
  }

  static JWTClaimsSet.Builder claims() {
    Instant now = Instant.now();
    return new JWTClaimsSet.Builder().issuer("fixture-issuer").subject(SERVICE).audience("mastersearch")
        .issueTime(Date.from(now)).notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
        .jwtID(UUID.randomUUID().toString()).claim("scope", "pif.directory.service").claim("workload", WORKLOAD);
  }

  String sign(JWTClaimsSet.Builder claims) throws Exception { return sign(claims, signing, ServiceTokenVerifier.TYPE); }

  String sign(JWTClaimsSet.Builder claims, ECKey key, JOSEObjectType type) throws Exception {
    var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(type).keyID(signing.getKeyID()).build(), claims.build());
    token.sign(new ECDSASigner(key));
    return "Bearer " + token.serialize();
  }

  MockHttpServletRequest request(String authorization) {
    var request = new MockHttpServletRequest("GET", "/internal/pif/dealers");
    if (authorization != null) request.addHeader(ServiceTokenVerifier.HEADER, authorization);
    return request;
  }

  int status(Runnable call) { return assertThrows(ApiException.class, call::run).status; }

  @Test
  void acceptsTheConfiguredPifCallerAndCachesTheGatewayKeys() throws Exception {
    assertEquals(SERVICE, verifier.verifyPifDirectory(request(sign(claims()))));
    assertEquals(SERVICE, verifier.verifyPifDirectory(request(sign(claims().claim("scope", "other pif.directory.service")))));
    assertEquals(1, keyReads.get(), "JWKS is cached between verifications");
  }

  @Test
  void rejectsWrongAudienceScopeSubjectWorkloadIssuerAndTiming() throws Exception {
    Map<String, JWTClaimsSet.Builder> cases = new LinkedHashMap<>();
    cases.put("audience", claims().audience("case-api"));
    cases.put("two audiences", claims().audience(List.of("mastersearch", "case-api")));
    cases.put("scope", claims().claim("scope", "case.pif-intake.service"));
    cases.put("scope prefix", claims().claim("scope", "pif.directory.service.extra"));
    cases.put("no scope", claims().claim("scope", null));
    cases.put("subject", claims().subject("case-api"));
    cases.put("kubernetes subject", claims().subject(WORKLOAD));
    cases.put("workload", claims().claim("workload", "system:serviceaccount:dev:other-service"));
    cases.put("no workload", claims().claim("workload", null));
    cases.put("issuer", claims().issuer("untrusted"));
    cases.put("expired", claims().expirationTime(Date.from(Instant.now().minusSeconds(1))));
    cases.put("not yet valid", claims().notBeforeTime(Date.from(Instant.now().plusSeconds(30))));
    cases.put("lifetime", claims().expirationTime(Date.from(Instant.now().plusSeconds(300))));
    cases.put("no jti", claims().jwtID(null));
    for (var entry : cases.entrySet()) {
      String token = sign(entry.getValue());
      assertEquals(401, status(() -> verifier.verifyPifDirectory(request(token))), entry.getKey());
    }
  }

  @Test
  void rejectsMissingMalformedForgedAndNonServiceTokens() throws Exception {
    for (String header : Arrays.asList(null, "", "Bearer", "Bearer not-a-jwt", sign(claims()).substring(7),
        "Basic " + sign(claims()).substring(7), "Bearer " + "a".repeat(16400)))
      assertEquals(401, status(() -> verifier.verifyPifDirectory(request(header))), String.valueOf(header).substring(0, Math.min(20, String.valueOf(header).length())));
    String forged = sign(claims(), new ECKeyGenerator(Curve.P_256).generate(), ServiceTokenVerifier.TYPE);
    assertEquals(401, status(() -> verifier.verifyPifDirectory(request(forged))));
    String userToken = sign(claims(), signing, JOSEObjectType.JWT);
    assertEquals(401, status(() -> verifier.verifyPifDirectory(request(userToken))));
    var request = request(null);
    request.addHeader("Authorization", sign(claims()));
    assertEquals(401, status(() -> verifier.verifyPifDirectory(request)), "Only X-Service-Authorization carries the credential");
  }

  @Test
  void unknownKeyIdIsRejectedAndRefreshIsRateLimited() throws Exception {
    var other = new ECKeyGenerator(Curve.P_256).keyID("rotated-away").generate();
    var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(ServiceTokenVerifier.TYPE).keyID("rotated-away").build(), claims().build());
    token.sign(new ECDSASigner(other));
    for (int i = 0; i < 3; i++) assertEquals(401, status(() -> verifier.verifyPifDirectory(request("Bearer " + token.serialize()))));
    assertEquals(1, keyReads.get());
  }

  @Test
  void failsClosedWhenNotConfiguredOrTheGatewayIsUnavailable() throws Exception {
    String valid = sign(claims());
    var unconfigured = new ServiceTokenVerifier(env(Map.of()));
    assertFalse(unconfigured.configured());
    assertEquals(503, status(() -> unconfigured.verifyPifDirectory(request(valid))));
    for (String missing : List.of("SERVICE_AUTH_ISSUER", "SERVICE_AUTH_GATEWAY_URL", "PIF_DIRECTORY_CALLER_SERVICE",
        "PIF_DIRECTORY_CALLER_WORKLOAD", "SERVICE_AUTH_HTTP_TEST_NAMESPACE", "SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS")) {
      var values = settings();
      values.remove(missing);
      var partial = new ServiceTokenVerifier(env(values));
      assertFalse(partial.configured(), missing);
      assertEquals(503, status(() -> partial.verifyPifDirectory(request(valid))), missing);
    }
    var values = settings();
    values.remove("SERVICE_AUTH_TRANSPORT");
    assertFalse(new ServiceTokenVerifier(env(values)).configured(), "Plain HTTP is rejected under the default tls transport");
    values = settings();
    values.put("SERVICE_AUTH_HTTP_TEST_NAMESPACE", "uat");
    assertFalse(new ServiceTokenVerifier(env(values)).configured(), "HTTP testing is dev-only");
    values = settings();
    values.put("PIF_DIRECTORY_CALLER_WORKLOAD", "pif-service");
    assertFalse(new ServiceTokenVerifier(env(values)).configured(), "Workload must be a service-account subject");
    values = settings();
    values.put("SERVICE_AUTH_TRANSPORT", "tls");
    values.put("SERVICE_AUTH_GATEWAY_URL", "https://gateway.example.invalid");
    assertTrue(new ServiceTokenVerifier(env(values)).configured());

    server.stop(0);
    assertEquals(503, status(() -> verifier.verifyPifDirectory(request(valid))), "JWKS unreachable");
    assertEquals(503, status(() -> verifier.verifyPifDirectory(request(valid))), "Still unavailable while refresh is rate limited");
  }
}
