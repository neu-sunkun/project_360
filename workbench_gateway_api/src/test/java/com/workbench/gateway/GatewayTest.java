package com.workbench.gateway;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.workbench.security.ServiceTokens;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class GatewayTest {
  private static final String NOTIFICATIONS = "/api/services/workflow-platform-notifications";

  @Test void caseProxyRequiresTheModuleForEachEndpoint(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path key = Files.writeString(temp.resolve("recovery.key"), "synthetic_gateway_recovery_key_fixture_123456");
    var environment = new org.springframework.mock.env.MockEnvironment()
        .withProperty("MS_WORKFLOW_PLATFORM_CASES_BASE_URL", base)
        .withProperty("EXECUTION_RECOVERY_GATEWAY_KEY_FILE", key.toString());
    var env = new Env(environment);
    var store = org.mockito.Mockito.mock(com.workbench.rbac.ModuleAccessStore.class);
    var modules = new com.workbench.navigation.ModuleRegistry(env, store);
    var controller = new GatewayController(env, new MachineTokens(env), modules);
    var overrides = Json.map(
        "cases", Json.map("roles", List.of("case-user")),
        "admin-case-configuration", Json.map("roles", List.of("case-config")),
        "admin-executions", Json.map("roles", List.of("execution-operator")),
        "admin-business-calendars", Json.map("roles", List.of("calendar-admin")),
        "admin-workflows", Json.map("roles", List.of("workflow-author")));
    org.mockito.Mockito.when(store.forUser(org.mockito.ArgumentMatchers.any())).thenReturn(overrides);

    record Check(String method, String path, List<String> allowed) {}
    for (var check : List.of(
        new Check("GET", "/cases/page", List.of("case-user")),
        new Check("GET", "/cases/5", List.of("case-user")),
        new Check("POST", "/cases/5/workflow/sync", List.of("case-user")),
        new Check("POST", "/cases/5/workflow/retry", List.of("case-user", "execution-operator")),
        new Check("GET", "/request-types", List.of("case-user", "case-config", "admin")),
        new Check("GET", "/request-types/5", List.of("case-user", "case-config", "admin")),
        new Check("GET", "/request-types/5/audit", List.of("case-config")),
        new Check("POST", "/request-types", List.of("case-config")),
        new Check("POST", "/request-types/5/numbering-schemes", List.of("case-config")),
        new Check("PUT", "/request-types/5/workflow-route", List.of("case-config")),
        new Check("GET", "/workflow-catalog/main", List.of("case-config")),
        new Check("GET", "/configuration-authoring/mine", List.of("case-config")),
        new Check("GET", "/business-calendars", List.of("calendar-admin", "workflow-author")),
        new Check("GET", "/business-calendars/5", List.of("calendar-admin")),
        new Check("POST", "/business-calendars", List.of("calendar-admin")),
        new Check("GET", "/unmapped", List.of("case-user")))) {
      String prefix = "/api/services/workflow-platform-cases/api/v1";
      for (String role : List.of("case-user", "case-config", "admin", "execution-operator",
          "calendar-admin", "workflow-author", "superadmin", "other")) {
        received.clear();
        var req = request(check.method(), prefix + check.path(), List.of(role));
        var response = new MockHttpServletResponse();
        if (check.path().endsWith("/workflow/retry") && check.allowed().contains(role)) {
          var failure = assertThrows(ApiException.class,
              () -> controller.proxy("workflow-platform-cases", req, response));
          assertEquals(403, failure.status);
          assertEquals("EXECUTION_RECOVERY_FORBIDDEN", failure.code);
          assertTrue(received.isEmpty());
        } else if (role.equals("superadmin") || check.allowed().contains(role)) {
          controller.proxy("workflow-platform-cases", req, response);
          assertEquals(200, response.getStatus(), check + " role=" + role);
          assertEquals("/api/v1" + check.path(), received.get("decodedPath"));
        } else {
          var failure = assertThrows(ApiException.class,
              () -> controller.proxy("workflow-platform-cases", req, response), check + " role=" + role);
          assertEquals(403, failure.status);
          assertEquals("MODULE_ACCESS_DENIED", failure.code);
          assertTrue(received.isEmpty());
        }
      }
    }
    org.mockito.Mockito.when(store.forUser(org.mockito.ArgumentMatchers.any())).thenReturn(Map.of());
    var signedIn = request("GET", "/api/services/workflow-platform-cases/api/v1/cases/page", List.of());
    var response = new MockHttpServletResponse();
    controller.proxy("workflow-platform-cases", signedIn, response);
    assertEquals(200, response.getStatus());
    signedIn.removeAttribute("user");
    assertEquals(401, assertThrows(ApiException.class,
        () -> controller.proxy("workflow-platform-cases", signedIn, new MockHttpServletResponse())).status);
  }

  @Test void caseProxyRejectsAmbiguousPathsBeforeApplyingDifferentModulePolicies() {
    var env = new Env(new org.springframework.mock.env.MockEnvironment()
        .withProperty("MS_WORKFLOW_PLATFORM_CASES_BASE_URL", base));
    var controller = new GatewayController(env, new MachineTokens(env));
    for (String path : List.of("/api/v1//configuration-authoring/mine", "/api/v1/%63onfiguration-authoring/mine",
        "/api/v1/configuration-authoring;version=1/mine", "/api/v1/cases/../configuration-authoring/mine")) {
      var req = request("GET", "/api/services/workflow-platform-cases" + path, List.of("case-user"));
      var error = assertThrows(ApiException.class,
          () -> controller.proxy("workflow-platform-cases", req, new MockHttpServletResponse()));
      assertEquals(400, error.status);
    }
    assertTrue(received.isEmpty());
  }

  @ParameterizedTest
  @ValueSource(strings = {"workflow-platform-cases", "workflow-platform"})
  void workflowAndCaseProxiesDenyInternalAndActuatorPathsForEveryRole(String service) {
    var env = new Env(new org.springframework.mock.env.MockEnvironment()
        .withProperty("MS_WORKFLOW_PLATFORM_CASES_BASE_URL", base)
        .withProperty("MS_WORKFLOW_PLATFORM_BASE_URL", base));
    var controller = new GatewayController(env, new MachineTokens(env));
    for (String path : List.of("/api/v1/internal", "/api/v1/internal/cases/5",
        "/api/v1/internal/task-operations/authorize", "/api/v1/internal/case-workflows/catalog",
        "/actuator", "/actuator/health")) {
      for (String method : List.of("GET", "POST", "TRACE")) {
        for (List<String> roles : List.of(List.<String>of(), List.of("case-user"), List.of("admin"), List.of("superadmin"))) {
          var req = request(method, "/api/services/" + service + path, roles);
          var error = assertThrows(ApiException.class,
              () -> controller.proxy(service, req, new MockHttpServletResponse()));
          assertEquals(403, error.status, method + " " + req.getRequestURI());
          assertEquals("MODULE_ACCESS_DENIED", error.code, method + " " + req.getRequestURI());
        }
      }
    }
    assertTrue(received.isEmpty());
  }

  @Test void authoringPublicationCountsUseTheExistingWorkflowProxy() throws Exception {
    for (String kind : List.of("WORKFLOW", "DECISION")) {
      String suffix = "/api/v1/authoring/" + kind + "/awaiting-publication";
      server.createContext(suffix, exchange -> {
        received.put("path", exchange.getRequestURI().getPath());
        received.put("authorization", exchange.getRequestHeaders().getFirst("Authorization"));
        exchange.sendResponseHeaders(403, -1);
        exchange.close();
      });
      var req = request("GET", "/api/services/workflow-platform" + suffix, List.of("workflow-editor"));
      var response = new MockHttpServletResponse();
      gateway.proxy("workflow-platform", req, response);
      assertEquals(suffix, received.get("path"));
      assertEquals("Bearer delegated-token", received.get("authorization"));
      assertEquals(403, response.getStatus());
    }
  }

  @Test void jwtRecoveryUsesBoundServerAssertionAndDoesNotTrustBrowserCredentials() {
    var environment=new org.springframework.mock.env.MockEnvironment().withProperty("SERVICE_AUTH_MODE","jwt")
        .withProperty("MS_WORKFLOW_PLATFORM_BASE_URL",base);
    var env=new Env(environment);gateway=new GatewayController(env,new MachineTokens(env));
    var issuer=org.mockito.Mockito.mock(com.workbench.security.ServiceTokens.class);gateway.serviceTokens=issuer;
    org.mockito.Mockito.when(issuer.issue(org.mockito.ArgumentMatchers.eq("workbench-api"),org.mockito.ArgumentMatchers.eq("workflow-service"),
        org.mockito.ArgumentMatchers.eq(List.of("execution.recover")),org.mockito.ArgumentMatchers.anyMap())).thenReturn("signed-fixture");
    var request=request("POST","/api/services/workflow-platform/api/v1/process-instances/failures/fixture/restart",List.of("superadmin"));
    request.removeHeader("Authorization");request.addHeader("Authorization","Bearer fixture-user");request.addHeader("X-Service-Authorization","Bearer forged");
    request.addHeader("X-Execution-Recovery-Key","forged-key");request.setQueryString("reason=fixture");
    var upstream=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/api/v1/process-instances/failures/fixture/restart"));
    gateway.recovery(request,upstream);
    assertEquals("Bearer signed-fixture",upstream.build().headers().firstValue("X-Service-Authorization").orElseThrow());
    assertTrue(upstream.build().headers().firstValue("X-Execution-Recovery-Key").isEmpty());
    var capture=org.mockito.ArgumentCaptor.forClass(Map.class);
    org.mockito.Mockito.verify(issuer).issue(org.mockito.ArgumentMatchers.eq("workbench-api"),org.mockito.ArgumentMatchers.eq("workflow-service"),org.mockito.ArgumentMatchers.eq(List.of("execution.recover")),capture.capture());
    assertEquals("POST",capture.getValue().get("method"));assertEquals("reason=fixture",capture.getValue().get("query"));
    assertEquals(Json.sha256("Bearer fixture-user"),capture.getValue().get("user_token_hash"));
    org.mockito.Mockito.clearInvocations(issuer);
    assertThrows(ApiException.class,()->gateway.recovery(request("POST",request.getRequestURI(),List.of("user")),upstream));
    // A disguised spelling skips the role check, so it must also leave without any recovery credential.
    for(String path:List.of("/api/services/workflow-platform/api/v1/process-instances/failures/fixture/%72estart",
        "/api/services/workflow-platform/api/v1/process-instances/failures/fixture/restart;x")) {
      var disguised=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/fixture"));
      gateway.recovery(request("POST",path,List.of("user")),disguised);
      assertTrue(disguised.build().headers().map().isEmpty(),path);
    }
    org.mockito.Mockito.verifyNoInteractions(issuer);
  }
  @Test void liveProxyFlushesFirstFrameAndStopsBeforeForwardingAfterSessionRevocation()throws Exception{
    var release=new java.util.concurrent.CountDownLatch(1);
    server.createContext("/live",exchange->{
      exchange.getResponseHeaders().set("Content-Type","text/event-stream");exchange.sendResponseHeaders(200,0);
      try(var output=exchange.getResponseBody()){
        output.write("event: change\ndata: first\n\n".getBytes(StandardCharsets.UTF_8));output.flush();
        try{release.await(5,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
        output.write("event: change\ndata: second\n\n".getBytes(StandardCharsets.UTF_8));output.flush();
      }finally{exchange.close();}
    });
    var sessions=org.mockito.Mockito.mock(com.workbench.security.Sessions.class);gateway.sessions=sessions;
    org.mockito.Mockito.when(sessions.read("fixture-session")).thenReturn(Map.of());
    org.mockito.Mockito.when(sessions.valid(org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.any())).thenReturn(true,false);
    var user=new User("entra","fixture","Synthetic",null,List.of(),Json.map("exp",java.time.Instant.now().plusSeconds(60)),"fixture");
    var response=new MockHttpServletResponse();
    var future=java.util.concurrent.CompletableFuture.runAsync(()->{
      try{gateway.forwardLive(java.net.http.HttpRequest.newBuilder(URI.create(base+"/live")).GET().build(),response,user,"fixture-session");}
      catch(Exception failure){throw new java.util.concurrent.CompletionException(failure);}
    });
    try{
      long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
      while(response.getContentAsByteArray().length==0&&System.nanoTime()<until)Thread.sleep(10);
      assertTrue(response.getContentAsString().contains("first"));release.countDown();future.get(5,java.util.concurrent.TimeUnit.SECONDS);
      assertFalse(response.getContentAsString().contains("second"));
      assertEquals("no-store, no-transform",response.getHeader("Cache-Control"));
      org.mockito.Mockito.verify(sessions,org.mockito.Mockito.never()).authenticate(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyBoolean());
    }finally{release.countDown();}
  }
  HttpServer server;
  String base;
  GatewayController gateway;
  AtomicInteger tokenCalls = new AtomicInteger();
  Map<String, String> received = new HashMap<>();
  String body;

  @BeforeEach
  void setup() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          if (path.equals("/token")) {
            tokenCalls.incrementAndGet();
            byte[] result = "{\"access_token\":\"machine-token\",\"expires_in\":3600}".getBytes();
            exchange.sendResponseHeaders(200, result.length);
            exchange.getResponseBody().write(result);
          } else {
            received.put("path", exchange.getRequestURI().getRawPath());
            received.put("decodedPath", path);
            received.put("method", exchange.getRequestMethod());
            received.put("query", exchange.getRequestURI().getRawQuery());
            exchange
                .getRequestHeaders()
                .forEach((key, value) -> received.put(key.toLowerCase(), value.getFirst()));
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] result = "{\"ok\":true}".getBytes();
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, result.length);
            exchange.getResponseBody().write(result);
          }
          exchange.close();
        });
    server.start();
    base = "http://127.0.0.1:" + server.getAddress().getPort();
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "fixture",
                Json.map(
                    "MS_HR_BASE_URL",
                    base,
                    "UI_ADMIN_BASE_URL",
                    base,
                    "UI_CDB_BASE_URL",
                    base,
                    "MS_FINANCE_BASE_URL",
                    base,
                    "MS_WORKFLOW_PLATFORM_BASE_URL",
                    base,
                    "MS_WORKFLOW_PLATFORM_NOTIFICATIONS_BASE_URL",
                    base,
                    "M2M_TOKEN_ENDPOINT",
                    base + "/token",
                    "MS_HR_M2M_CLIENT_ID",
                    "fixture-client",
                    "MS_HR_M2M_CLIENT_SECRET",
                    "fixture-secret")));
    Env env = new Env(environment);
    gateway = new GatewayController(env, new MachineTokens(env));
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  MockHttpServletRequest request(String method, String path, List<String> roles) {
    MockHttpServletRequest req = new MockHttpServletRequest(method, path);
    req.setAttribute(
        "user",
        new User(
            "entra",
            "22222222-2222-4222-8222-222222222222",
            "Fixture Operator",
            "fixture@example.invalid",
            roles,
            Json.map(
                "tid",
                "11111111-1111-4111-8111-111111111111",
                "oid",
                "22222222-2222-4222-8222-222222222222"),
            "fixture"));
    req.setAttribute("session", Json.map("sessionId", "fixture-session"));
    req.setAttribute("requestId", "fixture-request");
    req.addHeader("Authorization", "Bearer delegated-token");
    return req;
  }

  @Test
  void adminAssetsForwardOnlyCacheValidationAndRejectNonPublicFiles() throws Exception {
    for (String path : List.of("/manifest.json", "/mount.fixture-hash.js")) {
      received.clear();
      var req = request("GET", "/ui/admin" + path, List.of("superadmin"));
      req.addHeader("Cookie", "fixture-cookie");
      req.addHeader("x-session-id", "fixture-session");
      req.addHeader("x-user-roles", "superadmin");
      req.addHeader("If-None-Match", "fixture-etag");
      var response = new MockHttpServletResponse();
      gateway.adminAssets(req, response);
      assertEquals(200, response.getStatus());
      assertEquals("fixture-etag", received.get("if-none-match"));
      for (String header : List.of("authorization", "cookie", "x-session-id", "x-user-roles"))
        assertFalse(received.containsKey(header), header);
    }
    for (String path : List.of("/.env", "/../manifest.json", "/mount.js", "/mount.fixture.js.map", "/src/AccessRights.jsx")) {
      received.clear();
      assertEquals(404, assertThrows(ApiException.class, () -> gateway.adminAssets(
          request("GET", "/ui/admin" + path, List.of()), new MockHttpServletResponse())).status);
      assertTrue(received.isEmpty(), "Rejected files must not reach the upstream");
    }
  }

  @Test
  void cdbAssetsKeepTheSamePublicAssetBoundary() throws Exception {
    for (String path : List.of("/manifest.json", "/mount.fixture-hash.js")) {
      received.clear();
      var req = request("GET", "/ui/cdb" + path, List.of("superadmin"));
      req.addHeader("Cookie", "fixture-cookie");
      req.addHeader("x-session-id", "fixture-session");
      req.addHeader("x-user-roles", "superadmin");
      req.addHeader("If-None-Match", "fixture-etag");
      var response = new MockHttpServletResponse();
      gateway.cdbAssets(req, response);
      assertEquals(200, response.getStatus());
      assertEquals("fixture-etag", received.get("if-none-match"));
      for (String header : List.of("authorization", "cookie", "x-session-id", "x-user-roles"))
        assertFalse(received.containsKey(header), header);
    }
    for (String path : List.of("/.env", "/../manifest.json", "/mount.js", "/mount.fixture.js.map", "/src/AccessRights.jsx")) {
      received.clear();
      assertEquals(404, assertThrows(ApiException.class, () -> gateway.cdbAssets(
          request("GET", "/ui/cdb" + path, List.of()), new MockHttpServletResponse())).status);
      assertTrue(received.isEmpty(), "Rejected files must not reach the upstream");
    }
  }

  @Test
  void rawBodyVerifiedActorAndSpoofedSecretsArePreservedOrStripped() throws Exception {
    var req = request("POST", "/api/services/workflow-platform/api/v1/tasks", List.of("superadmin"));
    req.setContent("<task><name>Fixture</name></task>".getBytes());
    req.addHeader("Content-Type", "application/xml");
    req.addHeader("x-actor", "spoofed");
    req.addHeader("x-execution-recovery-key", "spoofed-secret");
    req.addHeader("Cookie", "browser-cookie");
    var response = new MockHttpServletResponse();
    gateway.proxy("workflow-platform", req, response);
    assertEquals(200, response.getStatus());
    assertEquals("<task><name>Fixture</name></task>", body);
    assertEquals(
        "entra-11111111-1111-4111-8111-111111111111-22222222-2222-4222-8222-222222222222",
        received.get("x-actor"));
    assertEquals("Bearer delegated-token", received.get("authorization"));
    assertEquals("superadmin,sup", received.get("x-user-roles"));
    assertEquals("Fixture Operator", received.get("x-user-name"));
    assertEquals("fixture@example.invalid", received.get("x-user-email"));
    assertFalse(received.containsKey("cookie"));
    assertFalse(received.containsKey("x-execution-recovery-key"));
  }

  @Test
  void m2mIsCachedAndRecoveryIsSupervisorOnly() throws Exception {
    assertEquals(403,assertThrows(ApiException.class,()->gateway.proxy("hr",request("GET","/api/services/hr/summary",List.of("sup")),new MockHttpServletResponse())).status);
    for (int i = 0; i < 2; i++)
      gateway.proxy(
          "hr",
          request("GET", "/api/services/hr/summary", List.of("superadmin")),
          new MockHttpServletResponse());
    assertEquals(1, tokenCalls.get());
    assertEquals("Bearer machine-token", received.get("authorization"));
    ApiException denied =
        assertThrows(
            ApiException.class,
            () ->
                gateway.proxy(
                    "workflow-platform",
                    request(
                        "POST",
                        "/api/services/workflow-platform/api/v1/process-instances/failures/fixture/restart",
                        List.of("user")),
                    new MockHttpServletResponse()));
    assertEquals(403, denied.status);
  }

  @Test
  void aggregationRetainsContractAndRoleGuard() {
    var aggregate = new Aggregates(gateway);
    var result =
        aggregate.aggregate("overview", request("GET", "/api/aggregate/overview", List.of("superadmin")));
    assertEquals(200, result.getStatusCode().value());
    assertEquals(false, Json.object(result.getBody()).get("partial"));
    assertEquals(
        403,
        assertThrows(
                ApiException.class,
                () ->
                    aggregate.aggregate(
                        "overview", request("GET", "/api/aggregate/overview", List.of("user"))))
            .status);
  }

  @Test
  void configuredAggregateCannotCallTheNotificationService() {
    gateway.registry = Json.map("aggregates", List.of(Json.map("path", "/fixture", "roles", List.of("superadmin"),
        "calls", List.of(Json.map("key", "templates", "serviceKey", "workflow-platform-notifications",
            "path", "/api/v1/templates")))));
    var response = new Aggregates(gateway).aggregate("fixture",
        request("GET", "/api/aggregate/fixture", List.of("superadmin")));
    assertEquals(502, response.getStatusCode().value());
    var result = Json.object(Json.object(response.getBody()).get("results"));
    assertEquals(Json.map("status", "error", "code", "NOTIFICATION_ROUTE_FORBIDDEN"), result.get("templates"));
    assertTrue(received.isEmpty());
  }
  void configureRecovery(String name, Path key) {
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture",
        Json.map("MS_WORKFLOW_PLATFORM_NOTIFICATIONS_BASE_URL", base, name, key.toString())));
    var env = new Env(environment);
    gateway = new GatewayController(env, new MachineTokens(env));
  }

  @Test
  void smtpRetryUsesOnlyServerKeyAndLegacyFileSettingStillWorks() throws Exception {
    Path key = Files.createTempFile("notification-recovery-fixture-", ".key");
    try {
      Files.writeString(key, "synthetic-recovery-fixture-key-1234567890");
      for (String setting : List.of("NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE", "NOTIFICATION_DLQ_GATEWAY_KEY_FILE")) {
        configureRecovery(setting, key);
        received.clear();
        var req = request("POST", "/api/services/workflow-platform-notifications/api/v1/deliveries/123/retry", List.of("superadmin"));
        req.addHeader("x-notification-recovery-key", "spoofed-new-key");
        req.addHeader("x-notification-dlq-key", "spoofed-legacy-key");
        var response = new MockHttpServletResponse();
        gateway.proxy("workflow-platform-notifications", req, response);
        assertEquals(200, response.getStatus());
        assertEquals("synthetic-recovery-fixture-key-1234567890", received.get("x-notification-recovery-key"));
        assertFalse(received.containsKey("x-notification-dlq-key"));
      }
    } finally { Files.deleteIfExists(key); }
  }

  @Test
  void smtpRetryFailsClosedForRoleOrMissingCredential() {
    for (var roles : List.of(List.of("user"), List.of("sup"), List.of("superadmin"))) {
      var denied = assertThrows(ApiException.class, () -> gateway.proxy("workflow-platform-notifications",
          request("POST", "/api/services/workflow-platform-notifications/api/v1/deliveries/123/retry", roles),
          new MockHttpServletResponse()));
      assertEquals(roles.contains("superadmin") ? 503 : 403, denied.status);
      assertEquals(roles.contains("superadmin") ? "NOTIFICATION_RECOVERY_NOT_CONFIGURED" : "NOTIFICATION_RECOVERY_FORBIDDEN", denied.code);
      assertTrue(received.isEmpty());
    }
    var bypass = request("POST", NOTIFICATIONS + "/api/v1/deliveries/123/retry", List.of("superadmin"));
    bypass.setAttribute("user", new User("bypass", "fixture", null, null, List.of("superadmin"), Map.of(), "fixture"));
    assertNotificationDenied(bypass);
  }

  @Test
  void notificationProxySendsOnlyItsOwnBoundServiceTokenInJwtMode(@TempDir Path directory) throws Exception {
    var key = new ECKeyGenerator(Curve.P_256).keyID("fixture-signing").generate();
    Path signing = Files.writeString(directory.resolve("signing.json"), key.toJSONString());
    Path clients = Files.writeString(directory.resolve("clients.json"), "{}");
    var settings = new MockEnvironment()
        .withProperty("MS_WORKFLOW_PLATFORM_NOTIFICATIONS_BASE_URL", base)
        .withProperty("SERVICE_AUTH_MODE", "jwt")
        .withProperty("SERVICE_JWT_TRANSPORT", "insecure-http-test")
        .withProperty("SERVICE_AUTH_HTTP_TEST_NAMESPACE", "dev")
        .withProperty("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS", base)
        .withProperty("SERVICE_JWT_ISSUER", "fixture-issuer")
        .withProperty("SERVICE_JWT_SIGNING_KEY_FILE", signing.toString())
        .withProperty("SERVICE_JWT_CLIENTS_FILE", clients.toString());
    var env = new Env(settings);
    gateway = new GatewayController(env, new MachineTokens(env));
    gateway.serviceTokens = new ServiceTokens(env);

    String path = "/api/v1/templates";
    var req = request("GET", NOTIFICATIONS + path, List.of("workflow-editor"));
    req.setQueryString("fixture=a%2Fb");
    req.addHeader("x-SeRvIcE-aUtHoRiZaTiOn", "Bearer forged");
    var response = new MockHttpServletResponse();
    gateway.proxy("workflow-platform-notifications", req, response);
    assertEquals(200, response.getStatus());
    String header = received.get("x-service-authorization");
    assertNotNull(header);
    assertTrue(header.startsWith("Bearer "));
    var jwt = SignedJWT.parse(header.substring(7));
    assertEquals(ServiceTokens.TYPE, jwt.getHeader().getType());
    assertEquals(JWSAlgorithm.ES256, jwt.getHeader().getAlgorithm());
    assertTrue(jwt.verify(new ECDSAVerifier(key.toPublicJWK())));
    var claims = jwt.getJWTClaimsSet();
    assertEquals("fixture-issuer", claims.getIssuer());
    assertEquals("workbench-api", claims.getSubject());
    assertEquals(List.of("notification"), claims.getAudience());
    assertEquals("notification.gateway", claims.getStringClaim("scope"));
    assertEquals("GET", claims.getStringClaim("method"));
    assertEquals(path, claims.getStringClaim("path"));
    assertEquals("fixture=a%2Fb", claims.getStringClaim("query"));
    assertEquals("entra-11111111-1111-4111-8111-111111111111-22222222-2222-4222-8222-222222222222",
        claims.getStringClaim("actor"));
    assertEquals("fixture-session", claims.getStringClaim("sid"));
    assertEquals(Json.sha256("Bearer delegated-token"), claims.getStringClaim("user_token_hash"));

    gateway.routes.getFirst().put("forwardAuthorization", false);
    received.clear();
    gateway.proxy("workflow-platform-notifications", request("GET", NOTIFICATIONS + path,
        List.of("workflow-editor")), new MockHttpServletResponse());
    assertFalse(received.containsKey("authorization"));
    var withoutBearer = SignedJWT.parse(received.get("x-service-authorization").substring(7));
    assertNull(withoutBearer.getJWTClaimsSet().getStringClaim("user_token_hash"));
    gateway.routes.getFirst().put("forwardAuthorization", true);

    settings.withProperty("SERVICE_JWT_TRANSPORT", "tls");
    gateway.serviceTokens = new ServiceTokens(env);
    received.clear();
    var unprotected = assertThrows(ApiException.class, () -> gateway.proxy(
        "workflow-platform-notifications", req, new MockHttpServletResponse()));
    assertEquals(503, unprotected.status);
    assertTrue(received.isEmpty());

    gateway.serviceTokens = org.mockito.Mockito.mock(ServiceTokens.class);
    var denied = request("POST", NOTIFICATIONS + "/api/v1/notifications", List.of("superadmin"));
    denied.addHeader(ServiceTokens.HEADER, "Bearer forged");
    assertNotificationDenied(denied);
    org.mockito.Mockito.verifyNoInteractions(gateway.serviceTokens);

    settings.withProperty("SERVICE_AUTH_MODE", "shared-key");
    received.clear();
    response = new MockHttpServletResponse();
    var sharedKeyRequest = request("GET", NOTIFICATIONS + path, List.of("workflow-editor"));
    sharedKeyRequest.addHeader(ServiceTokens.HEADER, "Bearer forged");
    gateway.proxy("workflow-platform-notifications", sharedKeyRequest, response);
    assertEquals(200, response.getStatus());
    assertFalse(received.containsKey("x-service-authorization"));
    org.mockito.Mockito.verifyNoInteractions(gateway.serviceTokens);
  }

  @Test
  void notificationRouteEnforcesPathMethodAndRole() throws Exception {
    var emailRoles = Set.of("email-template-editor", "email-template-publisher", "superadmin");
    var readRoles = Set.of("email-template-editor", "email-template-publisher", "workflow-editor", "workflow-publisher", "superadmin");
    record Rule(String method, String path, Set<String> roles) {}
    for (var rule : List.of(
        new Rule("GET", "/templates", readRoles),
        new Rule("GET", "/templates/published-page", readRoles),
        new Rule("GET", "/templates/email.notice/versions", readRoles),
        new Rule("GET", "/templates/email.notice/versions/2", readRoles),
        new Rule("GET", "/templates/email.notice/draft", emailRoles),
        new Rule("PUT", "/templates/email.notice/draft", emailRoles),
        new Rule("GET", "/template-authoring", emailRoles),
        new Rule("PUT", "/template-authoring/drafts/email-draft", emailRoles),
        new Rule("POST", "/template-authoring/drafts/email-draft/submit", emailRoles),
        new Rule("GET", "/template-authoring/drafts/email-draft/revisions/2", emailRoles),
        new Rule("POST", "/template-authoring/drafts/email-draft/publish", emailRoles),
        new Rule("POST", "/template-authoring/drafts/email-draft/restart-latest", emailRoles),
        new Rule("GET", "/recipient-groups", emailRoles),
        new Rule("GET", "/recipient-groups/ops.team", emailRoles),
        new Rule("PUT", "/recipient-groups/ops.team", Set.of("email-template-editor", "superadmin")))) {
      for (String role : List.of("email-template-editor", "email-template-publisher", "workflow-editor",
          "workflow-publisher", "superadmin", "sup", "user")) {
        String suffix = "/api/v1" + rule.path();
        var req = request(rule.method(), NOTIFICATIONS + suffix, List.of(role));
        req.setQueryString("fixture=a%2Fb");
        req.addHeader("x-notification-recovery-key", "spoofed-key");
        if (rule.roles().contains(role)) {
          received.clear();
          var response = new MockHttpServletResponse();
          gateway.proxy("workflow-platform-notifications", req, response);
          assertEquals(200, response.getStatus());
          assertEquals(suffix, received.get("path"));
          assertEquals(rule.method(), received.get("method"));
          assertEquals("fixture=a%2Fb", received.get("query"));
          assertFalse(received.containsKey("x-notification-recovery-key"));
        } else {
          assertNotificationDenied(req);
        }
      }
    }
  }

  @Test
  void notificationRouteRejectsUnknownMethodsPathsAndAmbiguousSpellings() {
    for (String path : List.of("/templates", "/templates/published-page", "/templates/email/versions",
        "/templates/email/versions/2", "/recipient-groups", "/recipient-groups/ops", "/deliveries")) {
      assertNotificationDenied(request("POST", NOTIFICATIONS + "/api/v1" + path, List.of("superadmin")));
    }
    for (String path : List.of("/notifications", "/notifications/outcomes", "/dead-letters/replay",
        "/templates/email/draft/publish", "/unknown", "/template-authoring-other/drafts",
        "/template-authoring//drafts", "/template-authoring/%2Fdrafts", "/template-authoring/%2fdrafts",
        "/template-authoring/%5Cdrafts", "/template-authoring/\\drafts", "/template-authoring/drafts;v=1",
        "/template-authoring/./drafts", "/template-authoring/../notifications",
        "/template-authoring/%2e/drafts", "/template-authoring/%2E%2E/notifications",
        "/template-authoring/%252e%252e/notifications")) {
      assertNotificationDenied(request("POST", NOTIFICATIONS + "/api/v1" + path, List.of("superadmin")));
    }
    assertNotificationDenied(request("GET", NOTIFICATIONS + "/api/v1/deliveries/123/retry", List.of("superadmin")));
    assertNotificationDenied(request("TRACE", NOTIFICATIONS + "/api/v1/templates", List.of("superadmin")));
    assertNotificationDenied(request("TRACE", NOTIFICATIONS + "/api/v1/template-authoring/drafts", List.of("superadmin")));
    assertNotificationDenied(request("GET", NOTIFICATIONS + ";v=1/api/v1/templates", List.of("superadmin")));
    var unverified = request("GET", NOTIFICATIONS + "/api/v1/templates", List.of("superadmin"));
    unverified.setAttribute("user", new User("entra", " ", null, null, List.of("superadmin"), Map.of(), "fixture"));
    assertNotificationDenied(unverified);
    unverified.setAttribute("user", new User("bypass", "fixture", null, null, List.of("superadmin"), Map.of(), "fixture"));
    assertNotificationDenied(unverified);
  }

  @Test
  void notificationAllowlistDoesNotApplyToOtherServices() throws Exception {
    var response = new MockHttpServletResponse();
    var req = request("GET", "/api/services/workflow-platform/api/v1/notifications", List.of("user"));
    req.addHeader(ServiceTokens.HEADER, "Bearer forged");
    gateway.proxy("workflow-platform", req, response);
    assertEquals(200, response.getStatus());
    assertEquals("/api/v1/notifications", received.get("path"));
    assertFalse(received.containsKey("x-service-authorization"));
  }

  @Test
  void notificationRouteRejectsOtherMethodsAndNoncanonicalEndpoints() {
    for (String role : List.of("sup", "superadmin")) {
      assertNotificationDenied(request("HEAD", NOTIFICATIONS + "/api/v1/deliveries", List.of(role)));
    }
    for (String method : List.of("DELETE", "PATCH")) {
      assertNotificationDenied(request(method, NOTIFICATIONS + "/api/v1/recipient-groups/ops.team",
          List.of("email-template-editor")));
    }
    for (String suffix : List.of("", "/api/v1/deliveries/", "/api/v1/templates/", "/api/v1/recipient-groups/",
        "/api/v1/Templates", "/api/v1/templates/x/versions/abc")) {
      assertNotificationDenied(request("GET", NOTIFICATIONS + suffix, List.of("superadmin")));
    }
    var mismatch = assertThrows(ApiException.class, () -> gateway.proxy("other",
        request("GET", NOTIFICATIONS + "/api/v1/templates", List.of("superadmin")), new MockHttpServletResponse()));
    assertEquals(403, mismatch.status);
    assertEquals("NOTIFICATION_ROUTE_FORBIDDEN", mismatch.code);
    assertTrue(received.isEmpty());
  }

  @Test
  void springDispatchRejectsAmbiguousNotificationPathsBeforeForwarding() throws Exception {
    var mvc = MockMvcBuilders.standaloneSetup(gateway).setControllerAdvice(new ApiErrors()).build();
    var principal = request("GET", NOTIFICATIONS, List.of("superadmin")).getAttribute("user");
    mvc.perform(get(URI.create(NOTIFICATIONS + "/api/v1/templates")).requestAttr("user", principal))
        .andExpect(status().isOk());
    assertEquals("/api/v1/templates", received.get("path"));
    received.clear();

    for (String path : List.of(NOTIFICATIONS.replace("notifications", "notification%73") + "/api/v1/templates",
        NOTIFICATIONS + ";v=1/api/v1/templates", NOTIFICATIONS + "//api/v1/templates",
        NOTIFICATIONS + "/api/v1/template-authoring/%2Fdrafts",
        NOTIFICATIONS + "/api/v1/template-authoring/drafts;v=1",
        NOTIFICATIONS + "/api/v1/template-authoring/../templates")) {
      mvc.perform(get(URI.create(path)).requestAttr("user", principal))
          .andExpect(handler().methodName("proxy"))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("NOTIFICATION_ROUTE_FORBIDDEN"));
      assertTrue(received.isEmpty(), path);
    }
  }

  @Test
  void notificationRouteRejectsAnUpstreamPathDifferentFromTheAuthorizedPath() {
    var env = new Env(new org.springframework.mock.env.MockEnvironment()
        .withProperty("MS_WORKFLOW_PLATFORM_NOTIFICATIONS_BASE_URL", base + "/other"));
    gateway = new GatewayController(env, new MachineTokens(env));
    assertNotificationDenied(request("GET", NOTIFICATIONS + "/api/v1/templates", List.of("superadmin")));
  }

  @Test
  void deliveriesListUsesOnlyTheServerRecoveryKey() throws Exception {
    Path key = Files.createTempFile("notification-recovery-fixture-", ".key");
    try {
      Files.writeString(key, "synthetic-recovery-fixture-key-1234567890");
      configureRecovery("NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE", key);
      String path = NOTIFICATIONS + "/api/v1/deliveries";
      var req = request("GET", path, List.of("superadmin"));
      req.addHeader("x-notification-recovery-key", "spoofed-key");
      req.addHeader("x-notification-dlq-key", "spoofed-legacy-key");
      var response = new MockHttpServletResponse();
      gateway.proxy("workflow-platform-notifications", req, response);
      assertEquals(200, response.getStatus());
      assertEquals("/api/v1/deliveries", received.get("path"));
      assertEquals("synthetic-recovery-fixture-key-1234567890", received.get("x-notification-recovery-key"));
      assertEquals("superadmin,sup", received.get("x-user-roles"));
      assertFalse(received.containsKey("x-notification-dlq-key"));
      for (String role : List.of("sup", "user", "email-template-editor", "email-template-publisher", "workflow-editor", "workflow-publisher")) {
        assertNotificationDenied(request("GET", path, List.of(role)));
      }
      req.setAttribute("user", new User("entra", " ", null, null, List.of("superadmin"), Map.of(), "fixture"));
      assertNotificationDenied(req);
      configureRecovery("NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE", key.resolve("missing"));
      var missing = assertThrows(ApiException.class, () -> gateway.proxy("workflow-platform-notifications",
          request("GET", path, List.of("superadmin")), new MockHttpServletResponse()));
      assertEquals(503, missing.status);
      assertEquals("NOTIFICATION_RECOVERY_NOT_CONFIGURED", missing.code);
      assertTrue(received.isEmpty());
    } finally { Files.deleteIfExists(key); }
  }

  private void assertNotificationDenied(MockHttpServletRequest request) {
    received.clear();
    var denied = assertThrows(ApiException.class, () -> gateway.proxy("workflow-platform-notifications", request,
        new MockHttpServletResponse()), request.getMethod() + " " + request.getRequestURI());
    assertEquals(403, denied.status);
    assertEquals("NOTIFICATION_ROUTE_FORBIDDEN", denied.code);
    assertTrue(received.isEmpty());
  }

  @Test
  void entraDelegationForwardsUserTokenWithoutRecoveryKeyAndStripsSpoofedHeaders() throws Exception {
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture", Json.map(
        "MS_WORKFLOW_PLATFORM_BASE_URL", base, "DELEGATION_AUTH_MODE", "entra",
        "EXECUTION_RECOVERY_GATEWAY_KEY_FILE", "/missing-fixture-key")));
    var env = new Env(environment); gateway = new GatewayController(env, new MachineTokens(env));
    for (String path : List.of("/api/services/workflow-platform/api/v1/delegation/metadata",
        "/api/services/workflow-platform/api/v1/delegation/periods",
        "/api/services/workflow-platform/api/v1/tasks/fixture/complete")) {
      received.clear();
      var req = request(path.endsWith("complete") ? "POST" : "GET", path, List.of("fin"));
      req.addHeader("X-Delegation-Key", "spoofed"); req.addHeader("X-Actor", "spoofed");
      req.addHeader("X-User-Roles", "superadmin");
      gateway.proxy("workflow-platform", req, new MockHttpServletResponse());
      assertEquals("Bearer delegated-token", received.get("authorization"));
      assertEquals("fin", received.get("x-user-roles"));
      assertFalse(received.containsKey("x-delegation-key"));
      assertFalse(received.containsKey("x-execution-recovery-key"));
      assertNotEquals("spoofed", received.get("x-actor"));
    }
    var missing = request("GET", "/api/services/workflow-platform/api/v1/delegation/metadata", List.of("fin"));
    missing.removeHeader("Authorization");
    assertEquals(401, assertThrows(ApiException.class, () -> gateway.proxy("workflow-platform", missing, new MockHttpServletResponse())).status);
    var bypass = request("GET", "/api/services/workflow-platform/api/v1/delegation/metadata", List.of("superadmin"));
    bypass.setAttribute("user", new User("bypass", "fixture", "fixture", "fixture", List.of("superadmin"), Map.of(), "fixture"));
    assertEquals(403, assertThrows(ApiException.class, () -> gateway.proxy("workflow-platform", bypass, new MockHttpServletResponse())).status);
    var restart = request("POST", "/api/services/workflow-platform/api/v1/process-instances/failures/fixture/restart", List.of("superadmin"));
    assertEquals(503, assertThrows(ApiException.class, () -> gateway.proxy("workflow-platform", restart, new MockHttpServletResponse())).status);
  }

  @Test void jwtModeRetainsEntraWithoutAnyLegacyDelegationKey()throws Exception {
    var environment=new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture",Json.map(
        "MS_WORKFLOW_PLATFORM_BASE_URL",base,"SERVICE_AUTH_MODE","jwt","DELEGATION_AUTH_MODE","gateway-key",
        "MS_WORKFLOW_PLATFORM_CASES_BASE_URL",base,
        "EXECUTION_RECOVERY_GATEWAY_KEY_FILE","/missing-fixture-key")));
    var env=new Env(environment);gateway=new GatewayController(env,new MachineTokens(env));
    var service=org.mockito.Mockito.mock(com.workbench.security.ServiceTokens.class);
    org.springframework.test.util.ReflectionTestUtils.setField(gateway,"serviceTokens",service);
    var request=request("GET","/api/services/workflow-platform/api/v1/delegation/metadata",List.of("fin"));
    request.addHeader("X-Delegation-Key","forged");gateway.proxy("workflow-platform",request,new MockHttpServletResponse());
    assertEquals("Bearer delegated-token",received.get("authorization"));assertFalse(received.containsKey("x-delegation-key"));
    org.mockito.Mockito.verify(service).requireTransport(org.mockito.ArgumentMatchers.any());
    var cases=request("GET","/api/services/workflow-platform-cases/api/v1/cases/page",List.of("fin"));
    gateway.proxy("workflow-platform-cases",cases,new MockHttpServletResponse());
    org.mockito.Mockito.verify(service,org.mockito.Mockito.times(2)).requireTransport(org.mockito.ArgumentMatchers.any());
  }

}
