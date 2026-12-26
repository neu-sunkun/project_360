package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.security.User;
import com.workbench.shared.Env;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.*;
import org.springframework.mock.web.*;

class InhouseSystemsProxyTest {
  @Test void unrecognisedProxyPathIsNotSentToTheExportService() {
    var environment = new org.springframework.mock.env.MockEnvironment()
        .withProperty("EXPORT_SERVICE_URL", "http://export.invalid");
    var http = mock(FeatureHttp.class);
    var proxy = new FeatureProxyController(new Env(environment), http);
    var request = new MockHttpServletRequest("GET", "/api/%65xports/1");
    request.setAttribute("user", new User("fixture", "verified", "Fixture", null, List.of(), Map.of(), ""));
    var error = assertThrows(com.workbench.shared.ApiException.class,
        () -> proxy.proxy(request, new MockHttpServletResponse()));
    assertEquals(404, error.status);
    verifyNoInteractions(http);
  }

  @Test void retiredRwsUrlCannotReceiveRequestsWithoutInhouseSystemsConfigured() {
    var environment = new org.springframework.mock.env.MockEnvironment()
        .withProperty("RWS_SERVICE_URL", "http://retired.invalid");
    var http = mock(FeatureHttp.class);
    var proxy = new FeatureProxyController(new Env(environment), http);
    var request = new MockHttpServletRequest("GET", "/api/inhouse-systems/rws/accounts");
    request.setAttribute("user", new User("fixture", "verified", "Fixture", null, List.of(), Map.of(), ""));
    var error = assertThrows(com.workbench.shared.ApiException.class,
        () -> proxy.proxy(request, new MockHttpServletResponse()));
    assertEquals(503, error.status);
    verifyNoInteractions(http);
  }

  @Test void bothExistingApiPathsAndVerifiedIdentityReachTheCombinedService() throws Exception {
    var credentials=new FeatureTestCredentials(java.nio.file.Files.createTempDirectory("feature-proxy"));
    var seenPath = new AtomicReference<String>();
    var seenIdentity = new AtomicReference<String>();
    var seenKey = new AtomicReference<String>();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      seenPath.set(exchange.getRequestURI().toString());
      seenIdentity.set(FeatureProxyTest.verifiedActor(credentials,"inhousesystems",exchange).oid());
      seenKey.set(exchange.getRequestHeaders().getFirst(ServiceChannel.KEY));
      byte[] content = "{\"fixture\":true}".getBytes();
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, content.length);
      exchange.getResponseBody().write(content);
      exchange.close();
    });
    server.start();
    try {
      var environment = new StandardEnvironment();
      environment.getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
          "INHOUSESYSTEMS_SERVICE_URL", "http://127.0.0.1:" + server.getAddress().getPort(),
          "PDPA_SERVICE_URL", "http://retired.invalid", "RWS_SERVICE_URL", "http://retired.invalid")));
      var channel = credentials.channel("gateway");
      var proxy = new FeatureProxyController(new Env(environment), new FeatureHttp(channel));
      var user = new User("fixture", "verified", "Fixture", null, List.of("reviewer"), Map.of(), "");
      for (String domain : List.of("pdpa", "rws")) {
        String path = "/api/inhouse-systems/" + domain + "/accounts";
        var request = new MockHttpServletRequest("GET", path);
        request.setQueryString("size=2");
        request.setAttribute("user", user);
        request.addHeader(ServiceChannel.IDENTITY, "spoofed");
        request.addHeader(ServiceChannel.KEY, "spoofed");
        var response = new MockHttpServletResponse();
        proxy.proxy(request, response);
        assertEquals(200, response.getStatus());
        assertEquals("{\"fixture\":true}", response.getContentAsString());
        assertEquals(path + "?size=2", seenPath.get());
        assertEquals(user.oid(), seenIdentity.get());
        assertNull(seenKey.get());
      }
    } finally { server.stop(0); }
  }
}
