package com.workbench.processing;

import com.workbench.shared.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import javax.net.ssl.*;

final class KubernetesDailyProcessing {
  static final Map<String, String> CRONS = Map.of("gold", "gold-daily-refresh",
      "rws", "inhousesystems-daily-processing", "cdb", "cdb-daily-processing", "pdpa", "pdpa-daily-processing");
  private static final List<String> CHECKPOINT = List.of("EXPECTED_GOLD_JOB_NAMESPACE", "EXPECTED_GOLD_JOB_NAME",
      "EXPECTED_GOLD_SOURCE_COMPLETED_AT", "EXPECTED_GOLD_PUBLICATION_DATE");
  private static final Pattern MARKER = Pattern.compile("(?m)^Workbench Gold checkpoint ([0-9TZ .:+\\-]{10,40}) (\\d{4}-\\d{2}-\\d{2})[ \\t]*$");
  private static final Pattern DIAGNOSTIC = Pattern.compile(
      "(?m)^(?:Database Job failed|Gold handoff to (?:cdb|inhousesystems) failed) \\(([A-Z0-9_]{3,50})\\)|" +
          "^((?:RWS|CDB|PDPA) (?:APPLIED|WITH_EXCEPTIONS|FAILED|BUSY|DISABLED|SOURCE_COVERAGE_UNVERIFIED|ALREADY_PROCESSED))\\b|" +
          "^(?:gold|inhousesystems|cdb|pdpa): ((?:connect (?:Gold|RWS|CDB|CDB reference|PDPA)|read Gold checkpoint|" +
          "verify Gold publication|import Gold|refresh (?:RWS|CDB|PDPA) copies|run (?:RWS|CDB|PDPA) SQL batch|" +
          "run RWS file stages|publish CDB Third Party file|Connect to target database|Prepare publication|Connect to Redshift|" +
          "Copy and validate source data|Write publication tables|Validate Gold business date|Commit source snapshot|" +
          "Build database indexes|Record publication checkpoint|Grant reader access|Commit publication) failed \\([A-Z0-9_]{2,45}\\)\\.)$");
  private static final String ENTRY = "/opt/workbench/deployment/gold-refresh/run.cjs";
  private static final String RECOVERY_ENTRY = "/opt/workbench/deployment/gold-refresh/recover.cjs";
  private final Env env;
  private final Transport transport;
  private volatile HttpClient http;
  private Map<String, Object> lastSnapshot;
  private Instant inspectedAt = Instant.EPOCH;

  @FunctionalInterface
  interface Transport { String exchange(String method, String resource, Object data, boolean allowMissing); }

  KubernetesDailyProcessing(Env env) { this(env, null); }

  KubernetesDailyProcessing(Env env, Transport transport) { this.env = env; this.transport = transport; }

  synchronized Map<String, Object> snapshot() {
    if (lastSnapshot != null && Instant.now().isBefore(inspectedAt.plusSeconds(8))) return lastSnapshot;
    try {
      Cluster cluster = inspect();
      Map<String, Object> runs = new LinkedHashMap<>(), schedules = new LinkedHashMap<>(), runnable = new LinkedHashMap<>();
      for (String job : DailyProcessingController.JOBS) {
        var cron = cluster.crons.get(job);
        var spec = object(cron, "spec");
        String schedule = job.equals("gold") ? cron.isEmpty() ? "CronJob unavailable"
            : Boolean.TRUE.equals(spec.get("suspend")) ? "CronJob suspended"
            : "CronJob · " + Json.text(spec.get("schedule")) + " " + Json.text(spec.get("timeZone"))
            : DailyProcessingController.DEPENDENCIES.get(job);
        schedules.put(job, schedule.trim());
        runs.put(job, cluster.jobs.get(job).stream().limit(8).map(KubernetesDailyProcessing::summary).toList());
        runnable.put(job, env.flag("DAILY_PROCESSING_EKS_ALLOW_RUNS") && !cluster.busy() && !cron.isEmpty()
            && (job.equals("gold") || cluster.gold() != null));
      }
      lastSnapshot = Json.map("available", !cluster.crons.get("gold").isEmpty(), "checkedAt", Instant.now(),
          "runs", runs, "schedules", schedules, "runnable", runnable, "metadata", readings(cluster));
    } catch (ApiException unavailable) {
      lastSnapshot = Json.map("available", false, "checkedAt", Instant.now());
    }
    inspectedAt = Instant.now();
    return lastSnapshot;
  }

  synchronized String trigger(String job, String actor) {
    return start(job, actor, inspect(), null);
  }

  synchronized String recover(String job, String run, String version, String actor) {
    var cluster = inspect();
    var plan = recovery(cluster, job, run);
    plan.requireCurrent(version);
    return start(job, actor, cluster, plan);
  }

  RecoveryPlan recovery(String job, String run) {
    return recovery(inspect(), job, run);
  }

  private RecoveryPlan recovery(Cluster cluster, String job, String run) {
    var records = cluster.jobs.get(job);
    var failed = records.stream().filter(row -> run.equals(name(row))).findFirst().map(KubernetesDailyProcessing::summary)
        .orElse(Map.of());
    Instant missedAt = DailyProcessingController.time(failed.get("startedAt"));
    Instant later = records.stream().filter(row -> status(row).equals("succeeded"))
        .map(row -> DailyProcessingController.time(object(row, "status").get("completionTime")))
        .filter(time -> time != null && missedAt != null && time.isAfter(missedAt)).max(Comparator.naturalOrder()).orElse(null);
    Map<String, Object> current;
    try { current = checkpoint(cluster); }
    catch (ApiException unavailable) { if (unavailable.status != 409) throw unavailable; current = Map.of(); }
    String publication = Json.text(current.get(CHECKPOINT.get(2)));
    return RecoveryPlan.plan(job, run, failed, later, publication,
        current.isEmpty() ? null : checkpointInstant(publication), cluster.busy(),
        env.flag("DAILY_PROCESSING_EKS_ALLOW_RUNS") && !cluster.crons.get(job).isEmpty(),
        completedFor(cluster, "cdb", current), completedFor(cluster, "pdpa", current));
  }

  private static boolean completedFor(Cluster cluster, String job, Map<String, Object> checkpoint) {
    return !checkpoint.isEmpty() && cluster.jobs.get(job).stream().anyMatch(parent ->
        status(parent).equals("succeeded") && !isRecovery(parent) && checkpoint.equals(pinned(parent)));
  }

  private String start(String job, String actor, Cluster cluster, RecoveryPlan plan) {
    if (!env.flag("DAILY_PROCESSING_EKS_ALLOW_RUNS")) {
      throw new ApiException(503, "EKS manual runs are disabled");
    }
    if (cluster.busy()) throw new ApiException(409, "A daily processing job is already active");
    var cron = cluster.crons.get(job);
    if (cron.isEmpty()) throw new ApiException(503, "The CronJob template is unavailable");
    var jobSpec = object(object(cron, "spec"), "jobTemplate");
    var jobTemplate = object(jobSpec, "spec");
    var pod = object(object(jobTemplate, "template"), "spec");
    var containers = Json.objects(pod.get("containers"));
    if (containers.size() != 1 || !List.of("node").equals(containers.getFirst().get("command"))) {
      throw new ApiException(503, "The CronJob entry point is unsupported");
    }
    var container = containers.getFirst();
    if (!validEntry(job, container.get("args"))) throw new ApiException(503, "The CronJob entry point is unsupported");
    if (!job.equals("gold")) {
      var checkpoint = checkpoint(cluster);
      if (job.equals("pdpa") && !completedFor(cluster, "cdb", checkpoint)) {
        throw new ApiException(409, "CDB must finish processing the current Gold publication first");
      }
      var variables = new ArrayList<>(Json.objects(container.get("env")).stream()
          .filter(item -> !CHECKPOINT.contains(item.get("name"))).toList());
      checkpoint.forEach((key, value) -> variables.add(Json.map("name", key, "value", value)));
      container.put("env", variables);
    }
    if (plan != null) {
      String mode = Json.text(Json.array(container.get("args")).get(1));
      container.put("args", List.of(RECOVERY_ENTRY, mode));
      var variables = new ArrayList<>(Json.objects(container.get("env")).stream()
          .filter(item -> !Json.text(item.get("name")).startsWith("RECOVERY_")).toList());
      variables.add(Json.map("name", "RECOVERY_MISSED_AT", "value", plan.missedAt().toString()));
      variables.add(Json.map("name", "RECOVERY_GOLD_PUBLICATION", "value", plan.publication()));
      container.put("env", variables);
    }
    var latest = cluster.jobs.get(job).stream().findFirst().map(KubernetesDailyProcessing::name).orElse("first");
    String name = job + "-manual-" + Json.sha256(namespace() + "/" + job + "/" + latest).substring(0, 20);
    var annotations = new LinkedHashMap<>(object(object(jobSpec, "metadata"), "annotations"));
    annotations.put("cronjob.kubernetes.io/instantiate", "manual");
    annotations.put("workbench.io/requested-by", actor);
    if (plan != null) annotations.put("workbench.io/recovery-of", plan.run());
    var labels = new LinkedHashMap<>(object(object(jobSpec, "metadata"), "labels"));
    labels.put("app.kubernetes.io/name", CRONS.get(job));
    var owner = Json.map("apiVersion", "batch/v1", "kind", "CronJob", "name", CRONS.get(job),
        "uid", object(cron, "metadata").get("uid"), "controller", true, "blockOwnerDeletion", false);
    var manifest = Json.map("apiVersion", "batch/v1", "kind", "Job",
        "metadata", Json.map("name", name, "namespace", namespace(), "annotations", annotations, "labels", labels,
            "ownerReferences", List.of(owner)),
        "spec", jobTemplate);
    call("POST", batch() + "/jobs", manifest, false);
    lastSnapshot = null;
    return name;
  }

  List<String> log(String job, String id) {
    var record = job(id);
    var cron = cron(job);
    if (!owned(record, cron)) throw new ApiException(404, "Run diagnostics are unavailable");
    var logs = new ArrayList<>(podLogs(record));
    if (job.equals("gold") && coordinate(record)) {
      var worker = worker(record);
      if (!worker.isEmpty()) logs.addAll(podLogs(worker));
    }
    var lines = new LinkedHashSet<String>();
    lines.add("Job status " + status(record));
    for (var condition : Json.objects(object(record, "status").get("conditions"))) {
      String reason = Json.text(condition.get("reason"));
      if (reason.matches("[A-Za-z][A-Za-z0-9]{1,50}")) lines.add("Kubernetes " + reason);
    }
    for (String contents : logs) DIAGNOSTIC.matcher(contents).results().limit(25).forEach(match -> {
      for (int group = 1; group <= match.groupCount(); group++) {
        if (match.group(group) != null) lines.add(match.group(group));
      }
    });
    return lines.stream().limit(25).toList();
  }

  private Cluster inspect() {
    var crons = new LinkedHashMap<String, Map<String, Object>>();
    for (String key : DailyProcessingController.JOBS) crons.put(key, cron(key));
    var filter = "app.kubernetes.io/name in (" + String.join(",", CRONS.values()) + ")";
    var all = list(batch() + "/jobs", filter, 500);
    var jobs = new LinkedHashMap<String, List<Map<String, Object>>>();
    for (var entry : crons.entrySet()) {
      jobs.put(entry.getKey(), all.stream().filter(row -> owned(row, entry.getValue()))
          .sorted(Comparator.comparing((Map<String, Object> row) -> stamp(row, "creationTimestamp")).reversed())
          .toList());
    }
    GoldRun publication = null;
    for (var row : jobs.get("gold")) {
      if (status(row).equals("succeeded")) {
        publication = new GoldRun(row, coordinate(row) ? workerName(row) : name(row),
            DailyProcessingController.time(object(row, "status").get("completionTime")));
      } else if (status(row).equals("failed") && coordinate(row)) {
        var worker = worker(row);
        if (!worker.isEmpty() && status(worker).equals("succeeded")) {
          publication = new GoldRun(row, name(worker), DailyProcessingController.time(object(worker, "status").get("completionTime")));
        }
      }
      if (publication != null && publication.completed != null) break;
      publication = null;
    }
    return new Cluster(crons, jobs, publication);
  }

  private List<Object> readings(Cluster cluster) {
    List<Object> readings = new ArrayList<>();
    var gold = cluster.gold();
    if (gold == null) return readings;
    // Jobs prove which pipeline completed. They do not supply an independent database health check.
    Instant completed = gold.completed;
    String sourceJob = gold.sourceJob;
    Map<String, Object> marker = retainedCheckpoint(cluster, sourceJob);
    Instant publication = marker.isEmpty() ? completed : checkpointInstant(marker.get(CHECKPOINT.get(2)));
    readings.add(Json.map("id", "gold", "available", true, "completedAt", completed,
        "publication", publication, "exactPublication", !marker.isEmpty(), "evidence", "Completed Gold Job"));
    for (String key : List.of("rws", "cdb", "pdpa")) {
      var last = cluster.jobs.get(key).stream().filter(row -> status(row).equals("succeeded") && !isRecovery(row)).findFirst();
      last.ifPresent(row -> readings.add(Json.map("id", key, "available", true,
          "completedAt", object(row, "status").get("completionTime"),
          "publication", sourceJob.equals(pinned(row).get(CHECKPOINT.get(1))) ? publication : Instant.EPOCH,
          "evidence", "Completed Job for Gold publication")));
    }
    return readings;
  }

  private Map<String, Object> checkpoint(Cluster cluster) {
    var gold = cluster.gold();
    if (gold == null) throw new ApiException(409, "A completed Gold Job is required");
    String sourceJob = gold.sourceJob;
    var retained = retainedCheckpoint(cluster, sourceJob);
    if (!retained.isEmpty()) return retained;
    var source = coordinate(gold.parent) ? worker(gold.parent) : gold.parent;
    if (!source.isEmpty() && status(source).equals("succeeded")) {
      for (String contents : podLogs(source)) {
        var marker = MARKER.matcher(contents);
        if (!marker.find()) continue;
        var result = Json.map(CHECKPOINT.get(0), namespace(), CHECKPOINT.get(1), sourceJob,
            CHECKPOINT.get(2), marker.group(1).strip(), CHECKPOINT.get(3), marker.group(2));
        if (validCheckpoint(result)) return result;
      }
    }
    throw new ApiException(409, "The exact Gold publication could not be verified for this run");
  }

  private Map<String, Object> retainedCheckpoint(Cluster cluster, String sourceJob) {
    for (String downstream : List.of("rws", "cdb", "pdpa")) {
      for (var row : cluster.jobs.get(downstream)) {
        var pinned = pinned(row);
        if (sourceJob.equals(pinned.get(CHECKPOINT.get(1))) && namespace().equals(pinned.get(CHECKPOINT.getFirst()))
            && validCheckpoint(pinned)) return pinned;
      }
    }
    return Map.of();
  }

  static boolean validCheckpoint(Map<String, Object> pinned) {
    try {
      return pinned.keySet().containsAll(CHECKPOINT)
          && checkpointInstant(pinned.get(CHECKPOINT.get(2))) != null
          && LocalDate.parse(Json.text(pinned.get(CHECKPOINT.get(3)))) != null;
    } catch (DateTimeException invalid) { return false; }
  }

  private static Instant checkpointInstant(Object raw) {
    String iso = Json.text(raw).strip().replace(' ', 'T');
    if (iso.matches(".*[+-]\\d{2}$")) iso += ":00";
    return OffsetDateTime.parse(iso).toInstant();
  }

  static boolean validEntry(String job, Object args) {
    return switch (job) {
      case "gold" -> List.of(ENTRY, "gold").equals(args) || List.of(ENTRY, "coordinate").equals(args);
      case "rws" -> List.of(ENTRY, "inhousesystems").equals(args);
      case "cdb", "pdpa" -> List.of(ENTRY, job).equals(args);
      default -> false;
    };
  }

  private static Map<String, Object> pinned(Map<String, Object> job) {
    var result = new HashMap<String, Object>();
    for (var env : Json.objects(container(job).get("env"))) {
      String key = Json.text(env.get("name"));
      if (CHECKPOINT.contains(key)) result.put(key, env.get("value"));
    }
    return result;
  }

  private static Map<String, Object> container(Map<String, Object> job) {
    return Json.objects(object(object(object(job, "spec"), "template"), "spec").get("containers"))
        .stream().findFirst().orElse(Map.of());
  }

  private static Map<String, Object> summary(Map<String, Object> job) {
    var status = object(job, "status");
    var annotations = object(object(job, "metadata"), "annotations");
    Object finished = status.get("completionTime");
    if (finished == null) finished = Json.objects(status.get("conditions")).stream()
        .filter(item -> "Failed".equals(item.get("type")) && "True".equals(item.get("status")))
        .map(item -> item.get("lastTransitionTime")).filter(Objects::nonNull).findFirst().orElse(null);
    return Json.map("id", name(job), "startedAt", status.getOrDefault("startTime", stamp(job, "creationTimestamp")),
        "finishedAt", finished, "origin", isRecovery(job) ? "Recovery"
            : "manual".equals(annotations.get("cronjob.kubernetes.io/instantiate")) ? "Manual" : "Scheduled",
        "status", status(job));
  }

  static String status(Map<String, Object> job) {
    Map<String, Object> status = object(job, "status");
    for (var condition : Json.objects(status.get("conditions"))) {
      if (!"True".equals(condition.get("status"))) continue;
      if ("Failed".equals(condition.get("type"))) return "failed";
      if ("Complete".equals(condition.get("type"))) return "succeeded";
    }
    return Json.integer(status.get("active"), 0) > 0 ? "running" : "queued";
  }

  private Map<String, Object> worker(Map<String, Object> parent) {
    var worker = job(workerName(parent));
    return hasOwner(worker, "Job", parent) ? worker : Map.of();
  }

  private String workerName(Map<String, Object> parent) {
    return "gold-work-" + Json.sha256(namespace() + "/" + name(parent)).substring(0, 24);
  }

  private static boolean coordinate(Map<String, Object> job) {
    Object args = container(job).get("args");
    return List.of(ENTRY, "coordinate").equals(args) || List.of(RECOVERY_ENTRY, "coordinate").equals(args);
  }

  private static boolean isRecovery(Map<String, Object> job) {
    return object(object(job, "metadata"), "annotations").containsKey("workbench.io/recovery-of");
  }

  private List<String> podLogs(Map<String, Object> job) {
    var pods = list("/api/v1/namespaces/" + namespace() + "/pods", "batch.kubernetes.io/job-name=" + name(job), 50);
    var result = new ArrayList<String>();
    for (var pod : pods.stream().filter(row -> hasOwner(row, "Job", job))
        .sorted(Comparator.comparing((Map<String, Object> row) -> stamp(row, "creationTimestamp")).reversed())
        .limit(3).toList()) {
      String resource = "/api/v1/namespaces/" + namespace() + "/pods/" + identifier(name(pod))
          + "/log?tailLines=120&limitBytes=24576";
      result.add(call("GET", resource, null, true));
    }
    return result;
  }

  private static boolean owned(Map<String, Object> job, Map<String, Object> cron) {
    return !cron.isEmpty() && hasOwner(job, "CronJob", cron);
  }

  private static boolean hasOwner(Map<String, Object> child, String kind, Map<String, Object> owner) {
    String uid = Json.text(object(owner, "metadata").get("uid"));
    return !uid.isBlank() && Json.objects(object(child, "metadata").get("ownerReferences")).stream()
        .anyMatch(ref -> kind.equals(ref.get("kind")) && uid.equals(ref.get("uid")) && name(owner).equals(ref.get("name")));
  }

  private Map<String, Object> cron(String id) { return read(batch() + "/cronjobs/" + CRONS.get(id)); }
  private Map<String, Object> job(String id) { return read(batch() + "/jobs/" + identifier(id)); }
  private String batch() { return "/apis/batch/v1/namespaces/" + namespace(); }
  private String namespace() { return identifier(env.get("DAILY_PROCESSING_EKS_NAMESPACE")); }
  private static String name(Map<String, Object> item) { return stamp(item, "name"); }
  private static String stamp(Map<String, Object> item, String key) { return Json.text(object(item, "metadata").get(key)); }
  private static Map<String, Object> object(Map<String, Object> item, String key) { return Json.object(item.get(key)); }

  private static String identifier(String input) {
    if (!input.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) throw DailyProcessingController.unavailable();
    return input;
  }

  private Map<String, Object> read(String resource) {
    String body = call("GET", resource, null, true);
    return body.isEmpty() ? Map.of() : Json.object(Json.decode(body));
  }

  private List<Map<String, Object>> list(String resource, String selector, int limit) {
    var page = read(resource + "?limit=" + limit + "&labelSelector=" + URLEncoder.encode(selector, StandardCharsets.UTF_8));
    if (!Json.text(object(page, "metadata").get("continue")).isBlank()) throw DailyProcessingController.unavailable();
    return Json.objects(page.get("items"));
  }

  private String call(String method, String resource, Object data, boolean allowMissing) {
    if (transport != null) return transport.exchange(method, resource, data, allowMissing);
    try {
      URI server = URI.create(env.get("DAILY_PROCESSING_EKS_API", "https://kubernetes.default.svc"));
      if (!"https".equals(server.getScheme()) || server.getHost() == null || server.getUserInfo() != null
          || !List.of("", "/").contains(server.getPath()) || server.getQuery() != null || server.getFragment() != null) {
        throw DailyProcessingController.unavailable();
      }
      String token = Files.readString(Path.of(env.get("DAILY_PROCESSING_EKS_TOKEN_FILE", "/run/workbench-daily-eks/token"))).trim();
      var request = HttpRequest.newBuilder(server.resolve(resource)).timeout(Duration.ofSeconds(5))
          .header("Authorization", "Bearer " + token);
      if (method.equals("POST")) request.header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(Json.encode(data)));
      var response = client().send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
      try (var stream = response.body()) {
        if (allowMissing && response.statusCode() == 404) return "";
        if (response.statusCode() == 409) throw new ApiException(409, "A manual run has already been requested");
        if (response.statusCode() != 200 && response.statusCode() != 201) throw DailyProcessingController.unavailable();
        byte[] body = stream.readNBytes(2097153);
        if (body.length > 2097152) throw DailyProcessingController.unavailable();
        return new String(body, StandardCharsets.UTF_8);
      }
    } catch (ApiException error) { throw error; }
    catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      throw DailyProcessingController.unavailable();
    } catch (Exception error) { throw DailyProcessingController.unavailable(); }
  }

  private HttpClient client() throws Exception {
    if (http != null) return http;
    var store = KeyStore.getInstance(KeyStore.getDefaultType());
    store.load(null);
    try (var input = Files.newInputStream(Path.of(env.get("DAILY_PROCESSING_EKS_CA_FILE", "/run/workbench-daily-eks/ca.crt")))) {
      int i = 0;
      for (var certificate : CertificateFactory.getInstance("X.509").generateCertificates(input)) {
        store.setCertificateEntry("kube-" + i++, certificate);
      }
      if (i == 0) throw DailyProcessingController.unavailable();
    }
    var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    factory.init(store);
    var context = SSLContext.getInstance("TLS");
    context.init(null, factory.getTrustManagers(), null);
    http = HttpClient.newBuilder().sslContext(context).connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    return http;
  }

  private record GoldRun(Map<String, Object> parent, String sourceJob, Instant completed) {}

  private record Cluster(Map<String, Map<String, Object>> crons, Map<String, List<Map<String, Object>>> jobs, GoldRun gold) {
    boolean busy() {
      return jobs.values().stream().flatMap(List::stream)
          .anyMatch(job -> Set.of("queued", "running").contains(status(job)));
    }
  }
}
