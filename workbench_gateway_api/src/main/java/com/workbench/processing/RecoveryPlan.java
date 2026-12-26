package com.workbench.processing;

import com.workbench.shared.ApiException;
import com.workbench.shared.Json;
import java.time.Instant;
import java.util.*;

record RecoveryPlan(String job, String run, Instant missedAt, String publication, Instant publishedAt,
                    Instant laterSuccess, String state, String detail) {
  private static final Set<String> RECOVERABLE = Set.of("failed", "interrupted", "warning");

  static RecoveryPlan plan(String job, String run, Map<String, Object> missed, Instant later,
                           String publication, Instant publishedAt, boolean busy,
                           boolean enabled, boolean cdbComplete, boolean pdpaComplete) {
    if (!RECOVERABLE.contains(Json.text(missed.get("status")))) {
      throw new ApiException(404, "This run is unavailable for recovery");
    }
    Instant started = DailyProcessingController.time(missed.get("startedAt"));
    if (started == null || started.isAfter(Instant.now())) {
      throw new ApiException(409, "The missed run time could not be verified");
    }
    String state = "ready", detail;
    if (publishedAt == null) {
      state = "blocked";
      detail = "A verified Gold publication is required before recovery can proceed.";
    } else if ((job.equals("gold") && !publishedAt.isBefore(started)) || (job.equals("pdpa") && pdpaComplete)) {
      state = "covered";
      detail = "A later completion already covers this run. No job will be started.";
    } else if (busy || !enabled || (job.equals("pdpa") && !cdbComplete)) {
      state = "blocked";
      detail = busy ? "Wait for the active Daily Processing job to finish."
          : !enabled ? "Manual processing is currently unavailable."
          : "CDB must complete for this Gold publication before PDPA can recover.";
    } else {
      detail = switch (job) {
        case "gold" -> "Refresh Gold from its current source. Downstream stages keep their own checkpoints and run separately.";
        case "rws", "cdb" -> "Check the missed window against current Gold and process only outstanding work. A later success may already cover all accounts. File delivery is separate.";
        default -> "Use the current Gold and CDB publication to process pending consent events. Newer consent changes require review.";
      };
    }
    return new RecoveryPlan(job, run, started, publication, publishedAt, later, state, detail);
  }

  String version() {
    return Json.sha256(Json.encode(Json.map("job", job, "run", run, "missedAt", missedAt,
        "publication", publication, "laterSuccess", laterSuccess, "state", state)));
  }

  Map<String, Object> view() {
    return Json.map("missedAt", missedAt, "goldPublication", publishedAt,
        "laterSuccess", laterSuccess, "state", state, "detail", detail, "version", version());
  }

  void requireCurrent(String approved) {
    if (!version().equals(approved) || !"ready".equals(state)) {
      throw new ApiException(409, "Recovery conditions changed. Open a new preview before confirming.");
    }
  }
}
