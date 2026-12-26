package com.workbench.graph;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.*;
import org.springframework.mock.web.MockHttpServletRequest;

class MicrosoftGraphClientTest {
  static final String TENANT = "11111111-1111-4111-8111-111111111111",
      CLIENT = "22222222-2222-4222-8222-222222222222",
      GROUP1 = "33333333-3333-4333-8333-333333333333",
      GROUP2 = "44444444-4444-4444-8444-444444444444";

  static class MutableClock extends Clock {
    Instant time = Instant.parse("2026-01-01T00:00:00Z");

    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    public Clock withZone(ZoneId zone) {
      return this;
    }

    public Instant instant() {
      return time;
    }
  }

  MutableClock clock = new MutableClock();
  List<HttpRequest> requests = new ArrayList<>();

  Env env(Map<String, Object> changes) {
    Map<String, Object> values =
        Json.map(
            "ENTRA_GRAPH_ENABLED",
            "true",
            "ENTRA_TENANT_ID",
            TENANT,
            "ENTRA_GRAPH_TENANT_ID",
            TENANT,
            "ENTRA_GRAPH_CLIENT_ID",
            CLIENT,
            "ENTRA_GRAPH_CLIENT_SECRET",
            "fixture-secret",
            "ENTRA_GRAPH_CLIENT_SECRET_FILE",
            "",
            "ENTRA_GRAPH_ADMIN_OIDS",
            "");
    values.putAll(changes);
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture", values));
    return new Env(environment);
  }

  MicrosoftGraphClient.Reply reply(int status, Object body) {
    return new MicrosoftGraphClient.Reply(status, Map.of(), Json.encode(body));
  }

  MicrosoftGraphClient.Reply token() {
    return reply(
        200, Json.map("access_token", "fixture-token", "token_type", "Bearer", "expires_in", 3600));
  }

  Map<String, Object> group(String id, String name) {
    return Json.map(
        "id",
        id,
        "displayName",
        name,
        "securityEnabled",
        true,
        "mailEnabled",
        false,
        "groupTypes",
        List.of());
  }

  MicrosoftGraphClient client(Env env, MicrosoftGraphClient.Transport transport) {
    return new MicrosoftGraphClient(
        env,
        request -> {
          requests.add(request);
          return transport.send(request);
        },
        clock,
        ms -> {},
        MicrosoftGraphClient.GRAPH,
        "https://login.microsoftonline.com/");
  }

  @Test
  void paginatesProjectsSortsDeduplicatesAndCachesCompleteCatalogue() {
    AtomicInteger tokens = new AtomicInteger(), pages = new AtomicInteger();
    var service =
        client(
            env(Map.of()),
            request -> {
              if (request.uri().getPath().endsWith("/token")) {
                tokens.incrementAndGet();
                assertEquals("POST", request.method());
                return token();
              }
              pages.incrementAndGet();
              assertEquals(
                  "Bearer fixture-token", request.headers().firstValue("Authorization").orElse(""));
              if (request.uri().getQuery().contains("skiptoken"))
                return reply(
                    200, Json.map("value", List.of(group(GROUP2, "Alpha"), group(GROUP1, "Zulu"))));
              return reply(
                  200,
                  Json.map(
                      "value",
                      List.of(group(GROUP1, "Zulu")),
                      "@odata.nextLink",
                      "https://graph.microsoft.com/v1.0/groups?$skiptoken=fixture"));
            });
    var first = service.groups();
    assertEquals(2, first.items().size());
    assertEquals("Alpha", first.items().getFirst().get("displayName"));
    assertFalse(first.cached());
    assertEquals(5, first.items().getFirst().size());
    assertTrue(service.groups().cached());
    assertEquals(1, tokens.get());
    assertEquals(2, pages.get());
    clock.time = clock.time.plusSeconds(301);
    assertFalse(service.groups().cached());
    assertEquals(1, tokens.get());
    assertEquals(4, pages.get());
  }

  @Test
  void disabledMissingAndCrossTenantConfigurationFailWithoutNetwork() {
    for (Map<String, Object> invalid :
        List.<Map<String, Object>>of(
            Map.of("ENTRA_GRAPH_ENABLED", "false"),
            Map.of("ENTRA_GRAPH_CLIENT_SECRET", ""),
            Map.of("ENTRA_GRAPH_TENANT_ID", CLIENT))) {
      var service =
          client(
              env(invalid),
              request -> {
                fail("No network call permitted");
                return token();
              });
      assertEquals(503, assertThrows(ApiException.class, service::groups).status);
      assertEquals(false, service.configuration().get("configured"));
    }
  }

  @Test
  void permissionFailureIsNotAnEndUserAuthenticationErrorAndIsNotCached() {
    var service =
        client(
            env(Map.of()),
            request ->
                request.uri().getPath().endsWith("/token")
                    ? token()
                    : reply(403, Json.map("error", "private upstream details")));
    for (int i = 0; i < 2; i++) {
      var failure = assertThrows(ApiException.class, service::groups);
      assertEquals(503, failure.status);
      assertEquals("GRAPH_PERMISSION_DENIED", failure.code);
      assertFalse(failure.getMessage().contains("private"));
    }
    assertEquals(3, requests.size());
  }

  @Test
  void invalidCredentialsDoNotExposeUpstreamSecrets() {
    var service =
        client(
            env(Map.of()),
            request ->
                reply(400, Json.map("error_description", "fixture-secret token private details")));
    var failure = assertThrows(ApiException.class, service::groups);
    assertEquals("GRAPH_AUTHENTICATION_FAILED", failure.code);
    assertFalse(failure.getMessage().contains("fixture-secret"));
  }

  @Test
  void unsafeContinuationAndRepeatedPagesNeverLeakBearerTokens() {
    for (String link :
        List.of(
            "https://attacker.invalid/v1.0/groups",
            "https://graph.microsoft.com/v1.0/users",
            "http://graph.microsoft.com/v1.0/groups",
            "https://graph.microsoft.com@attacker.invalid/v1.0/groups")) {
      requests.clear();
      var service =
          client(
              env(Map.of()),
              request ->
                  request.uri().getPath().endsWith("/token")
                      ? token()
                      : reply(200, Json.map("value", List.of(), "@odata.nextLink", link)));
      assertEquals(
          "GRAPH_RESPONSE_INVALID", assertThrows(ApiException.class, service::groups).code);
      assertEquals(2, requests.size());
    }
    var service =
        client(
            env(Map.of()),
            request ->
                request.uri().getPath().endsWith("/token")
                    ? token()
                    : reply(
                        200,
                        Json.map(
                            "value",
                            List.of(),
                            "@odata.nextLink",
                            "https://graph.microsoft.com/v1.0/groups?$select="
                                + MicrosoftGraphClient.SELECT
                                + "&$top=999")));
    assertEquals("GRAPH_RESULT_LIMIT", assertThrows(ApiException.class, service::groups).code);
  }

  @Test
  void invalidAndOversizedResultsNeverReturnPartialGroups() {
    var limited =
        client(
            env(Map.of("ENTRA_GRAPH_MAX_GROUPS", "1")),
            request ->
                request.uri().getPath().endsWith("/token")
                    ? token()
                    : reply(
                        200,
                        Json.map("value", List.of(group(GROUP1, "Alpha"), group(GROUP2, "Beta")))));
    assertEquals("GRAPH_RESULT_LIMIT", assertThrows(ApiException.class, limited::groups).code);
    var invalid =
        client(
            env(Map.of()),
            request ->
                request.uri().getPath().endsWith("/token")
                    ? token()
                    : reply(200, Json.map("value", List.of(group("bad-id", "Alpha")))));
    assertEquals("GRAPH_RESPONSE_INVALID", assertThrows(ApiException.class, invalid::groups).code);
  }

  @Test
  void throttlingRetriesAreBoundedAndExpiredTokenRefreshesOnce() {
    AtomicInteger pages = new AtomicInteger(), tokens = new AtomicInteger();
    var service =
        client(
            env(Map.of()),
            request -> {
              if (request.uri().getPath().endsWith("/token")) {
                tokens.incrementAndGet();
                return token();
              }
              int n = pages.incrementAndGet();
              if (n == 1) return reply(401, Map.of());
              if (n == 2)
                return new MicrosoftGraphClient.Reply(
                    429, Map.of("Retry-After", List.of("1")), "{}");
              return reply(200, Json.map("value", List.of()));
            });
    assertEquals(0, service.groups().items().size());
    assertEquals(2, tokens.get());
    assertEquals(3, pages.get());
    var throttled =
        client(
            env(Map.of()),
            request ->
                request.uri().getPath().endsWith("/token")
                    ? token()
                    : new MicrosoftGraphClient.Reply(
                        429, Map.of("Retry-After", List.of("30")), "{}"));
    assertEquals("GRAPH_THROTTLED", assertThrows(ApiException.class, throttled::groups).code);
  }

  @Test
  void adminEndpointRejectsNonEntraNonSupervisorAndNonAllowlistedUsers() {
    Env settings = env(Map.of("ENTRA_GRAPH_ADMIN_OIDS", TENANT));
    var service =
        client(
            settings,
            request -> {
              fail("Unauthorized endpoint must not query Graph");
              return token();
            });
    var controller = new GraphDirectoryController(service, settings);
    for (User user :
        List.of(
            new User("keycloak", TENANT, "Fixture", null, List.of("superadmin"), Map.of(), "fixture"),
            new User("entra", TENANT, "Fixture", null, List.of("user"), Map.of(), "fixture"),
            new User("entra", CLIENT, "Fixture", null, List.of("superadmin"), Map.of(), "fixture"))) {
      var request = new MockHttpServletRequest();
      request.setAttribute("user", user);
      assertEquals(403, assertThrows(ApiException.class, () -> controller.groups(request)).status);
    }
    var request = new MockHttpServletRequest();
    request.setAttribute(
        "user", new User("entra", TENANT, "Fixture", null, List.of("superadmin"), Map.of(), "fixture"));
    assertEquals(true, Json.object(controller.status(request)).get("configured"));
    assertTrue(requests.isEmpty());
  }

  @Test
  void realTransportUsesClientCredentialsAndRejectsOversizedBodies() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    List<String> forms = new ArrayList<>();
    server.createContext(
        "/",
        exchange -> {
          byte[] body;
          if (exchange.getRequestURI().getPath().endsWith("/token")) {
            forms.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            body = token().body().getBytes();
          } else body = ("x".repeat(MicrosoftGraphClient.MAX_RESPONSE_BYTES + 1)).getBytes();
          exchange.sendResponseHeaders(200, body.length);
          try {
            exchange.getResponseBody().write(body);
          } catch (java.io.IOException ignored) {
          } finally {
            exchange.close();
          }
        });
    server.start();
    try {
      String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
      var service =
          new MicrosoftGraphClient(
              env(Map.of()),
              MicrosoftGraphClient.realTransport(),
              clock,
              ms -> {},
              URI.create(base + "v1.0/groups"),
              base);
      assertEquals(
          "GRAPH_RESPONSE_INVALID", assertThrows(ApiException.class, service::groups).code);
      assertTrue(forms.getFirst().contains("grant_type=client_credentials"));
      assertTrue(forms.getFirst().contains("scope=https%3A%2F%2Fgraph.microsoft.com%2F.default"));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void secretFileAndCredentialRotationWorkWithoutReturningSecret(@TempDir Path temp)
      throws Exception {
    Path file = temp.resolve("graph.key");
    Files.writeString(file, "fixture-file-secret\n");
    Env settings =
        env(
            Map.of(
                "ENTRA_GRAPH_CLIENT_SECRET",
                "",
                "ENTRA_GRAPH_CLIENT_SECRET_FILE",
                file.toString()));
    var service =
        client(
            settings,
            request ->
                request.uri().getPath().endsWith("/token")
                    ? token()
                    : reply(200, Json.map("value", List.of())));
    service.groups();
    Files.writeString(file, "rotated-fixture-secret\n");
    assertFalse(service.groups().cached());
    assertEquals(4, requests.size());
    assertFalse(Json.encode(service.configuration()).contains("fixture-file-secret"));
  }
}
