package com.workbench.processing;

import com.workbench.servicebridge.FeatureHttp;
import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import com.workbench.shared.Json;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
final class ServiceDailyProcessing {
  private final Env env;
  private final FeatureHttp features;

  ServiceDailyProcessing(Env env, FeatureHttp features) {
    this.env = env;
    this.features = features;
  }

  private Map<String, Object> call(String job, Map<String, Object> input) {
    String audience = switch (job) {
      case "gold" -> "client360";
      case "cdb" -> "cdb";
      case "rws", "pdpa" -> "inhousesystems";
      default -> throw new ApiException(404, "Unknown processing job");
    };
    String url = env.get(switch (audience) {
      case "client360" -> "CLIENT360_SERVICE_URL";
      case "cdb" -> "CDB_SERVICE_URL";
      default -> "INHOUSESYSTEMS_SERVICE_URL";
    });
    if (url.isBlank()) throw DailyProcessingController.unavailable();
    try {
      var request = features.processing(url, audience).timeout(Duration.ofSeconds(15))
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(Json.encode(input))).build();
      var response = features.client.send(request, HttpResponse.BodyHandlers.ofInputStream());
      try (var stream = response.body()) {
        byte[] bytes = stream.readNBytes(262145);
        if (bytes.length > 262144) throw DailyProcessingController.unavailable();
        var result = Json.object(Json.decode(new String(bytes, StandardCharsets.UTF_8)));
        if (response.statusCode() == 200) return result;
        if (Set.of(400, 404, 409).contains(response.statusCode())) {
          throw new ApiException(response.statusCode(), Json.text(result.get("error")));
        }
      }
    } catch (ApiException rejected) {
      throw rejected;
    } catch (Exception unavailable) {
      if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
    }
    throw DailyProcessingController.unavailable();
  }

  Map<String, Object> snapshot() {
    try {
      var response = new LinkedHashMap<>(call("gold", Json.map("action", "snapshot")));
      boolean enabled = allowRuns() && !Boolean.TRUE.equals(response.get("busy"));
      boolean hasGold = !Json.object(response.get("checkpoint")).isEmpty();
      var ready = Json.array(response.get("readyJobs"));
      response.put("runnable", Json.map("gold", enabled && Boolean.TRUE.equals(response.get("goldChainReady")),
          "rws", enabled && hasGold && ready.contains("rws"), "cdb", enabled && hasGold && ready.contains("cdb"),
          "pdpa", enabled && ready.contains("pdpa") && Boolean.TRUE.equals(response.get("cdbComplete"))));
      response.put("schedules", Json.map("gold", env.get("DAILY_PROCESSING_SCHEDULE_LABEL", "Manual or scheduled")));
      return response;
    } catch (ApiException unavailable) {
      return Json.map("available", false, "checkedAt", Instant.now());
    }
  }

  private boolean allowRuns() { return env.flag("DAILY_PROCESSING_EKS_ALLOW_RUNS"); }

  String trigger(String job, String actor) {
    if (!allowRuns()) throw new ApiException(503, "Manual runs are disabled");
    return submit(job, "Manual", actor, null, null);
  }

  String scheduled(String job, String actor, String scheduleKey) {
    return submit(job, "Scheduled", actor, null, scheduleKey);
  }

  private String submit(String job, String origin, String actor, RecoveryPlan plan, String scheduleKey) {
    var input = new LinkedHashMap<>(Json.map("action", "submit", "job", job, "origin", origin, "actor", actor));
    if (scheduleKey != null) input.put("scheduleKey", scheduleKey);
    if (plan != null) {
      input.put("missedRun", plan.run());
      input.put("publicationStamp", plan.publication());
    }
    String id = Json.text(call(job, input).get("id"));
    if (id.isBlank()) throw DailyProcessingController.unavailable();
    return id;
  }

  List<Object> log(String job, String run) {
    return Json.array(history(job, run).get("lines"));
  }

  private Map<String, Object> history(String job, String run) {
    return call("gold", Json.map("action", "history", "job", job, "run", run));
  }

  RecoveryPlan recovery(String job, String run) {
    var missed = history(job, run);
    var status = call("gold", Json.map("action", "snapshot"));
    var checkpoint = Json.object(status.get("checkpoint"));
    var recent = Json.objects(Json.object(status.get("runs")).get(job));
    var later = recent.stream()
        .filter(row -> Set.of("succeeded", "warning").contains(row.get("status")))
        .map(row -> DailyProcessingController.time(row.get("finishedAt"))).filter(Objects::nonNull)
        .filter(time -> time.isAfter(Optional.ofNullable(DailyProcessingController.time(missed.get("startedAt")))
            .orElse(Instant.MAX))).max(Comparator.naturalOrder()).orElse(null);
    return RecoveryPlan.plan(job, run, missed, later, Json.text(checkpoint.get("stamp")),
        DailyProcessingController.time(checkpoint.get("publishedAt")), Boolean.TRUE.equals(status.get("busy")),
        allowRuns() && Json.array(status.get("readyJobs")).contains(job), Boolean.TRUE.equals(status.get("cdbComplete")),
        Boolean.TRUE.equals(status.get("pdpaComplete")));
  }

  String recover(String job, String run, String actor, String approved) {
    var plan = recovery(job, run);
    plan.requireCurrent(approved);
    return submit(job, "Recovery", actor, plan, null);
  }
}
