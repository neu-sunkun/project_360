package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.rbac.RbacService;
import com.workbench.security.User;
import com.workbench.shared.*;
import com.sun.net.httpserver.HttpServer;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class WorkflowSubmissionsTest {
  static final String PATH = "/api/notifications/internal/workflow-submissions";
  static final String TENANT = "10000000-0000-0000-0000-000000000001";

  static Map<String, Object> event(String kind) {
    return Json.map("eventId", UUID.randomUUID().toString(), "kind", kind,
        "definitionId", UUID.randomUUID().toString(), "definitionName", "Synthetic definition",
        "draftId", UUID.randomUUID().toString(), "revision", 2L,
        "excludedActors", List.of(), "createdAt", Instant.now().minusSeconds(1).toString());
  }

  @Test void privateRouteRejectsMissingOrWrongKeyBeforeAccessingStores(@TempDir Path temp) throws Exception {
    var key = temp.resolve("publisher.key");
    Files.writeString(key, "fixture_".repeat(6));
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture",
        Json.map("CASE_NOTIFICATIONS_KEY_FILE", key.toString())));
    var notifications = mock(Notifications.class);
    var watches = mock(WorkflowWatches.class);
    var security = new NotificationController(notifications, new Env(environment), null, null);
    try {
      var controller = new WorkflowWatchController(watches, security);
      var mvc = MockMvcBuilders.standaloneSetup(controller)
          .setControllerAdvice(new ApiErrors()).build();
      String body = Json.encode(event("WORKFLOW"));
      String credential = Files.readString(key);
      mvc.perform(post(PATH).contentType("application/json").content("{"))
          .andExpect(status().isUnauthorized());
      mvc.perform(post(PATH).contentType("application/json").content(body)
          .header("X-Case-Notification-Key", "wrong_".repeat(6)))
          .andExpect(status().isUnauthorized());
      mvc.perform(post(PATH).contentType("application/json").content("{")
          .header("X-Case-Notification-Key", credential))
          .andExpect(status().isBadRequest());
      String oversized = " ".repeat(64 * 1024 + 1);
      mvc.perform(post(PATH).contentType("application/json").content(oversized)
          .header("X-Case-Notification-Key", credential))
          .andExpect(status().isPayloadTooLarge());
      var unknownLength = new MockHttpServletRequest() {
        @Override public long getContentLengthLong() { return -1; }
      };
      unknownLength.addHeader("X-Case-Notification-Key", credential);
      unknownLength.setContent(oversized.getBytes(StandardCharsets.UTF_8));
      assertEquals(413, assertThrows(ApiException.class, () -> controller.receiveSubmission(unknownLength)).status);
      verifyNoInteractions(watches, notifications);
      when(watches.receiveSubmission(anyMap())).thenReturn(2);
      mvc.perform(post(PATH).contentType("application/json").content(body)
          .header("X-Case-Notification-Key", credential))
          .andExpect(status().isOk()).andExpect(content().json("{\"createdCount\":2}"));
    } finally {
      security.stop();
    }
  }

  @Test void invalidFieldsAreRejectedBeforeRbacOrPersistence() {
    var rbac = mock(RbacService.class);
    var inbox = mock(Notifications.class);
    var db = mock(Database.class);
    var watches = new WorkflowWatches(db, inbox, rbac);
    Map<String, List<?>> invalidValues = Map.of(
        "eventId", List.of(1, "1-1-1-1-1"),
        "definitionId", List.of("bad id"),
        "draftId", List.of(Map.of("value", UUID.randomUUID().toString())),
        "kind", List.of("workflow", "CASE"),
        "definitionName", List.of(" ", "x".repeat(201), 4, "illegal\0name", "new\nline", "bidi\u202eoverride"),
        "revision", List.of(0, -2, 1.5, "1", BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE)),
        "createdAt", List.of("tomorrow", 1, Instant.now().plusSeconds(120).toString()),
        "excludedActors", List.of("someone", List.of(9), List.of(" "), List.of("x".repeat(121)),
            Collections.nCopies(101, "actor")));
    invalidValues.forEach((field, values) -> {
      var body = event("WORKFLOW");
      body.remove(field);
      assertEquals(400, assertThrows(ApiException.class, () -> watches.receiveSubmission(body), field).status);
      for (Object value : values) {
        body.put(field, value);
        assertEquals(400, assertThrows(ApiException.class, () -> watches.receiveSubmission(body), field).status);
      }
    });
    verifyNoInteractions(db, inbox, rbac);
  }

  @Test void sharedInboxReceivesOnlyC3FieldsAndCurrentPublisherFlags() {
    var remote = mock(InboxServiceClient.class);
    var db = mock(Database.class);
    var inbox = spy(new Notifications(db, mock(ModuleRegistry.class)));
    doReturn(remote).when(inbox).sharedInbox();
    var rbac = mock(RbacService.class);
    var body = event("DECISION");
    body.put("definitionName", "x".repeat(200));
    body.put("revision", Long.MAX_VALUE);
    var excluded = Collections.nCopies(100, "entra-" + TENANT + "-" + UUID.randomUUID());
    body.put("excludedActors", excluded);
    body.put("recipients", List.of("unverified"));
    var recipients = List.of("entra:" + UUID.randomUUID());
    when(rbac.publisherRecipients("decision-publisher", excluded)).thenReturn(recipients);
    var forwarded = Json.map("eventId", body.get("eventId"), "kind", "DECISION",
        "definitionId", body.get("definitionId"), "definitionName", body.get("definitionName"),
        "revision", Long.MAX_VALUE, "createdAt", body.get("createdAt"), "recipients", recipients);
    when(remote.call("workflow-submission", forwarded)).thenReturn(1);
    var watches = new WorkflowWatches(db, inbox, rbac);
    assertEquals(1, watches.receiveSubmission(body));
    verify(remote).call("workflow-submission", forwarded);
    verifyNoInteractions(db);

    String oid = UUID.randomUUID().toString();
    for (var roles : List.of(List.of("workflow-publisher"), List.of("decision-publisher"),
        List.of("workflow-editor", "superadmin"))) {
      var user = new User("entra", oid, "Fixture", null, roles, Map.of(), "fixture");
      var scope = Json.map("owner", user.ownerKey(), "review", false,
          "publishWorkflows", roles.contains("workflow-publisher"),
          "publishDecisions", roles.contains("decision-publisher"));
      inbox.summary(user);
      verify(remote).call("summary", scope);
    }
  }

  @Test void sharedInboxSubmissionOnlyRemapsMissingOperationAndUnavailableService(@TempDir Path temp) throws Exception {
    var status = new AtomicInteger();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/api/v1/inbox/workflow-submission", exchange -> {
      try (exchange) { exchange.sendResponseHeaders(status.get(), -1); }
    });
    server.start();
    var body = event("WORKFLOW");
    var db = mock(Database.class);
    var inbox = mock(Notifications.class);
    var rbac = mock(RbacService.class);
    var watches = new WorkflowWatches(db, inbox, rbac);
    when(rbac.publisherRecipients("workflow-publisher", List.of())).thenReturn(List.of("entra:" + UUID.randomUUID()));
    try {
      var key = temp.resolve("inbox.key");
      Files.writeString(key, "fixture_".repeat(6));
      var environment = new StandardEnvironment();
      environment.getPropertySources().addFirst(new MapPropertySource("fixture", Json.map(
          "INBOX_SERVICE_URL", "http://127.0.0.1:" + server.getAddress().getPort(),
          "INBOX_SERVICE_KEY_FILE", key.toString())));
      when(inbox.sharedInbox()).thenReturn(new InboxServiceClient(new Env(environment)));
      for (int response : List.of(400, 403, 404, 408, 409, 413, 429, 500, 504)) {
        status.set(response);
        int expected = response == 404 || response >= 500 ? 503 : response;
        assertEquals(expected, assertThrows(ApiException.class, () -> watches.receiveSubmission(body)).status,
            "Upstream status " + response);
      }
    } finally {
      server.stop(0);
    }
    assertEquals(503, assertThrows(ApiException.class, () -> watches.receiveSubmission(body)).status);
    verifyNoInteractions(db);
  }
}
