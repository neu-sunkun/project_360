package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.core.env.*;

/** Fixture gateway JWKS on a loopback HttpServer; tokens are signed with a throwaway P-256 key. */
class ServiceTokenVerifierTest {
  static final String SERVICE="pif-service",WORKLOAD="system:serviceaccount:dev:pif-service";
  HttpServer gateway;
  ECKey signing;
  AtomicInteger keyReads=new AtomicInteger();
  ServiceTokenVerifier verifier;

  @BeforeEach void start()throws Exception {
    signing=new ECKeyGenerator(Curve.P_256).keyID("fixture-key").generate();
    gateway=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    gateway.createContext("/api/service-auth/jwks.json",exchange->{
      keyReads.incrementAndGet();
      byte[] body=new JWKSet(signing.toPublicJWK()).toString().getBytes();
      exchange.sendResponseHeaders(200,body.length);
      try(var output=exchange.getResponseBody()){output.write(body);}
    });
    gateway.start();
    verifier=new ServiceTokenVerifier(env(settings()));
  }
  @AfterEach void stop(){gateway.stop(0);}

  String origin(){return "http://127.0.0.1:"+gateway.getAddress().getPort();}
  Map<String,Object> settings() {
    return new HashMap<>(Map.of("SERVICE_AUTH_ISSUER","fixture-issuer","SERVICE_AUTH_GATEWAY_URL",origin(),
      "SERVICE_AUTH_TRANSPORT","insecure-http-test","SERVICE_AUTH_HTTP_TEST_NAMESPACE","dev",
      "SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS",origin(),
      "DIRECTORY_LOOKUP_CALLER_SERVICE",SERVICE,"DIRECTORY_LOOKUP_CALLER_WORKLOAD",WORKLOAD));
  }
  static Environment env(Map<String,Object> values) {
    var source=new StandardEnvironment();
    source.getPropertySources().addFirst(new MapPropertySource("fixture",values));
    return source;
  }
  static JWTClaimsSet.Builder claims() {
    Instant now=Instant.now();
    return new JWTClaimsSet.Builder().issuer("fixture-issuer").subject(SERVICE).audience("entra")
      .issueTime(Date.from(now)).notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
      .jwtID(UUID.randomUUID().toString()).claim("scope","directory.lookup.service").claim("workload",WORKLOAD);
  }
  String sign(JWTClaimsSet.Builder claims)throws Exception{return sign(claims,signing,ServiceTokenVerifier.TYPE);}
  String sign(JWTClaimsSet.Builder claims,ECKey key,JOSEObjectType type)throws Exception {
    var token=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(type).keyID(signing.getKeyID()).build(),claims.build());
    token.sign(new ECDSASigner(key));
    return "Bearer "+token.serialize();
  }

  @Test void acceptsTheConfiguredLookupCallerAndCachesTheGatewayKeys()throws Exception {
    assertEquals(SERVICE,verifier.verifyDirectoryLookup(sign(claims())));
    assertEquals(SERVICE,verifier.verifyDirectoryLookup(sign(claims().claim("scope","other directory.lookup.service"))));
    assertEquals(1,keyReads.get(),"JWKS is cached between verifications");
  }

  int status(Runnable call){return assertThrows(Settings.Failure.class,call::run).status;}

  @Test void rejectsWrongAudienceScopeSubjectWorkloadIssuerAndTiming()throws Exception {
    Map<String,JWTClaimsSet.Builder> cases=new LinkedHashMap<>();
    cases.put("audience",claims().audience("mastersearch"));
    cases.put("two audiences",claims().audience(List.of("entra","mastersearch")));
    cases.put("scope",claims().claim("scope","pif.directory.service"));
    cases.put("scope prefix",claims().claim("scope","directory.lookup.service.extra"));
    cases.put("no scope",claims().claim("scope",null));
    cases.put("subject",claims().subject("case-api"));
    cases.put("kubernetes subject",claims().subject(WORKLOAD));
    cases.put("workload",claims().claim("workload","system:serviceaccount:dev:other-service"));
    cases.put("no workload",claims().claim("workload",null));
    cases.put("issuer",claims().issuer("untrusted"));
    cases.put("expired",claims().expirationTime(Date.from(Instant.now().minusSeconds(1))));
    cases.put("not yet valid",claims().notBeforeTime(Date.from(Instant.now().plusSeconds(30))));
    cases.put("lifetime",claims().expirationTime(Date.from(Instant.now().plusSeconds(300))));
    cases.put("no jti",claims().jwtID(null));
    for(var entry:cases.entrySet()) {
      String token=sign(entry.getValue());
      assertEquals(401,status(()->verifier.verifyDirectoryLookup(token)),entry.getKey());
    }
  }

  @Test void rejectsMissingMalformedForgedAndUserTokens()throws Exception {
    String valid=sign(claims());
    for(String header:Arrays.asList(null,"","Bearer","Bearer not-a-jwt",valid.substring(7),"Basic "+valid.substring(7),"Bearer "+"a".repeat(16400)))
      assertEquals(401,status(()->verifier.verifyDirectoryLookup(header)),String.valueOf(header).substring(0,Math.min(20,String.valueOf(header).length())));
    String forged=sign(claims(),new ECKeyGenerator(Curve.P_256).generate(),ServiceTokenVerifier.TYPE);
    assertEquals(401,status(()->verifier.verifyDirectoryLookup(forged)));
    String userToken=sign(claims(),signing,JOSEObjectType.JWT);
    assertEquals(401,status(()->verifier.verifyDirectoryLookup(userToken)));
  }

  @Test void failsClosedWhenUnconfiguredIncompleteOrTheGatewayKeysAreUnavailable()throws Exception {
    String token=sign(claims());
    var unconfigured=new ServiceTokenVerifier(env(Map.of()));
    assertFalse(unconfigured.configured());
    assertEquals(503,status(()->unconfigured.verifyDirectoryLookup(token)));
    for(String missing:List.of("DIRECTORY_LOOKUP_CALLER_SERVICE","DIRECTORY_LOOKUP_CALLER_WORKLOAD","SERVICE_AUTH_ISSUER")) {
      var values=settings();values.remove(missing);
      var incomplete=new ServiceTokenVerifier(env(values));
      assertEquals(503,status(()->incomplete.verifyDirectoryLookup(token)),missing);
    }
    var plainHttp=settings();plainHttp.put("SERVICE_AUTH_TRANSPORT","tls");
    assertEquals(503,status(()->new ServiceTokenVerifier(env(plainHttp)).verifyDirectoryLookup(token)),"plain HTTP JWKS needs the explicit test transport");
    gateway.stop(0);
    assertEquals(503,status(()->verifier.verifyDirectoryLookup(token)),"an unreachable gateway is unavailable, not a rejected caller");
  }
}
