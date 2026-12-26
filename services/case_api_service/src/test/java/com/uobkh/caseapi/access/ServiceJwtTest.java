package com.uobkh.caseapi.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;
import static org.junit.jupiter.api.Assertions.*;

class ServiceJwtTest {
    @TempDir Path directory;
    HttpServer server;ECKey signing;ServiceJwt client;Path workload;
    AtomicInteger exchanges=new AtomicInteger(),keyReads=new AtomicInteger();
    ObjectMapper json=new ObjectMapper();
    @BeforeEach void setup()throws Exception {
        signing=new ECKeyGenerator(Curve.P_256).keyID("fixture-key").generate();
        workload=directory.resolve("workload");Files.writeString(workload,"fixture-workload");
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/service-auth/jwks.json",exchange->{
            keyReads.incrementAndGet();byte[] body=new JWKSet(signing.toPublicJWK()).toString().getBytes();
            exchange.sendResponseHeaders(200,body.length);try(var output=exchange.getResponseBody()){output.write(body);}
        });
        server.createContext("/api/service-auth/token",exchange->{
            exchanges.incrementAndGet();
            assertEquals("Bearer "+Files.readString(workload),exchange.getRequestHeaders().getFirst("Authorization"));
            var request=json.readTree(exchange.getRequestBody());
            try {
                String token=sign(claims("fixture-service",request.path("audience").asText(),request.path("scopes").get(0).asText()));
                byte[] body=json.writeValueAsBytes(Map.of("access_token",token,"expires_in",60));
                exchange.sendResponseHeaders(200,body.length);try(var output=exchange.getResponseBody()){output.write(body);}
            }catch(Exception failure){throw new java.io.IOException(failure);}
        });
        server.start();
        client=new ServiceJwt(new MockEnvironment().withProperty("SERVICE_AUTH_MODE","jwt").withProperty("SERVICE_AUTH_ISSUER","fixture-issuer")
            .withProperty("SERVICE_AUTH_SUBJECT","fixture-service").withProperty("SERVICE_AUTH_WORKLOAD_TOKEN_FILE",workload.toString())
            .withProperty("SERVICE_AUTH_TRANSPORT","insecure-http-test")
            .withProperty("SERVICE_AUTH_HTTP_TEST_NAMESPACE","dev")
            .withProperty("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS","http://127.0.0.1:"+server.getAddress().getPort())
            .withProperty("SERVICE_AUTH_GATEWAY_URL","http://127.0.0.1:"+server.getAddress().getPort()));
    }
    @AfterEach void close(){server.stop(0);RequestContextHolder.resetRequestAttributes();}
    JWTClaimsSet.Builder claims(String subject,String audience,String scope) {
        Instant now=Instant.now();return new JWTClaimsSet.Builder().issuer("fixture-issuer").subject(subject).audience(audience)
            .issueTime(Date.from(now)).notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
            .jwtID("fixture-event").claim("scope",scope);
    }
    String sign(JWTClaimsSet.Builder claims)throws Exception {
        var token=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("workbench-service+jwt")).keyID(signing.getKeyID()).build(),claims.build());
        token.sign(new ECDSASigner(signing));return token.serialize();
    }
    @Test void exchangesWorkloadTokenAndCachesByAudienceAndPermission() {
        String first=client.authorization("reports","reports.publish");
        assertEquals(first,client.authorization("reports","reports.publish"));assertEquals(1,exchanges.get());assertEquals(1,keyReads.get());
        assertNotEquals(first,client.authorization("workbench-api","rbac.context"));assertEquals(2,exchanges.get());assertEquals(1,keyReads.get());
    }
    @Test void nextHopUsesOwnAudienceAndPreservesCompleteUserContextWithoutKeys() throws Exception {
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer original-user");
        request.addHeader("x-session-id","exact-session");request.addHeader(ServiceJwt.HEADER,"Bearer incoming-api-a-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var headers=new org.springframework.http.HttpHeaders();headers.set("X-Case-Service-Key","legacy");headers.set("X-Execution-Recovery-Key","legacy");
        client.forward(headers,URI.create("https://workflow.invalid/api/v1/internal/case-workflows/start"),"workflow-service","case.start");
        assertEquals("Bearer original-user",headers.getFirst("Authorization"));assertEquals("exact-session",headers.getFirst("x-session-id"));
        assertNull(headers.getFirst("X-Case-Service-Key"));assertNull(headers.getFirst("X-Execution-Recovery-Key"));
        var claims=SignedJWT.parse(headers.getFirst(ServiceJwt.HEADER).substring(7)).getJWTClaimsSet();
        assertEquals("fixture-service",claims.getSubject());assertEquals(List.of("workflow-service"),claims.getAudience());
        assertEquals("case.start.user",claims.getStringClaim("scope"));
        request.removeHeader("x-session-id");assertThrows(IllegalStateException.class,()->client.forward(headers,URI.create("https://workflow.invalid"),"workflow-service","case.start"));
        RequestContextHolder.resetRequestAttributes();var backgroundHeaders=new org.springframework.http.HttpHeaders();
        client.forward(backgroundHeaders,URI.create("https://workflow.invalid"),"workflow-service","case.read");
        assertNull(backgroundHeaders.getFirst("Authorization"));
        assertEquals("case.read.service",SignedJWT.parse(backgroundHeaders.getFirst(ServiceJwt.HEADER).substring(7)).getJWTClaimsSet().getStringClaim("scope"));
        var empty=new org.springframework.http.HttpHeaders();
        assertThrows(IllegalStateException.class,()->client.forward(empty,URI.create("https://workflow.invalid"),"workflow-service","case.recover"));
    }
    @Test void caseHttpClientUsesJwtAndUserContextWithoutOpeningAnyLegacyKeyFile() {
        var seen=new java.util.concurrent.atomic.AtomicReference<org.springframework.http.HttpHeaders>();
        server.createContext("/api/v1/internal/case-workflows/catalog",exchange->{
            var copy=new org.springframework.http.HttpHeaders();exchange.getRequestHeaders().forEach(copy::put);seen.set(copy);
            byte[] body="[]".getBytes();exchange.getResponseHeaders().add("Content-Type","application/json");
            exchange.sendResponseHeaders(200,body.length);try(var out=exchange.getResponseBody()){out.write(body);}
        });
        // This tests identity propagation, not latency; allow contention from parallel disposable database fixtures.
        var outgoing=new com.uobkh.caseapi.workflow.WorkflowServiceClient("http://127.0.0.1:"+server.getAddress().getPort(),java.time.Duration.ofSeconds(2),java.time.Duration.ofSeconds(10));
        org.springframework.test.util.ReflectionTestUtils.setField(outgoing,"caseKeyFile",directory.resolve("does-not-exist").toString());
        org.springframework.test.util.ReflectionTestUtils.setField(outgoing,"serviceJwt",client);
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer original-user");request.addHeader("x-session-id","exact-session");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        assertTrue(outgoing.publishedMainWorkflows().isEmpty());
        assertEquals("Bearer original-user",seen.get().getFirst("Authorization"));assertNull(seen.get().getFirst("X-Case-Service-Key"));
        assertEquals("fixture-service",client.verify(seen.get().getFirst(ServiceJwt.HEADER),"workflow-service","case.catalog.user","fixture-service").getSubject());
    }
    @Test void rejectsExpiredWrongIssuerAudienceCallerScopeAndWrongTokenType()throws Exception {
        for(String kind:List.of("issuer","expired","future","lifetime","subject","audience","scope")) {
            var c=claims("fixture-service","reports","reports.publish");
            switch(kind) {
                case "issuer"->c.issuer("untrusted");case "expired"->c.expirationTime(Date.from(Instant.now().minusSeconds(1)));
                case "future"->c.notBeforeTime(Date.from(Instant.now().plusSeconds(30)));
                case "lifetime"->c.expirationTime(Date.from(Instant.now().plusSeconds(300)));
                case "subject"->c.subject("case-api");case "audience"->c.audience("other");case "scope"->c.claim("scope","case.recover");
            }
            String token=sign(c);assertThrows(IllegalStateException.class,()->client.verify("Bearer "+token,"reports","reports.publish","fixture-service"),kind);
        }
        var userToken=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(JOSEObjectType.JWT).keyID(signing.getKeyID()).build(),claims("fixture-service","reports","reports.publish").build());
        userToken.sign(new ECDSASigner(signing));assertThrows(IllegalStateException.class,()->client.verify("Bearer "+userToken.serialize(),"reports","reports.publish","fixture-service"));
        assertThrows(IllegalStateException.class,()->client.verify("Bearer old-shared-key","reports","reports.publish","fixture-service"));
    }
    @Test void recoveryAssertionBindsUserSessionMethodPathAndQuery()throws Exception {
        var request=new MockHttpServletRequest("POST","/api/v1/failures/example/restart");
        request.addHeader("Authorization","Bearer fixture-user");request.addHeader("X-Actor","fixture-actor");request.addHeader("x-session-id","fixture-session");
        String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest("Bearer fixture-user".getBytes()));
        var c=claims("workbench-api","workflow-service","execution.recover").claim("operator",true).claim("actor","fixture-actor").claim("sid","fixture-session")
            .claim("method","POST").claim("path",request.getRequestURI()).claim("query","").claim("user_token_hash",hash);
        request.addHeader(ServiceJwt.HEADER,"Bearer "+sign(c));RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        assertDoesNotThrow(()->client.recovery("workflow-service","execution.recover"));
        request.setQueryString("failureId=changed");assertThrows(IllegalStateException.class,()->client.recovery("workflow-service","execution.recover"));
        request.setQueryString(null);request.removeHeader("x-session-id");request.addHeader("x-session-id","different-session");
        assertThrows(IllegalStateException.class,()->client.recovery("workflow-service","execution.recover"));
    }
    @Test void httpTestRejectsOtherOriginsAndForgedSignatures() throws Exception {
        assertThrows(IllegalStateException.class,()->client.validatePeerTarget(URI.create("http://unexpected:8081")));
        var forged=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("workbench-service+jwt")).keyID(signing.getKeyID()).build(),claims("fixture-service","reports","reports.publish").build());
        forged.sign(new ECDSASigner(new ECKeyGenerator(Curve.P_256).generate()));
        assertThrows(IllegalStateException.class,()->client.verify("Bearer "+forged.serialize(),"reports","reports.publish","fixture-service"));
    }
    @Test void unavailableExchangeFailsClosedAndPlainHttpIsRejectedByDefault() {
        server.stop(0);assertThrows(IllegalStateException.class,()->client.authorization("reports","reports.publish"));
        assertThrows(IllegalStateException.class,()->new ServiceJwt(new MockEnvironment().withProperty("SERVICE_AUTH_MODE","jwt")
            .withProperty("SERVICE_AUTH_ISSUER","fixture").withProperty("SERVICE_AUTH_SUBJECT","fixture").withProperty("SERVICE_AUTH_WORKLOAD_TOKEN_FILE",workload.toString())
            .withProperty("SERVICE_AUTH_GATEWAY_URL","http://127.0.0.1")));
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
