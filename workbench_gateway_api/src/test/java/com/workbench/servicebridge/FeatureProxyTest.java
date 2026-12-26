package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.shared.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.*;
import org.springframework.mock.web.*;

class FeatureProxyTest {
  @TempDir Path temp;
  private static final String SUBMIT="/api/pif-test/reviews/orders/00000000-0000-0000-0000-000000000001/submit";

  @Test void pifTestSubmitCarriesUserProof() throws Exception {
    var sent=proxySubmit("POST",false).proofs();
    assertNotNull(sent);
    assertEquals(1,sent.size());
    String header=sent.getFirst();
    assertTrue(header.startsWith("Bearer "));
    var claims=com.nimbusds.jwt.SignedJWT.parse(header.substring(7)).getJWTClaimsSet();
    assertEquals(Map.of("method","POST","target",SUBMIT+"?version=2"),claims.getClaim("action"));
    assertEquals("workbench",Json.object(claims.getClaim("actor")).get("application"));
    assertNull(proxySubmit("GET",false).proofs());
  }

  @Test void browserSuppliedUserProofIsNeverForwarded() throws Exception {
    var sent=proxySubmit("POST",true).proofs();
    assertNotNull(sent);
    assertEquals(1,sent.size());
    assertTrue(sent.getFirst().startsWith("Bearer "));
    assertFalse("Bearer forged".equals(sent.getFirst()));
    assertNull(proxySubmit("GET",true).proofs());
  }

  @Test void userProofNeverInResponse() throws Exception {
    assertNull(proxySubmit("POST",false).response().getHeader(ServiceChannel.USER_PROOF));
  }

  private record ProofExchange(List<String> proofs,MockHttpServletResponse response) {}

  private ProofExchange proxySubmit(String method,boolean sendForgedProof) throws Exception {
    var received=new AtomicReference<List<String>>();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext(SUBMIT,exchange->{
      received.set(exchange.getRequestHeaders().get(ServiceChannel.USER_PROOF));
      exchange.getResponseHeaders().set(ServiceChannel.USER_PROOF,"Bearer synthetic-upstream-header");
      exchange.sendResponseHeaders(204,-1);
      exchange.close();
    });
    server.start();
    try {
      var credentials=new FeatureTestCredentials(temp);
      var key=Files.writeString(temp.resolve("pif-key"),"k".repeat(43));
      var env=credentials.env("gateway",Map.of("PIF_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort(),
          "PIF_SERVICE_KEY_FILE",key.toString()));
      var proxy=new FeatureProxyController(env,new FeatureHttp(new ServiceChannel(env)));
      var request=new MockHttpServletRequest(method,SUBMIT);
      request.setQueryString("version=2");
      request.setAttribute("user",ServiceChannelTest.user());
      if(sendForgedProof)request.addHeader("x-workbench-user-proof","Bearer forged");
      var response=new MockHttpServletResponse();
      proxy.proxy(request,response);
      assertEquals(204,response.getStatus());
      return new ProofExchange(received.get(),response);
    } finally {server.stop(0);}
  }
  @Test void preservesStreamsAndRangesButStripsBrowserAuthority() throws Exception {
    var credentials=new FeatureTestCredentials(temp);
    var received=new AtomicReference<Map<String,Object>>();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/exports",exchange->{
      var h=exchange.getRequestHeaders();
      received.set(Json.map("actor",verifiedActor(credentials,"export",exchange).oid(),
          "key",h.getFirst(ServiceChannel.KEY),"auth",h.getFirst("Authorization"),"cookie",h.getFirst("Cookie"),
          "range",h.getFirst("Range"),"body",new String(exchange.getRequestBody().readAllBytes()),"query",exchange.getRequestURI().getRawQuery()));
      byte[] csv="\"Header\"\r\n\"Value\"\r\n".getBytes();
      exchange.getResponseHeaders().set("Content-Type","text/csv");
      exchange.getResponseHeaders().set("Content-Disposition","attachment; filename=fixture.csv");
      exchange.getResponseHeaders().set("Content-Range","bytes 0-19/20");
      exchange.sendResponseHeaders(206,csv.length);exchange.getResponseBody().write(csv);exchange.close();
    });server.start();
    try {
      var source=new StandardEnvironment();source.getPropertySources().addFirst(new MapPropertySource("fixture",Map.of(
          "EXPORT_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort())));
      var env=credentials.env("gateway",Map.of("EXPORT_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort()));var proxy=new FeatureProxyController(env,new FeatureHttp(new ServiceChannel(env)));
      var request=new MockHttpServletRequest("POST","/api/exports");request.setQueryString("reportKey=fixture");
      request.setAttribute("user",ServiceChannelTest.user());request.setAttribute("requestId","fixture-request");
      request.setContent("{\"parameters\":{}}".getBytes());request.addHeader("Content-Type","application/json");
      request.addHeader(ServiceChannel.IDENTITY,"forged");request.addHeader(ServiceChannel.KEY,"forged");
      request.addHeader("Authorization","Bearer browser-token");request.addHeader("Cookie","private-browser-cookie");request.addHeader("Range","bytes=0-19");
      var response=new MockHttpServletResponse();proxy.proxy(request,response);
      assertEquals(206,response.getStatus());assertEquals("text/csv",response.getContentType());
      assertEquals("bytes 0-19/20",response.getHeader("Content-Range"));
      assertEquals("attachment; filename=fixture.csv",response.getHeader("Content-Disposition"));
      assertEquals("\"Header\"\r\n\"Value\"\r\n",response.getContentAsString());
      var result=received.get();assertEquals("fixture-user",result.get("actor"));assertNull(result.get("key"));
      assertNull(result.get("auth"));assertNull(result.get("cookie"));assertEquals("bytes=0-19",result.get("range"));
      assertEquals("{\"parameters\":{}}",result.get("body"));assertEquals("reportKey=fixture",result.get("query"));
      request.removeAttribute("user");assertEquals(401,assertThrows(ApiException.class,()->proxy.proxy(request,new MockHttpServletResponse())).status);
    } finally {server.stop(0);}
  }
  @Test void routesThePifBedrockTestToPifServiceOnly() throws Exception {
    Path file=temp.resolve("pif-key");Files.writeString(file,"b".repeat(43));
    var received=new AtomicReference<String>();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/pif-test/extractions",exchange->{
      received.set(exchange.getRequestURI().getPath()+" key="+exchange.getRequestHeaders().getFirst(ServiceChannel.KEY)
          +" actor="+legacyActor(exchange.getRequestHeaders().getFirst(ServiceChannel.IDENTITY)).oid());
      exchange.sendResponseHeaders(200,-1);exchange.close();
    });server.start();
    try {
      var settings=new HashMap<String,Object>(Map.of("PIF_SERVICE_KEY_FILE",file.toString(),
          "PIF_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort(),"EXPORT_SERVICE_URL","http://127.0.0.1:1"));
      var proxy=proxy(settings);
      var response=new MockHttpServletResponse();proxy.proxy(pifRequest(),response);
      assertEquals(200,response.getStatus());
      assertEquals("/api/pif-test/extractions key="+"b".repeat(43)+" actor=fixture-user",received.get());
      // Without its own setting the route is unavailable; it never falls through to another service.
      settings.remove("PIF_SERVICE_URL");
      assertEquals(503,assertThrows(ApiException.class,()->proxy(settings).proxy(pifRequest(),new MockHttpServletResponse())).status);
    } finally {server.stop(0);}
  }
  @Test void streamsThePifBatchTestZipUploadToPifService() throws Exception {
    Path file=temp.resolve("batch-key");Files.writeString(file,"c".repeat(43));
    var received=new AtomicReference<String>();
    byte[] zip=new byte[300_000];new Random(7).nextBytes(zip);zip[0]='P';zip[1]='K';
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/pif-batch-test/runs",exchange->{
      byte[] body=exchange.getRequestBody().readAllBytes();
      received.set(exchange.getRequestURI().getRawQuery()+" type="+exchange.getRequestHeaders().getFirst("Content-Type")
          +" same="+Arrays.equals(zip,body)+" actor="+legacyActor(exchange.getRequestHeaders().getFirst(ServiceChannel.IDENTITY)).oid());
      exchange.sendResponseHeaders(201,-1);exchange.close();
    });server.start();
    try {
      var settings=new HashMap<String,Object>(Map.of("PIF_SERVICE_KEY_FILE",file.toString(),
          "PIF_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort(),"EXPORT_SERVICE_URL","http://127.0.0.1:1"));
      var request=new MockHttpServletRequest("POST","/api/pif-batch-test/runs");
      request.setQueryString("fileName=orders.zip&model=m1");
      request.setAttribute("user",ServiceChannelTest.user());request.setAttribute("requestId","fixture-request");
      request.setContent(zip);request.addHeader("Content-Type","application/zip");
      var response=new MockHttpServletResponse();proxy(settings).proxy(request,response);
      assertEquals(201,response.getStatus());
      assertEquals("fileName=orders.zip&model=m1 type=application/zip same=true actor=fixture-user",received.get());
    } finally {server.stop(0);}
  }
  @ParameterizedTest
  @ValueSource(strings={"/api/pif-batch-test/config","/api/pif-batch-test/runs",
      "/api/pif-batch-test/runs/00000000-0000-0000-0000-000000000001",
      "/api/pif-batch-test/emails/00000000-0000-0000-0000-000000000002"})
  void routesPifBatchReadsToPifServiceAndNeverFallsBackToExport(String path) throws Exception {
    Path file=temp.resolve("batch-read-key");Files.writeString(file,"d".repeat(43));
    var received=new AtomicReference<String>();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/pif-batch-test",exchange->{
      received.set(exchange.getRequestURI().getPath());
      exchange.getResponseHeaders().set("Content-Type","application/json");
      byte[] body="{}".getBytes();exchange.sendResponseHeaders(200,body.length);
      exchange.getResponseBody().write(body);exchange.close();
    });server.start();
    try {
      var settings=new HashMap<String,Object>(Map.of("PIF_SERVICE_KEY_FILE",file.toString(),
          "PIF_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort(),"EXPORT_SERVICE_URL","http://127.0.0.1:1"));
      var request=new MockHttpServletRequest("GET",path);
      request.setAttribute("user",ServiceChannelTest.user());
      var response=new MockHttpServletResponse();proxy(settings).proxy(request,response);
      assertEquals(200,response.getStatus());assertEquals(path,received.get());
      assertEquals("{}",response.getContentAsString());
      settings.remove("PIF_SERVICE_URL");
      var failure=assertThrows(ApiException.class,()->proxy(settings).proxy(request,new MockHttpServletResponse()));
      assertEquals(503,failure.status);assertEquals("Feature service is not configured",failure.getMessage());
    } finally {server.stop(0);}
  }
  static com.workbench.security.User verifiedActor(FeatureTestCredentials fixture,String receiver,com.sun.net.httpserver.HttpExchange exchange) {
    var r=new MockHttpServletRequest(exchange.getRequestMethod(),exchange.getRequestURI().getRawPath());r.setQueryString(exchange.getRequestURI().getRawQuery());
    r.addHeader(ServiceChannel.AUTHORIZATION,exchange.getRequestHeaders().getFirst(ServiceChannel.AUTHORIZATION));return fixture.channel(receiver).authenticate(r);
  }
  static com.workbench.security.User legacyActor(String header){return ServiceChannel.principal(Json.object(Json.decode(new String(Base64.getUrlDecoder().decode(header),java.nio.charset.StandardCharsets.UTF_8))));}
  private static FeatureProxyController proxy(Map<String,Object> settings) {
    var source=new StandardEnvironment();source.getPropertySources().addFirst(new MapPropertySource("fixture",settings));
    var env=new Env(source);return new FeatureProxyController(env,new FeatureHttp(new ServiceChannel(env)));
  }
  private static MockHttpServletRequest pifRequest() {
    var request=new MockHttpServletRequest("POST","/api/pif-test/extractions");
    request.setAttribute("user",ServiceChannelTest.user());request.setAttribute("requestId","fixture-request");
    request.setContent("{\"body\":\"Issuer: SocGen\"}".getBytes());request.addHeader("Content-Type","application/json");
    return request;
  }
}
