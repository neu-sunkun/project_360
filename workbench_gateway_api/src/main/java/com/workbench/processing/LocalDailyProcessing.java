package com.workbench.processing;

import com.workbench.shared.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

final class LocalDailyProcessing {
  private static final Duration MAX_AGE = Duration.ofSeconds(100);
  private final Env env;

  LocalDailyProcessing(Env env) { this.env = env; }

  Map<String, Object> snapshot() {
    var data = read(root("STATUS").resolve("snapshot.json"));
    Instant checked = DailyProcessingController.time(data.get("checkedAt"));
    boolean available = checked != null && Duration.between(checked, Instant.now()).abs().compareTo(MAX_AGE) < 0;
    var scheduler = Json.object(data.get("scheduler"));
    var pending = pending();
    String active = Json.text(data.get("activeJob"));
    boolean busy = !pending.isEmpty() || !active.isBlank() || Boolean.TRUE.equals(scheduler.get("running"));
    var runnable = new LinkedHashMap<String, Object>();
    boolean enabled = available && Boolean.TRUE.equals(scheduler.get("enabled"));
    for (String job : DailyProcessingController.JOBS) runnable.put(job, enabled && !busy);
    if (pending.isEmpty() && !active.isBlank()) pending = Json.map("job", active, "status", "running");
    return Json.map("available", available, "checkedAt", checked, "runs", data.get("runs"),
        "metadata", data.get("metadata"), "pending", pending, "runnable", runnable, "nextRun", scheduler.get("nextRun"),
        "busy", busy,
        "schedules", Map.of("gold", enabled ? "Windows weekdays, 10:00 SGT" : "Windows schedule unavailable"));
  }

  synchronized String trigger(String job, String actor) {
    var data = snapshot();
    if (!Boolean.TRUE.equals(data.get("available"))) throw DailyProcessingController.unavailable();
    if (!Boolean.TRUE.equals(Json.object(data.get("runnable")).get(job))) {
      throw new ApiException(409, "A daily processing job is active or the Windows schedule is disabled");
    }
    return enqueue(job, actor, null);
  }

  RecoveryPlan recovery(String job, String id) {
    var data = snapshot();
    if (!Boolean.TRUE.equals(data.get("available"))) throw DailyProcessingController.unavailable();
    var runs = Json.objects(Json.object(data.get("runs")).get(job));
    var missed = runs.stream().filter(run -> id.equals(run.get("id"))).findFirst().orElse(Map.of());
    var metadata = new HashMap<String, Map<String, Object>>();
    for (var entry : Json.objects(data.get("metadata"))) metadata.put(Json.text(entry.get("id")), entry);
    String publication = Json.text(metadata.getOrDefault("gold", Map.of()).get("verifiedPublication"));
    Instant current = DailyProcessingController.time(publication);
    Instant started = DailyProcessingController.time(missed.get("startedAt"));
    Instant later = runs.stream().filter(run -> Set.of("succeeded", "warning").contains(run.get("status")))
        .map(run -> DailyProcessingController.time(run.get("finishedAt")))
        .filter(time -> time != null && started != null && time.isAfter(started)).max(Comparator.naturalOrder()).orElse(null);
    return RecoveryPlan.plan(job, id, missed, later, publication, current, Boolean.TRUE.equals(data.get("busy")),
        Boolean.TRUE.equals(Json.object(data.get("runnable")).get(job)),
        current != null && current.equals(committed(metadata, "cdb")),
        current != null && current.equals(committed(metadata, "pdpa")));
  }

  private static Instant committed(Map<String, Map<String, Object>> metadata, String job) {
    return DailyProcessingController.time(metadata.getOrDefault(job, Map.of()).get("verifiedPublication"));
  }

  synchronized String recover(String job, String run, String version, String actor) {
    var plan = recovery(job, run);
    plan.requireCurrent(version);
    return enqueue(job, actor, plan);
  }

  private String enqueue(String job, String actor, RecoveryPlan plan) {
    String id = UUID.randomUUID().toString();
    Path directory = root("REQUEST");
    Path temporary = directory.resolve(id + ".tmp");
    try {
      var request = Json.map("id", id, "job", job, "actor", actor, "requestedAt", Instant.now());
      if (plan != null) request.put("recovery", Json.map("run", plan.run(),
          "missedAt", plan.missedAt(), "publication", plan.publication()));
      Files.writeString(temporary, Json.encode(request), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
      Files.move(temporary, directory.resolve(id + ".json"), StandardCopyOption.ATOMIC_MOVE);
      return id;
    } catch (IOException error) {
      try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
      throw DailyProcessingController.unavailable();
    }
  }

  List<String> log(String job, String id) {
    return Json.objects(Json.object(snapshot().get("runs")).get(job)).stream()
        .filter(run -> id.equals(run.get("id"))).findFirst()
        .map(run -> Json.array(run.get("log")).stream().map(Json::text).limit(25).toList())
        .orElseThrow(() -> new ApiException(404, "Run diagnostics are unavailable"));
  }

  private Map<String, Object> pending() {
    try (var files = Files.newDirectoryStream(root("REQUEST"), "*.{json,running}")) {
      for (Path file : files) {
        String name = file.getFileName().toString();
        if (!name.matches("[a-f0-9-]{36}\\.(json|running)")) continue;
        var request = read(file);
        Instant time = DailyProcessingController.time(request.get("requestedAt"));
        if (time != null && Instant.now().isBefore(time.plusSeconds(90))) {
          return Json.map("job", request.get("job"), "status", name.endsWith(".running") ? "running" : "queued");
        }
      }
    } catch (IOException ignored) { }
    return Map.of();
  }

  private Path root(String kind) {
    return Path.of(env.get("DAILY_PROCESSING_" + kind + "_ROOT", "/run/workbench-daily/unavailable"));
  }

  private static Map<String, Object> read(Path file) {
    try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
      byte[] bytes = input.readNBytes(524289);
      return bytes.length <= 524288 ? Json.object(Json.decode(new String(bytes, StandardCharsets.UTF_8))) : Map.of();
    } catch (Exception ignored) { return Map.of(); }
  }
}
