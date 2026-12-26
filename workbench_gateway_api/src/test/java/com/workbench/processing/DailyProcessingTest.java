package com.workbench.processing;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.workbench.security.KubernetesWorkloads;
import com.workbench.security.User;
import com.workbench.servicebridge.FeatureHttp;
import com.workbench.servicebridge.ServiceChannel;
import com.workbench.shared.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.*;
import org.springframework.mock.web.MockHttpServletRequest;

class DailyProcessingTest {
  @TempDir Path root;

  @Test
  void explainsHistoricalCodesAndPrefersTheRecordedFailureStage() {
    var historical = RunDiagnostics.explain(List.of("Exit code 1", "42704"));
    assertEquals("42704", historical.getFirst().code());
    assertEquals("", historical.getFirst().stage());
    assertTrue(historical.getFirst().description().contains("required object"));

    var staged = RunDiagnostics.explain(List.of("42704", "Grant reader access failed (42704).", "CDB WITH_EXCEPTIONS"));
    assertEquals(2, staged.size());
    assertEquals("Grant reader access", staged.getFirst().stage());
    assertTrue(staged.getFirst().nextStep().contains("reader roles"));
    assertEquals("WITH_EXCEPTIONS", staged.getLast().code());
  }

  @Test
  void onlyTheMatchingBoundSchedulerCanSubmitToTheService() {
    var workloads = mock(KubernetesWorkloads.class);
    var services = mock(ServiceDailyProcessing.class);
    var controller = new ProcessingScheduleController(environment(Map.of(
        "DAILY_PROCESSING_MODE", "service", "SERVICE_AUTH_MODE", "jwt",
        "DAILY_PROCESSING_SCHEDULER_NAMESPACE", "uat-batch")), workloads, services);
    String subject = "system:serviceaccount:uat-batch:workbench-schedule-gold";
    when(workloads.review("fixture-token")).thenReturn(new KubernetesWorkloads.Identity(subject, "pod-fixture"));
    when(services.scheduled("gold", subject, "gold-fixture-1")).thenReturn("run-fixture");
    var input = Map.<String, Object>of("executionId", "gold-fixture-1");
    assertEquals("run-fixture", controller.schedule("gold", "Bearer fixture-token", input).get("id"));
    assertEquals(403, assertThrows(ApiException.class, () ->
        controller.schedule("cdb", "Bearer fixture-token", input)).status);
    assertEquals(401, assertThrows(ApiException.class, () -> controller.schedule("gold", null, input)).status);
    verify(services).scheduled("gold", subject, "gold-fixture-1");
    verifyNoMoreInteractions(services);
  }

  @Test
  void manualRunsUseTheOwnerServiceWithNoKubernetesConfiguration() throws Exception {
    var received = new AtomicReference<Map<String, Object>>();
    var stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    stub.createContext("/internal/daily-processing", exchange -> {
      try (exchange) {
        var payload = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        received.set(Json.object(Json.decode(payload)));
        byte[] bytes = "{\"id\":\"run-fixture\"}".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
      }
    });
    stub.start();
    try {
      String url = "http://127.0.0.1:" + stub.getAddress().getPort();
      var env = environment(Map.of("DAILY_PROCESSING_MODE", "service", "DAILY_PROCESSING_EKS_ALLOW_RUNS", "true",
          "CLIENT360_SERVICE_URL", url, "INHOUSESYSTEMS_SERVICE_URL", url, "CDB_SERVICE_URL", url));
      var channel = mock(ServiceChannel.class);
      var services = new ServiceDailyProcessing(env, new FeatureHttp(channel));
      var owners = Map.of("gold", "client360", "rws", "inhousesystems", "cdb", "cdb", "pdpa", "inhousesystems");
      for (var job : owners.keySet()) {
        String owner = owners.get(job);
        when(channel.token(owner, "POST", "/internal/daily-processing", null)).thenReturn("fixture");
        assertEquals("run-fixture", services.trigger(job, "verified-actor"));
        assertEquals(Map.of("action", "submit", "job", job, "origin", "Manual", "actor", "verified-actor"), received.get());
        verify(channel, atLeastOnce()).token(owner, "POST", "/internal/daily-processing", null);
      }
    } finally {
      stub.stop(0);
    }
  }

  @Test
  void authorizedLocalTriggerQueuesOneFixedRequestAndReturnsDiagnostics() throws Exception {
    Path status = Files.createDirectory(root.resolve("status")), requests = Files.createDirectory(root.resolve("requests"));
    Files.writeString(status.resolve("snapshot.json"), Json.encode(Json.map("checkedAt", Instant.now(),
        "scheduler", Json.map("enabled", true, "running", false),
        "runs", Json.map("gold", List.of(Json.map("id", "test-run", "status", "failed", "log", List.of("SQLSTATE 42501")))))));
    var controller = new DailyProcessingController(environment(Map.of(
        "DAILY_PROCESSING_MODE", "local", "DAILY_PROCESSING_STATUS_ROOT", status.toString(),
        "DAILY_PROCESSING_REQUEST_ROOT", requests.toString())), null, null);
    var admin = request("entra", "admin");
    var rootUser = request("entra", "superadmin");
    assertEquals(4, Json.array(controller.dashboard(admin).get("jobs")).size());
    assertEquals(List.of("SQLSTATE 42501"), controller.log("gold", "test-run", admin).get("lines"));
    assertEquals(403, assertThrows(ApiException.class, () -> controller.trigger("gold", admin)).status);
    assertEquals(403, assertThrows(ApiException.class, () -> controller.dashboard(request("bypass", "superadmin"))).status);
    assertEquals(404, assertThrows(ApiException.class, () -> controller.trigger("unknown", rootUser)).status);
    String id = Json.text(controller.trigger("pdpa", rootUser).get("id"));
    var queued = Json.object(Json.decode(Files.readString(requests.resolve(id + ".json"))));
    assertEquals("pdpa", queued.get("job"));
    assertEquals("verified-actor", queued.get("actor"));
    assertEquals(409, assertThrows(ApiException.class, () -> controller.trigger("gold", rootUser)).status);
  }

  @Test
  void freshnessDistinguishesWeekendGoldAndAnOlderDependentPublication() {
    Instant mondayBeforeRun = Instant.parse("2026-12-07T01:59:00Z");
    assertEquals(Instant.parse("2026-12-04T02:00:00Z"), DailyProcessingController.expectedRefresh(mondayBeforeRun));
    Instant publication = Instant.parse("2026-12-04T02:05:00Z");
    var report = DailyProcessingController.freshness(Json.map("available", true, "metadata", List.of(
        Json.map("id", "gold", "available", true, "completedAt", publication, "publication", publication),
        Json.map("id", "pdpa", "available", true, "completedAt", publication, "publication", publication.minusSeconds(86400)))),
        mondayBeforeRun);
    assertEquals("current", Json.object(report.getFirst()).get("status"));
    assertEquals("behind", report.stream().map(Json::object).filter(row -> "pdpa".equals(row.get("id")))
        .findFirst().orElseThrow().get("status"));
  }

  @Test
  void localRecoveryUsesPreviewedPublicationAndQueuesNothingForCoveredGold() throws Exception {
    Path status = Files.createDirectory(root.resolve("status")), requests = Files.createDirectory(root.resolve("requests"));
    String monday = "2026-12-07T02:15:00Z", tuesday = "2026-12-08T02:10:00Z";
    var failed = Json.map("id", "monday", "startedAt", monday, "status", "failed");
    var newer = Json.map("id", "tuesday", "finishedAt", tuesday, "status", "succeeded");
    var gold = Json.map("id", "gold", "verifiedPublication", "2026-12-09T02:03:00.123456Z");
    var snapshot = Json.map("checkedAt", Instant.now(), "scheduler", Json.map("enabled", true),
        "runs", Json.map("gold", List.of(failed), "cdb", List.of(newer, failed)), "metadata", List.of(gold));
    Files.writeString(status.resolve("snapshot.json"), Json.encode(snapshot));
    var controller = new DailyProcessingController(environment(Map.of(
        "DAILY_PROCESSING_MODE", "local", "DAILY_PROCESSING_STATUS_ROOT", status.toString(),
        "DAILY_PROCESSING_REQUEST_ROOT", requests.toString())), null, null);
    var operator = request("entra", "superadmin");
    assertEquals("covered", controller.previewRecovery("gold", "monday", operator).get("state"));
    var preview = controller.previewRecovery("cdb", "monday", operator);
    assertEquals("ready", preview.get("state"));
    assertEquals(Instant.parse(tuesday), preview.get("laterSuccess"));
    gold.put("verifiedPublication", "2026-12-09T02:16:00.654321Z");
    Files.writeString(status.resolve("snapshot.json"), Json.encode(snapshot));
    assertEquals(409, assertThrows(ApiException.class, () -> controller.recover("cdb", "monday", preview, operator)).status);
    try (var files = Files.list(requests)) { assertEquals(0, files.count()); }
    var approved = controller.previewRecovery("cdb", "monday", operator);
    String id = Json.text(controller.recover("cdb", "monday", approved, operator).get("id"));
    var payload = Json.object(Json.decode(Files.readString(requests.resolve(id + ".json"))));
    var recovery = Json.object(payload.get("recovery"));
    assertEquals(monday, recovery.get("missedAt"));
    assertEquals("2026-12-09T02:16:00.654321Z", recovery.get("publication"));
  }

  @Test
  void eksRetryUsesTheCronSpecAndExactPublicationWithCdbPrerequisite() {
    String namespace = "batch", gold = "gold-daily-refresh", cdb = "cdb-daily-processing", pdpa = "pdpa-daily-processing";
    var checkpoint = List.of(
        variable("EXPECTED_GOLD_JOB_NAMESPACE", namespace), variable("EXPECTED_GOLD_JOB_NAME", "gold-run-1"),
        variable("EXPECTED_GOLD_SOURCE_COMPLETED_AT", "2026-12-08 02:05:00.510+00"),
        variable("EXPECTED_GOLD_PUBLICATION_DATE", "2026-12-08"));
    var configured = environment(Map.of("DAILY_PROCESSING_EKS_NAMESPACE", namespace, "DAILY_PROCESSING_EKS_ALLOW_RUNS", "true"));
    var posted = new ArrayList<Map<String, Object>>();
    var jobs = new ArrayList<>(List.of(completed(gold, "gold-run-1", "gold", List.of()),
        completed(cdb, "cdb-run-1", "cdb", checkpoint)));
    var adapter = new KubernetesDailyProcessing(configured, (method, resource, data, allowMissing) -> {
      if (method.equals("POST")) {
        posted.add(Json.object(data));
        return "{}";
      }
      if (resource.contains("/jobs?")) return Json.encode(Json.map("items", jobs));
      if (resource.endsWith("/cronjobs/" + gold)) return Json.encode(cron(gold, "gold"));
      if (resource.endsWith("/cronjobs/" + cdb)) return Json.encode(cron(cdb, "cdb"));
      if (resource.endsWith("/cronjobs/" + pdpa)) return Json.encode(cron(pdpa, "pdpa"));
      return "";
    });
    String name = adapter.trigger("pdpa", "operator");
    assertTrue(name.startsWith("pdpa-manual-"));
    var manifest = posted.getFirst();
    var template = Json.object(Json.object(manifest.get("spec")).get("template"));
    var pod = Json.object(template.get("spec"));
    var variables = Json.objects(Json.objects(pod.get("containers")).getFirst().get("env"));
    assertEquals(new HashSet<>(checkpoint), new HashSet<>(variables));
    assertEquals("fixture-batch-sa", pod.get("serviceAccountName"));
    jobs.removeLast();
    assertEquals(409, assertThrows(ApiException.class, () -> adapter.trigger("pdpa", "operator")).status);
    assertEquals(1, posted.size());
  }

  @Test
  void eksRecoveryClonesTheCurrentCronWithARunSpecificEntrypoint() {
    String gold = "gold-daily-refresh", cdb = "cdb-daily-processing";
    var checkpoint = List.of(variable("EXPECTED_GOLD_JOB_NAMESPACE", "batch"),
        variable("EXPECTED_GOLD_JOB_NAME", "gold-wednesday"),
        variable("EXPECTED_GOLD_SOURCE_COMPLETED_AT", "2026-12-09 02:05:00.510+00"),
        variable("EXPECTED_GOLD_PUBLICATION_DATE", "2026-12-09"));
    var failed = completed(cdb, "monday-job", "cdb", List.of());
    Json.object(failed.get("metadata")).put("creationTimestamp", "2026-12-07T02:10:00Z");
    failed.put("status", Json.map("conditions", List.of(Json.map("type", "Failed", "status", "True"))));
    var jobs = List.of(completed(gold, "gold-wednesday", "gold", List.of()),
        completed(cdb, "later-cdb", "cdb", checkpoint), failed);
    var sent = new ArrayList<Map<String, Object>>();
    var adapter = new KubernetesDailyProcessing(environment(Map.of("DAILY_PROCESSING_EKS_NAMESPACE", "batch",
        "DAILY_PROCESSING_EKS_ALLOW_RUNS", "true")), (method, resource, data, allowMissing) -> {
      if (method.equals("POST")) { sent.add(Json.object(data)); return "{}"; }
      if (resource.contains("/jobs?")) return Json.encode(Json.map("items", jobs));
      if (resource.endsWith("/cronjobs/" + gold)) return Json.encode(cron(gold, "gold"));
      if (resource.endsWith("/cronjobs/" + cdb)) return Json.encode(cron(cdb, "cdb"));
      return "";
    });
    var preview = adapter.recovery("cdb", "monday-job");
    assertEquals("ready", preview.state());
    assertEquals(Instant.parse("2026-12-09T02:05:00.510Z"), preview.publishedAt());
    assertThrows(ApiException.class, () -> adapter.recover("cdb", "monday-job", "stale", "operator"));
    assertTrue(sent.isEmpty());
    adapter.recover("cdb", "monday-job", preview.version(), "operator");
    var annotations = Json.object(Json.object(sent.getFirst().get("metadata")).get("annotations"));
    assertEquals("monday-job", annotations.get("workbench.io/recovery-of"));
    var template = Json.object(Json.object(sent.getFirst().get("spec")).get("template"));
    var pod = Json.object(template.get("spec"));
    var container = Json.objects(pod.get("containers")).getFirst();
    assertEquals(List.of("/opt/workbench/deployment/gold-refresh/recover.cjs", "cdb"), container.get("args"));
    assertTrue(Json.objects(container.get("env")).contains(variable("RECOVERY_MISSED_AT", "2026-12-07T02:10:00Z")));
  }

  private static Map<String, Object> cron(String name, String mode) {
    return Json.map("metadata", Json.map("uid", name, "name", name), "spec", Json.map("jobTemplate", Json.map("spec", spec(mode, List.of()))));
  }

  private static Map<String, Object> completed(String cron, String name, String mode, List<Map<String, Object>> env) {
    return Json.map("metadata", Json.map("name", name, "ownerReferences",
        List.of(Json.map("kind", "CronJob", "name", cron, "uid", cron))),
        "spec", spec(mode, env), "status", Json.map("completionTime", "2026-12-08T02:07:00Z",
            "conditions", List.of(Json.map("type", "Complete", "status", "True"))));
  }

  private static Map<String, Object> spec(String mode, List<Map<String, Object>> env) {
    return Json.map("template", Json.map("spec", Json.map("serviceAccountName", "fixture-batch-sa",
        "containers", List.of(Json.map("command", List.of("node"),
            "args", List.of("/opt/workbench/deployment/gold-refresh/run.cjs", mode), "env", env)))));
  }

  private static Map<String, Object> variable(String name, String value) {
    return Json.map("name", name, "value", value);
  }

  private static MockHttpServletRequest request(String provider, String role) {
    var request = new MockHttpServletRequest();
    request.setAttribute("user", new User(provider, "verified-actor", "Operator", null, List.of(role), Map.of(), "session"));
    return request;
  }

  private static Env environment(Map<String, Object> properties) {
    var env = new StandardEnvironment();
    env.getPropertySources().addFirst(new MapPropertySource("fixture", properties));
    return new Env(env);
  }
}
