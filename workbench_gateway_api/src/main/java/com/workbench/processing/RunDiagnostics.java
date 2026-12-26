package com.workbench.processing;

import java.util.*;
import java.util.regex.Pattern;

final class RunDiagnostics {
  record Entry(String code, String stage, String description, String nextStep) {}
  private record Meaning(String description, String nextStep) {}

  private static final Pattern STAGE = Pattern.compile("^([A-Za-z][A-Za-z0-9 /-]{0,79}) failed \\(([A-Z0-9_]{2,50})\\)\\.?$");
  private static final Pattern CODE = Pattern.compile("^(?:(?:code|sqlState|SQLSTATE|status|p_status|Kubernetes) )?([A-Za-z0-9_]{2,50})$");
  private static final Pattern JOB_STATUS = Pattern.compile("^Job status (queued|running|succeeded|failed|interrupted|unknown)$");
  private static final Pattern EXIT = Pattern.compile("^Exit code (-?\\d{1,10})$");
  private static final Pattern ROUTINE = Pattern.compile("^Database routine ((?:cdb_daily|pdpa_daily)\\.[a-z0-9_]+:[0-9]+)$");
  private static final Pattern OUTCOME = Pattern.compile("^(RWS|CDB|PDPA) ([A-Z_]{2,35})$");

  static List<Entry> explain(List<?> lines) {
    var byCode = new LinkedHashMap<String, Entry>();
    for (Object value : lines) {
      if (!(value instanceof String line)) continue;
      var entry = explainLine(line.strip());
      if (entry == null) continue;
      String key = entry.code();
      var previous = byCode.get(key);
      if (previous != null && !previous.stage().isBlank() && !entry.stage().isBlank()
          && !previous.stage().equals(entry.stage())) key += "@" + entry.stage();
      byCode.merge(key, entry, (old, current) -> old.stage().isBlank() ? current : old);
    }
    // Put the cause ahead of the generic process or Kubernetes summary.
    var result = new ArrayList<>(byCode.values());
    result.sort(Comparator.comparing(entry -> entry.code().startsWith("Exit code ") || entry.code().startsWith("Job status ")));
    return result;
  }

  private static Entry explainLine(String line) {
    var stage = STAGE.matcher(line);
    if (stage.matches()) return forCode(stage.group(2), stage.group(1));
    var outcome = OUTCOME.matcher(line);
    if (outcome.matches()) return forCode(outcome.group(2), outcome.group(1));
    var exit = EXIT.matcher(line);
    if (exit.matches()) return exit.group(1).equals("0")
        ? new Entry(line, "", "The process reported a successful exit.", "")
        : new Entry(line, "", "The process exited with an error. The exit code alone does not identify the cause.",
            "If no specific cause is shown, check the worker log for this run.");
    var status = JOB_STATUS.matcher(line);
    if (status.matches()) return new Entry(line, "", "Kubernetes reports this job as " + status.group(1) + ".", "");
    var routine = ROUTINE.matcher(line);
    if (routine.matches()) return new Entry(routine.group(1), "", "PostgreSQL reported this routine and line in the error context.", "");
    if (line.equals("Service processing completed.")) return forCode("APPLIED", "");
    if (line.equals("The processing worker stopped before recording a result.")) return forCode("WORKER_INTERRUPTED", "");
    if (line.equals("The prerequisite CDB run failed or was interrupted.")) return forCode("PDPA_REQUIRES_CDB", "");
    var code = CODE.matcher(line);
    return code.matches() ? forCode(code.group(1), "") : null;
  }

  private static Entry forCode(String code, String stage) {
    var meaning = switch (code) {
      case "42704" -> meaning("PostgreSQL could not find a required object, such as a role or type.",
          stage.equalsIgnoreCase("Grant reader access")
              ? "Check that the reader roles expected by this environment exist in the target database."
              : "Check the job log for the object name and verify the database roles and migrations for this environment.");
      case "42P01" -> meaning("A required PostgreSQL table or view was missing.", "Check that the job points to the intended database and that its owner migrations ran.");
      case "42703", "GOLD_COPY_COLUMNS_MISSING" -> meaning("A required database column was missing.", "Compare the source and target schemas with the version expected by the worker.");
      case "42883" -> meaning("PostgreSQL could not find a matching function or procedure.", "Check the installed routine and its arguments against the deployed worker version.");
      case "3D000", "3F000" -> meaning("The configured PostgreSQL database or schema was missing.", "Check the environment endpoint and schema installation.");
      case "42501" -> meaning("The database role lacks a required privilege.", "Check the worker's login, effective role and grants for this operation.");
      case "28P01", "28000" -> meaning("PostgreSQL rejected the login or authentication method.", "Check the configured login and its password or RDS IAM setup.");
      case "08001", "ECONNREFUSED", "ENOTFOUND", "EAI_AGAIN", "ETIMEDOUT", "CONNECTION_TIMEOUT" ->
          meaning("The worker could not establish the connection.", "Check the endpoint, DNS, port and network access for the stage shown.");
      case "08006", "57P01", "CONNECTION_LOST", "ECONNRESET", "EPIPE" ->
          meaning("The database connection closed during processing.", "Check database restarts, failover and network connectivity around the run time.");
      case "CERT_HAS_EXPIRED", "SELF_SIGNED_CERT_IN_CHAIN", "UNABLE_TO_VERIFY_LEAF_SIGNATURE", "ERR_TLS_CERT_ALTNAME_INVALID" ->
          meaning("The worker could not verify the endpoint's TLS certificate.", "Check the endpoint hostname and deployed CA bundle.");
      case "57014" -> meaning("PostgreSQL cancelled the query. This can happen after a timeout or an explicit cancellation.", "Check the database log for the cancellation reason.");
      case "STATEMENT_TIMEOUT", "QUERY_READ_TIMEOUT", "DeadlineExceeded", "GOLD_IMPORT_TIMEOUT", "PROCESS_TIMEOUT" ->
          meaning("The operation exceeded its configured time limit.", "Check the last stage, database workload and configured timeout.");
      case "55P03", "LOCK_TIMEOUT", "40P01", "40001" ->
          meaning("A conflicting database operation prevented this transaction from finishing.", "Check for concurrent writers, long transactions or lock waits before retrying.");
      case "53100", "53200", "53300", "OOMKilled" ->
          meaning("The database or worker ran out of a required resource.", "Check storage, memory or connection limits for the affected process.");
      case "23502" -> meaning("A required column rejected a missing value.", "Check the relevant input and the target table's constraints in the restricted log.");
      case "23503" -> meaning("A foreign-key constraint rejected the change.", "Check that the referenced record exists before the batch applies the change.");
      case "23505" -> meaning("A unique constraint rejected a duplicate value.", "Check the constraint and duplicate keys in the restricted log.");
      case "23514", "22P02", "22001", "22003", "22007" ->
          meaning("A value was rejected by a database type or constraint.", "Check the source field and target schema using the restricted worker log.");
      case "55000", "P0001" -> meaning("A database routine rejected the operation or an expected prerequisite was missing.",
          "Check the database routine and its error message in the restricted log.");
      case "LOCAL_GOLD_READER_MISSING" -> meaning("The workstation database is missing its Gold reader role.",
          "Verify the local Gold configuration and the workbench_gold_reader role.");
      case "PREFLIGHT_FAILED", "GOLD_CONFIG_INVALID" -> meaning("The Gold runner failed a startup check before it could continue.",
          "Check its database and Redshift settings, required files and runtime dependencies.");
      case "GOLD_ROW_COUNT_CHANGED" -> meaning("The source row count changed while the table was being copied.",
          "Check for a concurrent source load before retrying.");
      case "GOLD_CHECKSUM_MISMATCH" -> meaning("The copied data did not match the source checksum.", "Check the table and source snapshot in the restricted import log.");
      case "GOLD_ACCOUNT_LINK_INVALID" -> meaning("Gold market information did not have a unique matching account with consistent upstream IDs.",
          "Check account and market-information keys in the source feed.");
      case "GOLD_SUBS8_NOT_READY", "GOLD_SUBS8_COUNTS_INVALID", "GOLD_EVENT_INPUT_INCOMPLETE", "GOLD_BUSINESS_DATE_INVALID" ->
          meaning("The Gold SUBS8 business-date or event feed was missing or failed validation.", "Check DATEPF and the add, change and delete feed metadata.");
      case "GOLD_NOT_READY", "GOLD_PUBLICATION_INVALID", "GOLD_PUBLICATION_MISSING", "GOLD_COPY_SOURCE_MISSING", "GOLD_COPY_SOURCE_UNAVAILABLE" ->
          meaning("The required Gold publication or source relation was unavailable.", "Confirm Gold completed and the worker can read its expected tables and checkpoint.");
      case "GOLD_PUBLICATION_BUSY", "GOLD_BUSY", "RWS_BUSY", "BATCH_BUSY", "GOLD_EXPORT_BUSY", "CDB_EXPORT_BUSY", "BUSY" ->
          meaning("Another process held a required lock.", "Check the active run or delivery and allow it to finish before retrying.");
      case "GOLD_GUARD_DISCONNECTED" -> meaning("The worker lost its connection to the Gold publication guard.",
          "Check Gold availability and verify the latest checkpoint before starting another run.");
      case "EXPECTED_GOLD_MISMATCH", "RECOVERY_PREVIEW_STALE", "CDB_JOB_PUBLICATION_MISMATCH", "CDB_EXPORT_SNAPSHOT_CHANGED", "RWS_EXPORT_SNAPSHOT_CHANGED" ->
          meaning("The publication changed or differed from the checkpoint pinned by this run.", "Verify the current Gold publication and reopen the recovery preview if applicable.");
      case "PDPA_REQUIRES_CDB", "CDB_JOB_FAILED", "CDB_JOB_NOT_COMPLETE" ->
          meaning("PDPA needs CDB to complete for the same Gold publication.", "Check the corresponding CDB run and resolve its failure first.");
      case "CDB_S3_CONFIG_INVALID", "RWS_S3_CONFIG_REQUIRED" -> meaning("The file-processing S3 settings were missing or invalid.",
          "Check the bucket, region and configured inbound or outbound prefix.");
      case "RWS_UTRADE_SIZE", "RWS_UTRADE_COLUMNS", "RWS_UTRADE_PARSE_FAILED" ->
          meaning("The inbound UTRADE file did not meet the expected size or CSV layout.", "Check the source file against the UTRADE import format.");
      case "AccessDenied", "ACCESSDENIED", "ACCESS_DENIED" -> meaning("The storage service denied access.", "Check the worker's IAM permissions and the bucket policy.");
      case "ENOENT", "EACCES", "ERR_INVALID_URL" ->
          meaning("The worker could not read a required file or use a configured URL.", "Check the stage's file mounts, permissions and connection settings.");
      case "GOLD_COPY_FOREIGN_TABLE", "GOLD_COPY_TARGET_INVALID" ->
          meaning("The Gold copy target is not a supported local table.", "Check the target relation and complete the required migration before retrying.");
      case "GOLD_COPY_COUNT_MISMATCH" -> meaning("The number of rows copied did not match the expected count.",
          "Check the source publication and the target copy receipt.");
      case "WITH_EXCEPTIONS" -> meaning("Processing completed and recorded exceptions.", "Review the batch exceptions before deciding whether recovery is needed.");
      case "ALREADY_PROCESSED", "ALREADY_IMPORTED", "ALREADY_PUBLISHED" -> meaning("The worker found a receipt for work that was already completed.", "");
      case "APPLIED", "IMPORTED", "PUBLISHED", "SUCCEEDED" -> meaning("The worker completed this step.", "");
      case "NO_FILE" -> meaning("There was no inbound file for the expected business date.", "Check the inbound location if a file was expected.");
      case "DISABLED", "BASELINED", "PREPARED" -> meaning("The routine returned a setup or preparatory state and stopped before normal processing completed.",
          "Check the batch's readiness and enablement settings.");
      case "SOURCE_COVERAGE_UNVERIFIED" -> meaning("The worker could not verify source coverage for the business date.",
          "Check the publication date, feeds and recorded source coverage.");
      case "NEWER_CONSENT_REVIEW_REQUIRED" -> meaning("A consent record changed after the missed run.",
          "Review the newer consent before proceeding with recovery.");
      case "BackoffLimitExceeded" -> meaning("Kubernetes stopped retrying the workload after it reached its retry limit.",
          "Check the failed pod and runner diagnostics for the underlying error.");
      case "ImagePullBackOff", "ErrImagePull" -> meaning("Kubernetes could not pull the worker image.", "Check the image reference, registry access and pull credentials.");
      case "WORKER_INTERRUPTED" -> meaning("The processing worker stopped before recording an outcome.",
          "Check worker restarts and the database receipt before retrying.");
      case "JOB_FAILED", "UNEXPECTED_ERROR", "FAILED", "UNEXPECTED_STATUS", "GOLD_IMPORT_FAILED" ->
          meaning("The worker reported a failure without a specific reason code.", "Use the stage and run time to locate the restricted worker log.");
      default -> {
        var batchStatus = Pattern.compile("^(?:RWS|CDB|PDPA)_(BUSY|DISABLED|SOURCE_COVERAGE_UNVERIFIED|NEWER_CONSENT_REVIEW_REQUIRED|BASELINED|PREPARED|UNEXPECTED_STATUS|FAILED)$").matcher(code);
        if (batchStatus.matches()) {
          var entry = forCode(batchStatus.group(1), "");
          yield meaning(entry.description(), entry.nextStep());
        }
        if (code.endsWith("_EXPORT_RECEIPT_INVALID") || code.endsWith("_EXPORT_RECEIPT_CONFLICT")
            || code.endsWith("_EXPORT_VERIFY_FAILED") || code.equals("FILE_CHANGED"))
          yield meaning("The worker could not verify that the file matches its delivery receipt.",
              "Compare the prepared receipt and stored file before attempting redelivery.");
        if (code.matches("(DISPATCH_TEMPLATE|DISPATCH_CREATE|GOLD_WORKER)_HTTP_[0-9]{3}"))
          yield meaning("The Kubernetes API rejected a request needed to start processing.",
              "Check the HTTP status, job template and Kubernetes permissions.");
        yield meaning("This diagnostic code has no specific explanation in the dashboard.",
            "Search for the code and run time in the restricted worker log.");
      }
    };
    return new Entry(code, stage, meaning.description(), meaning.nextStep());
  }

  private static Meaning meaning(String description, String nextStep) {
    return new Meaning(description, nextStep);
  }
}
