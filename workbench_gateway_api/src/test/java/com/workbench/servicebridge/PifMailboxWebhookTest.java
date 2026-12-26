package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.rbac.RbacService;
import com.workbench.security.*;
import com.workbench.shared.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PifMailboxWebhookTest {
  @TempDir Path temp;

  record Received(String path,String query,String key,String identity,String auth,String cookie,String requestId,
      String contentType,String body) {}

  /** A stand-in pif-service: echoes the handshake token as text/plain, otherwise accepts with 202 JSON. */
  HttpServer pifService(AtomicReference<Received> received,AtomicInteger calls) throws Exception {
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/v1/mailbox/",exchange->{
      calls.incrementAndGet();
      var h=exchange.getRequestHeaders();
      String query=exchange.getRequestURI().getRawQuery();
      received.set(new Received(exchange.getRequestURI().getPath(),query,h.getFirst(ServiceChannel.KEY),
          h.getFirst(ServiceChannel.IDENTITY),h.getFirst("Authorization"),h.getFirst("Cookie"),h.getFirst("X-Request-Id"),
          h.getFirst("Content-Type"),new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8)));
      byte[] reply;
      if(query!=null&&query.startsWith("validationToken=")) {
        reply=URLDecoder.decode(query.substring(16),StandardCharsets.UTF_8).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type","text/plain; charset=utf-8");
        exchange.sendResponseHeaders(200,reply.length);
      } else {
        reply="{\"accepted\":1}".getBytes();
        exchange.getResponseHeaders().set("Content-Type","application/json");
        exchange.getResponseHeaders().set("Set-Cookie","must-not-relay=1");
        exchange.sendResponseHeaders(202,reply.length);
      }
      exchange.getResponseBody().write(reply);exchange.close();
    });
    server.start();return server;
  }

  PifMailboxWebhookController controller(String pifUrl) throws Exception {
    Path key=temp.resolve("key");Files.writeString(key,"m".repeat(43));
    var settings=new HashMap<String,Object>(Map.of("PIF_SERVICE_KEY_FILE",key.toString()));
    if(pifUrl!=null)settings.put("PIF_SERVICE_URL",pifUrl);
    var source=new StandardEnvironment();source.getPropertySources().addFirst(new MapPropertySource("fixture",settings));
    var env=new Env(source);
    return new PifMailboxWebhookController(env);
  }

  static MockHttpServletRequest webhookRequest(String path,String query,String contentType,byte[] body) {
    var request=new MockHttpServletRequest("POST",path);
    if(query!=null)request.setQueryString(query);
    if(contentType!=null)request.setContentType(contentType);
    request.setContent(body);request.setAttribute("requestId","fixture-request");
    request.addHeader("Authorization","Bearer graph-should-not-pass");request.addHeader("Cookie","private");
    request.addHeader(ServiceChannel.IDENTITY,"forged");request.addHeader(ServiceChannel.KEY,"forged");
    return request;
  }

  @Test void forwardsNotificationBodyWithTheServiceKeyAndNoIdentity() throws Exception {
    var received=new AtomicReference<Received>();var calls=new AtomicInteger();
    var server=pifService(received,calls);
    try {
      var webhook=controller("http://127.0.0.1:"+server.getAddress().getPort()+"/");
      String json="{\"value\":[{\"clientState\":\"opaque\",\"resource\":\"users/x/messages/y\"}]}";
      var response=new MockHttpServletResponse();
      webhook.notifications(webhookRequest(PifMailboxWebhookController.NOTIFICATIONS,"tenant=ignored","application/json",json.getBytes()),response);
      assertEquals(202,response.getStatus());assertEquals("application/json",response.getContentType());
      assertEquals("{\"accepted\":1}",response.getContentAsString());assertNull(response.getHeader("Set-Cookie"));
      var r=received.get();
      assertEquals("/api/v1/mailbox/notifications",r.path());assertNull(r.query());
      assertEquals("m".repeat(43),r.key());assertNull(r.identity());assertNull(r.auth());assertNull(r.cookie());assertNull(r.requestId());
      assertEquals("application/json",r.contentType());assertEquals(json,r.body());

      webhook.lifecycle(webhookRequest(PifMailboxWebhookController.LIFECYCLE,null,"application/json","{\"value\":[]}".getBytes()),new MockHttpServletResponse());
      assertEquals("/api/v1/mailbox/lifecycle",received.get().path());
    } finally {server.stop(0);}
  }

  @Test void relaysTheGraphValidationHandshake() throws Exception {
    var received=new AtomicReference<Received>();var calls=new AtomicInteger();
    var server=pifService(received,calls);
    try {
      var webhook=controller("http://127.0.0.1:"+server.getAddress().getPort());
      String token="Validation: Token+with spaces & symbols/=?";
      for(var route:List.of(PifMailboxWebhookController.NOTIFICATIONS,PifMailboxWebhookController.LIFECYCLE)) {
        var response=new MockHttpServletResponse();
        var request=webhookRequest(route,"validationToken="+URLEncoder.encode(token,StandardCharsets.UTF_8)+"&other=dropped","text/plain",new byte[0]);
        if(route.endsWith("notifications"))webhook.notifications(request,response);else webhook.lifecycle(request,response);
        assertEquals(200,response.getStatus());
        assertTrue(response.getContentType().startsWith("text/plain"));
        assertEquals(token,response.getContentAsString());
        assertEquals("validationToken="+URLEncoder.encode(token,StandardCharsets.UTF_8),received.get().query());
        assertEquals("",received.get().body());
      }
      var repeated=webhookRequest(PifMailboxWebhookController.NOTIFICATIONS,"validationToken=a&validationToken=b","text/plain",new byte[0]);
      assertEquals(400,assertThrows(ApiException.class,()->webhook.notifications(repeated,new MockHttpServletResponse())).status);
      assertEquals(2,calls.get());
    } finally {server.stop(0);}
  }

  @Test void capsTheBodyAndQueryBeforeContactingPifService() throws Exception {
    var received=new AtomicReference<Received>();var calls=new AtomicInteger();
    var server=pifService(received,calls);
    try {
      var webhook=controller("http://127.0.0.1:"+server.getAddress().getPort());
      byte[] atLimit=new byte[PifMailboxWebhookController.MAX_BODY];Arrays.fill(atLimit,(byte)'a');
      var ok=new MockHttpServletResponse();
      webhook.notifications(webhookRequest(PifMailboxWebhookController.NOTIFICATIONS,null,"application/json",atLimit),ok);
      assertEquals(202,ok.getStatus());assertEquals(1,calls.get());

      byte[] over=new byte[PifMailboxWebhookController.MAX_BODY+1];
      assertEquals(413,assertThrows(ApiException.class,()->webhook.notifications(
          webhookRequest(PifMailboxWebhookController.NOTIFICATIONS,null,"application/json",over),new MockHttpServletResponse())).status);
      // A streamed body without Content-Length is still cut off at the cap.
      var chunked=new MockHttpServletRequest("POST",PifMailboxWebhookController.NOTIFICATIONS){
        public long getContentLengthLong(){return -1;}
      };chunked.setContent(over);chunked.setContentType("application/json");
      assertEquals(413,assertThrows(ApiException.class,()->webhook.notifications(chunked,new MockHttpServletResponse())).status);

      String longQuery="validationToken="+"t".repeat(PifMailboxWebhookController.MAX_QUERY);
      assertEquals(414,assertThrows(ApiException.class,()->webhook.lifecycle(
          webhookRequest(PifMailboxWebhookController.LIFECYCLE,longQuery,"text/plain",new byte[0]),new MockHttpServletResponse())).status);
      assertEquals(1,calls.get());
    } finally {server.stop(0);}
  }

  @Test void unavailableOrUnconfiguredPifServiceFailsWithoutFallingBack() throws Exception {
    assertEquals(503,assertThrows(ApiException.class,()->controller(null).notifications(
        webhookRequest(PifMailboxWebhookController.NOTIFICATIONS,null,"application/json","{}".getBytes()),new MockHttpServletResponse())).status);
    assertEquals(503,assertThrows(ApiException.class,()->controller("http://127.0.0.1:1").notifications(
        webhookRequest(PifMailboxWebhookController.NOTIFICATIONS,null,"application/json","{}".getBytes()),new MockHttpServletResponse())).status);
  }

  @Test void onlyTheTwoWebhookPostsSkipAuthentication() throws Exception {
    var verifier=mock(TokenVerifier.class);var sessions=mock(Sessions.class);var rbac=mock(RbacService.class);
    var filter=new ApiSecurity(new Env(new MockEnvironment()),verifier,sessions,rbac);
    for(var path:List.of(PifMailboxWebhookController.NOTIFICATIONS,PifMailboxWebhookController.LIFECYCLE)) {
      var passed=new AtomicBoolean();
      filter.doFilter(new MockHttpServletRequest("POST",path),new MockHttpServletResponse(),(req,res)->passed.set(true));
      assertTrue(passed.get(),path);
    }
    for(var refused:List.of(
        new MockHttpServletRequest("GET",PifMailboxWebhookController.NOTIFICATIONS),
        new MockHttpServletRequest("PUT",PifMailboxWebhookController.LIFECYCLE),
        new MockHttpServletRequest("POST","/api/pif-mailbox"),
        new MockHttpServletRequest("POST","/api/pif-mailbox/"),
        new MockHttpServletRequest("POST","/api/pif-mailbox/subscriptions"),
        new MockHttpServletRequest("POST","/api/pif-mailbox/notifications/"),
        new MockHttpServletRequest("POST","/api/pif-mailbox/notifications/extra"),
        new MockHttpServletRequest("POST","/api/pif-mailbox/notifications;x=y"),
        new MockHttpServletRequest("POST","/api/pif-mailbox/lifecycle/../notifications"),
        new MockHttpServletRequest("POST","/api/pif"),
        new MockHttpServletRequest("POST","/api/pif-test/extractions"))) {
      var response=new MockHttpServletResponse();
      filter.doFilter(refused,response,(req,res)->fail("Unauthenticated handler must not run: "+refused.getRequestURI()));
      // Ambiguous spellings are refused before sign-in is checked.
      boolean ambiguous=refused.getRequestURI().contains(";")||refused.getRequestURI().contains("..");
      assertEquals(ambiguous?400:401,response.getStatus(),refused.getMethod()+" "+refused.getRequestURI());
    }
    verifyNoInteractions(sessions,rbac);
  }

  @Test void handlerMatchesOnlyTheTwoExactPosts() throws Exception {
    var mvc=MockMvcBuilders.standaloneSetup(controller("http://127.0.0.1:1"),
        new FeatureProxyController(new Env(new MockEnvironment()),null)).setControllerAdvice(new ApiErrors()).build();
    // Reaches the webhook handler (pif-service is down here, so 503), never the pif-test proxy.
    mvc.perform(post(PifMailboxWebhookController.NOTIFICATIONS).contentType("application/json").content("{}")).andExpect(status().isServiceUnavailable());
    mvc.perform(post(PifMailboxWebhookController.LIFECYCLE).contentType("application/json").content("{}")).andExpect(status().isServiceUnavailable());
    for(var path:List.of("/api/pif-mailbox","/api/pif-mailbox/subscriptions","/api/pif-mailbox/notifications/extra"))
      mvc.perform(post(path).content("{}").requestAttr("requestId","fixture-request"))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.error").value("Not found"))
          .andExpect(jsonPath("$.code").value("NOT_FOUND"))
          .andExpect(jsonPath("$.requestId").value("fixture-request"));
    var bare=MockMvcBuilders.standaloneSetup(controller("http://127.0.0.1:1"),
        new FeatureProxyController(new Env(new MockEnvironment()),null)).build();
    bare.perform(get(PifMailboxWebhookController.NOTIFICATIONS)).andExpect(status().isMethodNotAllowed());
  }
}
