package com.workbench.security;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import com.workbench.shared.*;
import java.net.URI;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.*;
import org.springframework.mock.web.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.context.request.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServiceTokensTest {
  @TempDir Path directory;
  ECKey key;ServiceTokens tokens;KubernetesWorkloads workloads;
  MockEnvironment environment;
  static final String SUBJECT="system:serviceaccount:dev:case-api";
  @BeforeEach void setup()throws Exception {
    key=new ECKeyGenerator(Curve.P_256).keyID("fixture-current").generate();
    Path signing=directory.resolve("signing.json"),clients=directory.resolve("clients.json");
    Files.writeString(signing,key.toJSONString());
    var registry=Map.of(SUBJECT,Map.of("service","case-api","grants",Map.of("workbench-api",List.of("rbac.identity","case-results.publish"))),
        "system:serviceaccount:dev:reporting",Map.of("service","reporting","grants",Map.of("reports",List.of("reports.publish"))));
    Files.writeString(clients,Json.encode(registry));
    environment=new MockEnvironment().withProperty("SERVICE_AUTH_MODE","jwt").withProperty("SERVICE_JWT_ISSUER","fixture-issuer")
        .withProperty("SERVICE_JWT_SIGNING_KEY_FILE",signing.toString()).withProperty("SERVICE_JWT_CLIENTS_FILE",clients.toString());
    tokens=new ServiceTokens(new Env(environment));workloads=mock(KubernetesWorkloads.class);
    when(workloads.review("fixture-workload")).thenReturn(new KubernetesWorkloads.Identity(SUBJECT,"pod-fixture"));
  }
  @AfterEach void cleanup(){RequestContextHolder.resetRequestAttributes();}
  @Test void workloadRegistryRejectsReservedServiceAndNotificationPermissions() throws Exception {
    Path clients = directory.resolve("clients.json");
    for (var policy : List.of(
        Map.of("service", "workbench-api", "grants", Map.of("notification", List.of("notification.templates.read"))),
        Map.of("service", "reporting", "grants", Map.of("notification", List.of("notification.gateway"))),
        Map.of("service", "reporting", "grants", Map.of("notification", List.of("notification.send"))),
        Map.of("service", "reporting", "grants", Map.of("reports", List.of("notification.read"))))) {
      Files.writeString(clients, Json.encode(Map.of(SUBJECT, policy)));
      assertThrows(IllegalStateException.class, () -> new ServiceTokens(new Env(environment)), policy.toString());
    }
  }

  @Test void httpTestModeStillSignsVerifiesAndEnforcesWorkloadPermissions() {
    assertThrows(ApiException.class,()->tokens.requireTransport(java.net.URI.create("http://case-api:8081")));
    environment.withProperty("SERVICE_JWT_TRANSPORT","insecure-http-test")
        .withProperty("SERVICE_AUTH_HTTP_TEST_NAMESPACE","dev")
        .withProperty("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS","http://case-api:8081");
    tokens=new ServiceTokens(new Env(environment));
    assertDoesNotThrow(()->tokens.requireTransport(java.net.URI.create("http://case-api:8081/api/v1/cases")));
    assertThrows(ApiException.class,()->tokens.requireTransport(java.net.URI.create("http://unexpected:8081")));
    String token=exchanged("workbench-api",List.of("rbac.identity"));
    assertEquals("case-api",tokens.verify("Bearer "+token,"workbench-api","rbac.identity").getSubject());
    assertThrows(ApiException.class,()->tokens.verify("Bearer "+token,"workbench-api","case-results.publish"));
    assertThrows(ApiException.class,()->exchanged("workbench-api",List.of("execution.recover")));
    environment.withProperty("SERVICE_AUTH_HTTP_TEST_NAMESPACE","prod");
    assertThrows(IllegalStateException.class,()->new ServiceTokens(new Env(environment)));
  }
  String exchanged(String audience,List<String> scopes){return Json.text(tokens.exchange("fixture-workload",audience,scopes,workloads).get("access_token"));}
  @Test void exchangeUsesVerifiedIdentityAndPublishesOnlyPublicKeys()throws Exception {
    var token=exchanged("workbench-api",List.of("case-results.publish"));
    var claims=tokens.verify("Bearer "+token,"workbench-api","case-results.publish");
    assertEquals("case-api",claims.getSubject());assertEquals(SUBJECT,claims.getStringClaim("workload"));
    assertEquals(60,claims.getExpirationTime().toInstant().getEpochSecond()-claims.getIssueTime().toInstant().getEpochSecond());
    assertFalse(JWKSet.parse(tokens.publicKeys()).getKeys().getFirst().isPrivate());
  }
  @Test void otherMicroserviceHasSeparateAudienceAndCannotPublishCaseResults() {
    when(workloads.review("fixture-workload")).thenReturn(new KubernetesWorkloads.Identity("system:serviceaccount:dev:reporting","another-pod"));
    var token=exchanged("reports",List.of("reports.publish"));
    assertEquals("reporting",tokens.verify("Bearer "+token,"reports","reports.publish").getSubject());
    assertThrows(ApiException.class,()->exchanged("workbench-api",List.of("case-results.publish")));
    assertThrows(ApiException.class,()->tokens.verify("Bearer "+token,"workbench-api","case-results.publish"));
  }
  @Test void deniesUnregisteredWorkloadAndScopeEscalationAndMissingProof() {
    assertThrows(ApiException.class,()->exchanged("workbench-api",List.of("execution.recover")));
    when(workloads.review("fixture-workload")).thenReturn(new KubernetesWorkloads.Identity("system:serviceaccount:other:case-api","pod"));
    assertThrows(ApiException.class,()->exchanged("workbench-api",List.of("rbac.identity")));
    when(workloads.review("fixture-workload")).thenThrow(new ApiException(401,"No workload"));
    assertThrows(ApiException.class,()->exchanged("workbench-api",List.of("rbac.identity")));
  }
  @Test void rejectsWrongAudienceScopeIssuerTypeAlgorithmAndExpiredTokens()throws Exception {
    String good=exchanged("workbench-api",List.of("rbac.identity"));
    assertThrows(ApiException.class,()->tokens.verify("Bearer "+good,"case-api","rbac.identity"));
    assertThrows(ApiException.class,()->tokens.verify("Bearer "+good,"workbench-api","case-results.publish"));
    for(String kind:List.of("issuer","type","expired","future","lifetime","caller","signature","key-url")) {
      var c=new JWTClaimsSet.Builder(SignedJWT.parse(good).getJWTClaimsSet());
      var h=new JWSHeader.Builder(JWSAlgorithm.ES256).type(ServiceTokens.TYPE).keyID(key.getKeyID());
      switch(kind) {
        case "issuer"->c.issuer("untrusted");case "type"->h.type(JOSEObjectType.JWT);
        case "expired"->c.expirationTime(Date.from(Instant.now().minusSeconds(1)));
        case "future"->c.notBeforeTime(Date.from(Instant.now().plusSeconds(30)));
        case "lifetime"->c.expirationTime(Date.from(Instant.now().plusSeconds(300)));
        case "caller"->c.subject("workflow-service");case "key-url"->h.jwkURL(java.net.URI.create("https://untrusted.invalid/keys"));
      }
      var changed=new SignedJWT(h.build(),c.build());changed.sign(new ECDSASigner(kind.equals("signature")?new ECKeyGenerator(Curve.P_256).generate():key));
      assertThrows(ApiException.class,()->tokens.verify("Bearer "+changed.serialize(),"workbench-api","rbac.identity"),kind);
    }
    assertThrows(ApiException.class,()->tokens.verify("Bearer shared-key","workbench-api","rbac.identity"));
  }
  @Test void privateRequestUsesDedicatedHeaderNotOriginalEntraBearer() {
    var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer user-fixture");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    assertThrows(ApiException.class,()->tokens.requireRequest("rbac.identity"));
    request.addHeader(ServiceTokens.HEADER,"Bearer "+exchanged("workbench-api",List.of("rbac.identity")));
    assertDoesNotThrow(()->tokens.requireRequest("rbac.identity"));
    assertEquals("Bearer user-fixture",request.getHeader("Authorization"));
  }
}

class ServiceTransportTest {
    Map<String,String> settings() {
        return new HashMap<>(Map.of(
            "SERVICE_AUTH_HTTP_TEST_NAMESPACE","dev",
            "SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS","http://case-api:8081,http://workbench-api:4000,http://workflow-service:8080"));
    }
    ServiceTransport policy(String mode,Map<String,String> values){
        return new ServiceTransport(mode,key->values.getOrDefault(key,""));
    }
    @Test void tlsRemainsStrictAndMeshKeepsItsExplicitContract() {
        var tls=policy("tls",Map.of());
        assertTrue(tls.allows(URI.create("https://case-api:8081/api/v1/cases")));
        assertFalse(tls.allows(URI.create("http://case-api:8081")));
        assertTrue(policy("mesh",Map.of()).allows(URI.create("http://case-api:8081")));
        assertThrows(IllegalStateException.class,()->policy("http",settings()));
    }
    @Test void originAndNamespaceAreRequiredAndProductionIsRejected() {
        for(String key:settings().keySet()) {
            var values=settings();values.remove(key);
            assertThrows(IllegalStateException.class,()->policy(ServiceTransport.HTTP_TEST,values),key);
        }
        for(String namespace:List.of("prod","uat","default","workflow-jwt-local")) {
            var values=settings();values.put("SERVICE_AUTH_HTTP_TEST_NAMESPACE",namespace);
            assertThrows(IllegalStateException.class,()->policy(ServiceTransport.HTTP_TEST,values));
        }
    }
    @Test void allowsOnlyExactHttpOriginsIncludingPort() {
        var policy=policy(ServiceTransport.HTTP_TEST,settings());
        assertTrue(policy.allows(URI.create("http://case-api:8081/api/v1/cases?page=1")));
        for(String target:List.of("http://case-api:8082","http://case-api","http://case-api.attacker:8081",
                "http://case-api:8081@attacker:8081","http://case-api:8081/#fragment","ftp://case-api:8081")) {
            assertFalse(policy.allows(URI.create(target)),target);
        }
    }
    @Test void rejectsAmbiguousOrMalformedOriginConfiguration() {
        for(String origin:List.of("http://case-api:8081/path","http://case-api:8081?query",
                "http://case-api:8081#fragment","http://user@case-api:8081","http://*.svc:8081",
                "https://case-api:8081","http://case-api","http://case-api:99999","http://case-api:8081,")) {
            var values=settings();values.put("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS",origin);
            assertThrows(IllegalStateException.class,()->policy(ServiceTransport.HTTP_TEST,values),origin);
        }
    }
}
