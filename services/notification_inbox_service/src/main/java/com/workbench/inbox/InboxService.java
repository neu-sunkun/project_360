package com.workbench.inbox;

import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class InboxService {
  private static final Pattern INVALID_DEFINITION_NAME = Pattern.compile("[\\p{Cc}\\p{Cf}]");
  final InboxRepository repository;
  final Payloads payloads;
  public InboxService(InboxRepository repository, Payloads payloads) {
    this.repository = repository; this.payloads = payloads;
  }
  Map<String,Object> normalize(Map<String,Object> body) {
    var normalized = payloads.normalize(body);
    if (Set.of("workflow-submission", "decision-submission").contains(normalized.get("eventType")))
      throw InboxException.bad("Use the workflow-submission operation for publication alerts");
    return normalized;
  }
  public Object publish(Map<String,Object> body) {
    var n = normalize(body);
    var result = repository.publish(n);
    return result;
  }
  Map<String,Object> validateClient(Map<String,Object> body) {
    var n = normalize(body);
    String source = Json.text(n.get("source")), type = Json.text(n.get("eventType"));
    if (!(source.equals("master-search") && type.equals("export-completed"))
        && !(source.equals("inhouse-systems") && Set.of("pdpa-consent-created", "pdpa-consent-updated",
            "pdpa-consent-deleted", "pdpa-report-downloaded").contains(type)))
      throw InboxException.bad("Unsupported client notification event");
    return n;
  }
  public int client(Map<String,Object> body) {
    var n = validateClient(body);
    int count = repository.client(n);
    return count;
  }
  public int cases(List<Map<String,Object>> items) {
    if (items.isEmpty() || items.size() > 100) throw InboxException.bad("Invalid inbox batch");
    var safe = items.stream().map(n -> {
      var raw = new LinkedHashMap<>(n);
      String owner = owner(n.get("recipientKey"));
      raw.remove("recipientKey");
      int separator = owner.indexOf(':');
      raw.put("recipient", Json.map("provider", owner.substring(0, separator), "oid", owner.substring(separator + 1)));
      return normalize(raw);
    }).toList();
    int count = repository.batch(safe);
    return count;
  }
  public Object query(String action, Map<String,Object> body) {
    String owner = owner(body.get("owner"));
    boolean review = Boolean.TRUE.equals(body.get("review"));
    var scope = Map.of("owner", owner, "review", review,
        "publishWorkflows", Boolean.TRUE.equals(body.get("publishWorkflows")),
        "publishDecisions", Boolean.TRUE.equals(body.get("publishDecisions")));
    return switch (action) {
      case "summary" -> repository.summary(scope);
      case "list" -> {
        int limit = Json.integer(body.get("limit"), 30), offset = Json.integer(body.get("offset"), 0);
        if (limit < 1 || limit > 50 || offset < 0) throw InboxException.bad("Invalid pagination");
        yield repository.list(scope, limit, offset);
      }
      case "clear" -> repository.clear(scope);
      case "mark-all" -> repository.markAll(scope);
      case "mark" -> repository.mark(scope, uuid(body.get("id")));
      case "watch-get" -> {
        if (!review) throw new InboxException(403, "Workflow access required");
        yield Json.map("watching", repository.watching(owner, uuid(body.get("workflowId"))));
      }
      case "watch-set" -> {
        if (!review) throw new InboxException(403, "Workflow access required");
        if (!(body.get("watching") instanceof Boolean value)) throw InboxException.bad("watching must be boolean");
        repository.watch(owner, uuid(body.get("workflowId")), value);
        yield Json.map("watching", value);
      }
      default -> throw InboxException.bad("Unknown inbox operation");
    };
  }
  public int workflow(Map<String,Object> body) {
    UUID event = uuid(body.get("eventId")), workflow = uuid(body.get("workflowId"));
    Instant created;
    try { created = Instant.parse(Json.text(body.get("createdAt"))); }
    catch (Exception invalid) { throw InboxException.bad("Invalid workflow event time"); }
    if (created.isAfter(Instant.now().plusSeconds(60))) throw InboxException.bad("Invalid workflow event time");
    String name = Payloads.bounded(body.get("workflowName"), "workflowName", 200);
    if (!(body.get("draftVersion") instanceof Number version) || version.longValue() < 1
        || version.longValue() > Integer.MAX_VALUE || !(body.get("reviewRevision") instanceof Number revision)
        || revision.longValue() < 1) throw InboxException.bad("Invalid workflow review version");
    String title = CommandIntake.clip("Workflow needs review: " + name, 120);
    String preview = "Draft " + body.get("draftVersion") + " has dependency updates. Open the workflow to review them.";
    List<String> owners = repository.workflow(event, workflow, created.toString(), title, preview);
    return owners.size();
  }
  public int workflowSubmission(Map<String,Object> body) {
    UUID event = uuid(body.get("eventId")), definition = uuid(body.get("definitionId"));
    boolean workflow = switch (Json.text(body.get("kind"))) {
      case "WORKFLOW" -> true;
      case "DECISION" -> false;
      default -> throw InboxException.bad("Invalid submission kind");
    };
    if (!(body.get("definitionName") instanceof String rawName) || INVALID_DEFINITION_NAME.matcher(rawName).find())
      throw InboxException.bad("Invalid submission definitionName");
    String name = rawName.trim();
    if (name.isBlank() || name.length() > 200) throw InboxException.bad("Invalid submission definitionName");
    long revision;
    try {
      if (!(body.get("revision") instanceof Number value)) throw new NumberFormatException();
      revision = Long.parseLong(value.toString());
    } catch (NumberFormatException invalid) {
      throw InboxException.bad("Invalid submission revision");
    }
    if (revision < 1) throw InboxException.bad("Invalid submission revision");
    Instant created;
    try { created = Instant.parse(Json.text(body.get("createdAt"))); }
    catch (java.time.format.DateTimeParseException invalid) { throw InboxException.bad("Invalid submission time"); }
    if (created.isAfter(Instant.now().plusSeconds(60))) throw InboxException.bad("Invalid submission time");
    if (!(body.get("recipients") instanceof List<?> recipients) || recipients.isEmpty() || recipients.size() > 500)
      throw InboxException.bad("Expected 1 to 500 submission recipients");
    var keys = new ArrayList<String>(recipients.size());
    for (Object value : recipients) {
      String key = owner(value);
      if (key.length() > 200 || key.indexOf(0) >= 0) throw InboxException.bad("Invalid submission recipient key");
      keys.add(key);
    }
    String type = workflow ? "workflow-submission" : "decision-submission";
    String title = (workflow ? "Workflow" : "Decision table") + " awaiting publication: " + name;
    int titleLength = Math.min(120, title.codePointCount(0, title.length()));
    title = title.substring(0, title.offsetByCodePoints(0, titleLength));
    String preview = "Revision R" + revision + " was submitted for publication. Open it to review.";
    String path = "/workflow/" + (workflow ? "workflows" : "decisions") + "/" + definition + "/edit";
    return repository.workflowSubmission(event, type, title, preview, path, created, keys);
  }
  static String owner(Object value) {
    String owner = Json.text(value);
    if (!owner.matches("[a-z][a-z0-9-]{0,39}:[^\\s]{1,200}")) throw InboxException.bad("Invalid inbox owner");
    return owner;
  }
  static UUID uuid(Object value) {
    String text = Json.text(value);
    if (!text.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
      throw InboxException.bad("Invalid identifier");
    return UUID.fromString(text);
  }
}
