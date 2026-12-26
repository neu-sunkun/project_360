package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.*;

class CdbProxyTest {
  @TempDir Path root;
  @Test void clientComplianceAddsOnlyAnExactReadOnlyCdbChannelRoute(){
    assertTrue(ServiceChannel.cdbAllowed("GET","/api/cdb/clients/920001/accounts"));
    assertFalse(ServiceChannel.cdbAllowed("POST","/api/cdb/clients/920001/accounts"));
    assertFalse(ServiceChannel.cdbAllowed("GET","/api/cdb/clients/not-an-id/accounts"));
    assertFalse(ServiceChannel.cdbAllowed("GET","/api/cdb/clients/920001/accounts/delete"));
  }
  @Test void createCommandUsesGatewaySignedActorAndPreservesPayload() throws Exception {
    var credentials=new FeatureTestCredentials(root);var calls=new AtomicInteger();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    String path="/api/cdb/accounts/individual",body="{\"commandId\":\"00000000-0000-0000-0000-000000000001\",\"auditNote\":\"Synthetic create\",\"changes\":[]}";
    server.createContext(path,exchange->{try{
      calls.incrementAndGet();var jwt=SignedJWT.parse(exchange.getRequestHeaders().getFirst(ServiceChannel.AUTHORIZATION).substring(7));
      assertTrue(jwt.verify(new ECDSAVerifier(credentials.keys.get("gateway").toPublicJWK())));assertEquals("POST",jwt.getJWTClaimsSet().getStringClaim("method"));assertEquals(path,jwt.getJWTClaimsSet().getStringClaim("target"));assertEquals("verified-operator",Json.object(jwt.getJWTClaimsSet().getClaim("actor")).get("oid"));
      assertEquals(body,new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
      for(String header:List.of("Authorization","Cookie",ServiceChannel.IDENTITY,"X-Roles"))assertNull(exchange.getRequestHeaders().getFirst(header));
      byte[] answer="{\"operationId\":\"synthetic-operation\"}".getBytes();exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(201,answer.length);exchange.getResponseBody().write(answer);
    }catch(Exception error){throw new RuntimeException(error);}finally{exchange.close();}});server.start();
    try{
      var env=credentials.env("gateway",Map.of("CDB_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort()));
      var request=new MockHttpServletRequest("POST",path);request.setContentType("application/json");request.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));request.setAttribute("user",new User("entra","verified-operator","Operator",null,List.of("reviewer"),Map.of("tid","tenant"),""));request.addHeader("Authorization","Bearer browser-token");request.addHeader("Cookie","session=private");request.addHeader("X-Roles","forged-admin");
      var response=new MockHttpServletResponse();new FeatureProxyController(env,new FeatureHttp(new ServiceChannel(env))).proxy(request,response);assertEquals(201,response.getStatus());assertTrue(response.getContentAsString().contains("synthetic-operation"));assertEquals(1,calls.get());
    }finally{server.stop(0);}
  }
  @Test void independentCdbDestinationReceivesOnlyGatewayVerifiedContext() throws Exception {
    var credentials=new FeatureTestCredentials(root);
    var calls=new AtomicInteger();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/cdb/workspace",exchange->{
      try {
        calls.incrementAndGet();
        var jwt=SignedJWT.parse(exchange.getRequestHeaders().getFirst(ServiceChannel.AUTHORIZATION).substring(7));
        assertTrue(jwt.verify(new ECDSAVerifier(credentials.keys.get("gateway").toPublicJWK())));
        assertEquals(List.of("cdb"),jwt.getJWTClaimsSet().getAudience());
        assertEquals("GET",jwt.getJWTClaimsSet().getStringClaim("method"));
        assertEquals("/api/cdb/workspace",jwt.getJWTClaimsSet().getStringClaim("target"));
        assertEquals("verified-user",Json.object(jwt.getJWTClaimsSet().getClaim("actor")).get("oid"));
        for(String header:List.of("Authorization","Cookie",ServiceChannel.KEY,ServiceChannel.IDENTITY,"X-Roles"))assertNull(exchange.getRequestHeaders().getFirst(header));
        byte[] data="{\"service\":\"cdb\",\"mode\":\"LIVE_READ_ONLY\"}".getBytes();
        exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,data.length);exchange.getResponseBody().write(data);
      } catch(Exception failure){throw new RuntimeException(failure);} finally{exchange.close();}
    });
    server.start();
    try {
      var env=credentials.env("gateway",Map.of("CDB_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort(),"INHOUSESYSTEMS_SERVICE_URL","http://retired.invalid"));
      var proxy=new FeatureProxyController(env,new FeatureHttp(new ServiceChannel(env)));
      var request=new MockHttpServletRequest("GET","/api/cdb/workspace");
      request.setAttribute("user",new User("entra","verified-user","Reviewer",null,List.of("reviewer"),Map.of("tid","tenant"),""));
      request.addHeader("Authorization","Bearer browser-token"); request.addHeader("Cookie","session=private");request.addHeader(ServiceChannel.IDENTITY,"forged");request.addHeader("X-Roles","superadmin");
      var response=new MockHttpServletResponse();proxy.proxy(request,response);
      assertEquals(200,response.getStatus());assertTrue(response.getContentAsString().contains("LIVE_READ_ONLY"));assertEquals(1,calls.get());
      request.setMethod("DELETE");assertEquals(403,assertThrows(ApiException.class,()->proxy.proxy(request,new MockHttpServletResponse())).status);
      assertEquals(1,calls.get());
    } finally {server.stop(0);}
  }
}
