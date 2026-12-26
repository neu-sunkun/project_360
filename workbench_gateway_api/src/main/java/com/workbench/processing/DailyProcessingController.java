package com.workbench.processing;

import com.workbench.security.User;
import com.workbench.rbac.RbacService;
import com.workbench.servicebridge.FeatureHttp;
import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import com.workbench.shared.Json;
import jakarta.servlet.http.HttpServletRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/daily-processing")
public class DailyProcessingController {
  static final List<String> JOBS = List.of("gold", "rws", "cdb", "pdpa");
  static final Map<String, String> LABELS =
      Map.of("gold", "Gold refresh", "rws", "RWS processing", "cdb", "CDB processing", "pdpa", "PDPA processing");
  static final Map<String, String> DEPENDENCIES =
      Map.of("gold", "Scheduled refresh", "rws", "After Gold", "cdb", "After Gold", "pdpa", "After CDB");
  static final ZoneId SINGAPORE = ZoneId.of("Asia/Singapore");
  private static final int HISTORY_SIZE = 8;
  private final Env env;
  private final LocalDailyProcessing local;
  private final KubernetesDailyProcessing kubernetes;
  private final ServiceDailyProcessing service;
  private final RbacService rbac;
  private final FeatureHttp features;

  public DailyProcessingController(Env env, RbacService rbac, FeatureHttp features) {
    this.env = env;
    local = new LocalDailyProcessing(env);
    kubernetes = new KubernetesDailyProcessing(env);
    service = new ServiceDailyProcessing(env, features);
    this.rbac = rbac;
    this.features = features;
  }

  @GetMapping
  public Map<String, Object> dashboard(HttpServletRequest request) {
    User user = admin(request);
    String mode = env.get("DAILY_PROCESSING_MODE");
    var snapshot = snapshot(mode);
    boolean available = Boolean.TRUE.equals(snapshot.get("available"));
    var runsByJob = Json.object(snapshot.get("runs"));
    var pending = Json.object(snapshot.get("pending"));
    var schedules = Json.object(snapshot.get("schedules"));
    var runnable = Json.object(snapshot.get("runnable"));
    var jobs = new ArrayList<>();
    for (String id : JOBS) {
      var recent = Json.objects(runsByJob.get(id)).stream().limit(HISTORY_SIZE)
          .map(run -> Json.map("id", run.get("id"), "startedAt", run.get("startedAt"),
              "finishedAt", run.get("finishedAt"), "status", run.get("status"), "origin", run.get("origin")))
          .toList();
      boolean queued = id.equals(pending.get("job"));
      jobs.add(Json.map("id", id, "label", LABELS.get(id), "schedule", schedules.getOrDefault(id, DEPENDENCIES.get(id)),
          "nextRun", id.equals("gold") ? snapshot.get("nextRun") : null,
          "status", queued ? pending.get("status") : recent.isEmpty() ? "unknown" : recent.getFirst().get("status"),
          "canRun", user.has("superadmin") && available && Boolean.TRUE.equals(runnable.get(id)),
          "runs", recent));
    }
    return Json.map("environment", switch (mode) { case "local" -> "Local"; case "eks", "service" -> "EKS"; default -> "Unconfigured"; },
        "checkedAt", snapshot.get("checkedAt"), "available", available, "jobs", jobs,
        "canTrigger", user.has("superadmin"), "freshness", freshness(
            Set.of("eks", "service").contains(mode) ? withServiceFreshness(snapshot, user) : snapshot, Instant.now()));
  }

  @PostMapping("/jobs/{job}/runs")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Object> trigger(@PathVariable String job, HttpServletRequest request) {
    User actor = admin(request);
    if (!actor.has("superadmin")) throw new ApiException(403, "Only superadmins can run jobs");
    job(job);
    String id = switch (env.get("DAILY_PROCESSING_MODE")) {
      case "local" -> local.trigger(job, actor.oid());
      case "eks" -> kubernetes.trigger(job, actor.oid());
      case "service" -> service.trigger(job, actor.oid());
      default -> throw unavailable();
    };
    LoggerFactory.getLogger(getClass()).info("Daily Processing accepted job={} run={} actor={}", job, id, actor.oid());
    return Json.map("id", id, "job", job, "status", "queued");
  }

  @GetMapping("/jobs/{job}/runs/{run}/log")
  public Map<String, Object> log(@PathVariable String job, @PathVariable String run, HttpServletRequest request) {
    admin(request);
    job(job);
    if (!run.matches("[a-zA-Z0-9][a-zA-Z0-9.-]{0,100}")) throw ApiException.bad("Invalid run identifier");
    List<?> lines = switch (env.get("DAILY_PROCESSING_MODE")) {
      case "local" -> local.log(job, run);
      case "eks" -> kubernetes.log(job, run);
      case "service" -> service.log(job, run);
      default -> throw unavailable();
    };
    return Json.map("lines", lines, "entries", RunDiagnostics.explain(lines));
  }

  @GetMapping("/jobs/{job}/runs/{run}/recovery")
  public Map<String, Object> previewRecovery(@PathVariable String job, @PathVariable String run, HttpServletRequest request) {
    recoveryActor(job, run, request);
    return switch (env.get("DAILY_PROCESSING_MODE")) {
      case "local" -> local.recovery(job, run).view();
      case "eks" -> kubernetes.recovery(job, run).view();
      case "service" -> service.recovery(job, run).view();
      default -> throw unavailable();
    };
  }

  @PostMapping("/jobs/{job}/runs/{run}/recovery")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Object> recover(@PathVariable String job, @PathVariable String run,
                                     @RequestBody Map<String, Object> approval, HttpServletRequest request) {
    User actor = recoveryActor(job, run, request);
    String version = Json.text(approval.get("version"));
    if (!version.matches("[a-f0-9]{64}")) throw ApiException.bad("An approved recovery preview is required");
    String id = switch (env.get("DAILY_PROCESSING_MODE")) {
      case "local" -> local.recover(job, run, version, actor.oid());
      case "eks" -> kubernetes.recover(job, run, version, actor.oid());
      case "service" -> service.recover(job, run, actor.oid(), version);
      default -> throw unavailable();
    };
    LoggerFactory.getLogger(getClass()).info("Daily Processing recovery accepted job={} missedRun={} run={} actor={}",
        job, run, id, actor.oid());
    return Json.map("id", id, "job", job, "status", "queued");
  }

  private User recoveryActor(String id, String run, HttpServletRequest request) {
    User actor = admin(request);
    if (!actor.has("superadmin")) throw new ApiException(403, "Only superadmins can recover jobs");
    job(id);
    if (!run.matches("[a-zA-Z0-9][a-zA-Z0-9.-]{0,100}")) throw ApiException.bad("Invalid run identifier");
    return actor;
  }

  private Map<String, Object> snapshot(String mode) {
    return switch (mode) {
      case "local" -> local.snapshot();
      case "eks" -> kubernetes.snapshot();
      case "service" -> service.snapshot();
      default -> Map.of();
    };
  }

  private Map<String, Object> withServiceFreshness(Map<String, Object> snapshot, User user) {
    var metadata = new ArrayList<>(Json.objects(snapshot.get("metadata")));
    var gold = metadata.stream().filter(row -> "gold".equals(row.get("id"))).findFirst().orElse(Map.of());
    try {
      var directory = new LinkedHashMap<>(rbac.directoryFreshness(user));
      directory.put("id", "directory");
      directory.put("available", true);
      metadata.add(directory);
    } catch (ApiException unavailable) { /* The directory cell shows unavailable. */ }
    String url = env.get("MASTERSEARCH_SERVICE_URL");
    if (!url.isBlank()) {
      try {
        var query = features.request(url.replaceAll("/+$", "") + "/api/master-search/source-status", "GET", user)
            .timeout(Duration.ofSeconds(4)).GET().build();
        var response = features.client.send(query, HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
          byte[] bytes = body.readNBytes(32769);
          if (response.statusCode() == 200 && bytes.length <= 32768) {
            var data = Json.object(Json.decode(new String(bytes, StandardCharsets.UTF_8)));
            metadata.add(Json.map("id", "mastersearch", "available", Boolean.TRUE.equals(data.get("connected")),
                "completedAt", data.get("lastSyncedAt"),
                "publication", Boolean.TRUE.equals(gold.get("exactPublication")) ? data.get("lastSyncedAt") : null,
                "evidence", "Master Search Gold view"));
          }
        }
      } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
      catch (Exception unavailable) { /* The Master Search cell shows unavailable. */ }
    }
    var result = new LinkedHashMap<>(snapshot);
    result.put("metadata", metadata);
    return result;
  }

  static User admin(HttpServletRequest request) {
    User actor = User.from(request);
    if (!"entra".equals(actor.provider()) || !actor.has("admin", "superadmin")) {
      throw new ApiException(403, "An Entra administrator is required for Daily Processing");
    }
    return actor;
  }

  private static void job(String job) {
    if (!JOBS.contains(job)) throw new ApiException(404, "Unknown processing job");
  }

  static ApiException unavailable() { return new ApiException(503, "Daily Processing is unavailable"); }

  static Instant time(Object value) {
    try { return Instant.parse(Json.text(value)); }
    catch (DateTimeException invalid) { return null; }
  }

  static Instant expectedRefresh(Instant now) {
    ZonedDateTime singapore = now.atZone(SINGAPORE);
    LocalDate due = singapore.toLocalDate();
    if (singapore.toLocalTime().isBefore(LocalTime.of(10, 0))) due = due.minusDays(1);
    while (due.getDayOfWeek().getValue() > 5) due = due.minusDays(1);
    return due.atTime(10, 0).atZone(SINGAPORE).toInstant();
  }

  static List<Object> freshness(Map<String, Object> snapshot, Instant now) {
    var readings = new HashMap<String, Map<String, Object>>();
    for (var row : Json.objects(snapshot.get("metadata"))) readings.put(Json.text(row.get("id")), row);
    var gold = readings.getOrDefault("gold", Map.of());
    Instant current = time(gold.get("publication"));
    Instant due = expectedRefresh(now);
    List<Object> result = new ArrayList<>();
    var sources = new LinkedHashMap<String, String>();
    sources.put("gold", "Gold · Client 360 and shared client data");
    sources.put("mastersearch", "Master Search");
    sources.put("rws", "Regulatory Services · RWS");
    sources.put("cdb", "Regulatory Services · CDB");
    sources.put("pdpa", "Regulatory Services · PDPA");
    sources.put("directory", "Microsoft Entra · Access Rights");
    for (var source : sources.entrySet()) {
      String key = source.getKey();
      var reading = readings.getOrDefault(key, Map.of());
      Instant completed = time(reading.get("completedAt"));
      Instant publication = time(reading.get("publication"));
      String evidence = Json.text(reading.getOrDefault("evidence",
          key.equals("directory") ? "Directory sync" : key.equals("gold") || key.equals("mastersearch")
              ? "Gold publication" : "Committed processing batch"));
      String status;
      if (!Boolean.TRUE.equals(reading.get("available"))
          || (!key.equals("directory") && !Boolean.TRUE.equals(snapshot.get("available")))) status = "unavailable";
      else if (completed == null || completed.isAfter(now)) status = "unknown";
      else if (key.equals("directory")) status = Boolean.TRUE.equals(reading.get("fresh")) ? "current" : "behind";
      else if (current == null || publication == null) status = "unknown";
      else if (current.isBefore(due)) status = now.isBefore(due.plus(Duration.ofHours(2))) ? "pending" : "behind";
      else status = publication.equals(current) ? "current" : "behind";
      result.add(Json.map("id", key, "name", source.getValue(), "lastUpdated", completed, "status", status, "evidence", evidence));
    }
    for (var entry : List.of(
        "Workflow, Cases and Delegation", "PIF", "Notifications and Exports", "Master Maintenance and account segregation",
        "Other Workbench screens and integrations")) {
      result.add(Json.map("name", entry, "status", "untracked", "evidence", "No daily freshness marker"));
    }
    return result;
  }
}
