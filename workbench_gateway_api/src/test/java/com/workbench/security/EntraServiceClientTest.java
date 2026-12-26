package com.workbench.security;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.shared.*;
import jakarta.servlet.http.Cookie;
import java.net.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;

class EntraServiceClientTest {
  @TempDir Path temp;
  @Test void privateCookieExchangeReturnsServerTokenAndWritesRequireCsrfAndExactOrigin()throws Exception {
    var key=temp.resolve("channel.key");Files.writeString(key,"synthetic-channel-credential-long-enough");
    String binding="20000000-0000-0000-0000-000000000001",csrf="synthetic-csrf-credential-long-enough";
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/internal/session/workbench",exchange->{
      assertEquals("synthetic-channel-credential-long-enough",exchange.getRequestHeaders().getFirst("X-Entra-Service-Key"));
      assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
      assertEquals("ENTRA_WORKBENCH=synthetic-cookie-value-long-enough",exchange.getRequestHeaders().getFirst("Cookie"));
      byte[] body=Json.encode(Json.map("accessToken","server-held-token","application","workbench","bindingId",binding,"csrf",csrf)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
    });server.start();
    try {
      var env=new Env(new MockEnvironment().withProperty("ENTRA_AUTH_MODE","service").withProperty("ENTRA_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort())
        .withProperty("ENTRA_SERVICE_ALLOW_HTTP","true").withProperty("ENTRA_SERVICE_KEY_FILE",key.toString()));
      var service=new EntraServiceClient(env);var request=new MockHttpServletRequest("GET","/api/me");
      request.setCookies(new Cookie("ENTRA_WORKBENCH","synthetic-cookie-value-long-enough"),new Cookie("unrelated","do-not-forward"));
      request.addHeader("Authorization","Bearer forged-browser-token");
      assertEquals("server-held-token",service.resolve(request,new MockHttpServletResponse()).accessToken());
      assertEquals("Bearer server-held-token",EntraServiceClient.authorized(request,"server-held-token").getHeader("Authorization"));
      request.setMethod("POST");
      assertEquals(403,assertThrows(ApiException.class,()->service.resolve(request,new MockHttpServletResponse())).status);
      request.addHeader("Origin","http://localhost:5173");request.addHeader("X-CSRF-Token",csrf);
      assertDoesNotThrow(()->service.resolve(request,new MockHttpServletResponse()));
      request.removeHeader("Origin");request.addHeader("Origin","https://unregistered.example");
      assertEquals(403,assertThrows(ApiException.class,()->service.resolve(request,new MockHttpServletResponse())).status);
    }finally{server.stop(0);}
  }
}
