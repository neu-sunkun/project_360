package com.workbench.processing;

import com.workbench.security.ApiSecurity;
import com.workbench.security.KubernetesWorkloads;
import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import com.workbench.shared.Json;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
final class ProcessingScheduleController {
  private final Env env;
  private final KubernetesWorkloads workloads;
  private final ServiceDailyProcessing processing;

  ProcessingScheduleController(Env env, KubernetesWorkloads workloads, ServiceDailyProcessing processing) {
    this.env = env;
    this.workloads = workloads;
    this.processing = processing;
  }

  @PostMapping("/internal/daily-processing/schedule/{job}")
  @ResponseStatus(HttpStatus.ACCEPTED)
  Map<String, Object> schedule(@PathVariable String job,
      @RequestHeader(name="Authorization", required=false) String authorization,
      @RequestBody Map<String, Object> body) {
    if (!DailyProcessingController.JOBS.contains(job)) throw new ApiException(404, "Unknown processing job");
    String namespace = env.get("DAILY_PROCESSING_SCHEDULER_NAMESPACE");
    if (!"service".equals(env.get("DAILY_PROCESSING_MODE")) || !"jwt".equals(env.get("SERVICE_AUTH_MODE"))
        || namespace.isBlank()) throw DailyProcessingController.unavailable();
    var identity = workloads.review(ApiSecurity.bearer(authorization));
    if (!identity.subject().equals("system:serviceaccount:" + namespace + ":workbench-schedule-" + job)) {
      throw new ApiException(403, "This workload cannot start the requested job");
    }
    String execution = Json.text(body.get("executionId"));
    if (!execution.matches("[a-z0-9][-a-z0-9]{0,62}")) throw ApiException.bad("Invalid schedule execution ID");
    String id = processing.scheduled(job, identity.subject(), execution);
    return Json.map("id", id, "job", job, "status", "queued");
  }
}
