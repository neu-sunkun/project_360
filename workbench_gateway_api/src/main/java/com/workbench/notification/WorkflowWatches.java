package com.workbench.notification;

import com.workbench.configuration.Database;
import com.workbench.rbac.RbacService;
import com.workbench.security.User;
import com.workbench.shared.*;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class WorkflowWatches {
  private static final Pattern UNSAFE_NAME = Pattern.compile("[\\p{Cc}\\p{Cf}]");
  final Database db;
  final Notifications notifications;
  final RbacService rbac;
  public WorkflowWatches(Database db, Notifications notifications, RbacService rbac) {
    this.db=db; this.notifications=notifications; this.rbac=rbac;
  }
  void authorize(User user) {
    if(!notifications.canReviewWorkflows(user)) throw new ApiException(403,"Workflow access required");
  }
  public Object get(User user, UUID id) {
    authorize(user);
    if (notifications.sharedInbox()!=null) {
      var args=notifications.scope(user);args.put("workflowId",id.toString());
      return notifications.sharedInbox().call("watch-get",args);
    }
    return Json.map("watching",!db.query("notifications",
        "select 1 from workbench_workflow_watches where workflow_id=$1 and recipient_key=$2",id,user.ownerKey()).isEmpty());
  }
  public Object set(User user, UUID id, boolean watching) {
    authorize(user);
    if (notifications.sharedInbox()!=null) {
      var args=notifications.scope(user);args.put("workflowId",id.toString());args.put("watching",watching);
      return notifications.sharedInbox().call("watch-set",args);
    }
    if(watching) db.update("notifications",
        "insert into workbench_workflow_watches(workflow_id,recipient_key) values($1,$2) on conflict do nothing",id,user.ownerKey());
    else db.update("notifications","delete from workbench_workflow_watches where workflow_id=$1 and recipient_key=$2",id,user.ownerKey());
    return Json.map("watching",watching);
  }
  public int receive(Map<String,Object> body) {
    if(notifications.sharedInbox()!=null) return ((Number)notifications.sharedInbox().call("workflow-event",body)).intValue();
    UUID event,workflow;
    Instant created;
    try {
      String uuid="[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
      if(!Json.text(body.get("eventId")).matches(uuid) || !Json.text(body.get("workflowId")).matches(uuid)) throw new IllegalArgumentException();
      event=UUID.fromString(Json.text(body.get("eventId"))); workflow=UUID.fromString(Json.text(body.get("workflowId")));
      created=Instant.parse(Json.text(body.get("createdAt")));
      if(created.isAfter(Instant.now().plusSeconds(60))) throw new IllegalArgumentException();
    } catch(Exception e) { throw ApiException.bad("Invalid workflow review notification"); }
    String name=Notifications.bounded(body.get("workflowName"),"workflowName",200);
    if(!(body.get("draftVersion") instanceof Number version) || version.longValue()<1 || version.longValue()>Integer.MAX_VALUE
        || !(body.get("reviewRevision") instanceof Number revision) || revision.longValue()<1) throw ApiException.bad("Invalid workflow review version");
    notifications.ready();
    String title=NotificationController.clip("Workflow needs review: "+name,120);
    String preview="Draft "+body.get("draftVersion")+" has dependency updates. Open the workflow to review them.";
    return db.transaction("notifications",false,q -> {
      if(q.update("insert into workbench_workflow_review_receipts(event_id) values($1) on conflict do nothing",event)==0) return 0;
      return q.update("""
          insert into workbench_notifications(id,recipient_key,source,event_type,event_id,title,preview,target_path)
          select gen_random_uuid(),recipient_key,'admin-workflows','workflow-review',$1,$2,$3,$4
          from workbench_workflow_watches where workflow_id=$5 and created_at<=$6
          on conflict(source,event_type,event_id,recipient_key) do nothing
          """,event.toString(),title,preview,"/workflow/workflows/"+workflow+"/edit",workflow,created.toString());
    });
  }

  public int receiveSubmission(Map<String, Object> body) {
    UUID event = submissionId(body.get("eventId"), "eventId");
    UUID definition = submissionId(body.get("definitionId"), "definitionId");
    submissionId(body.get("draftId"), "draftId");
    Object kind = body.get("kind");
    boolean workflow = "WORKFLOW".equals(kind);
    if (!workflow && !"DECISION".equals(kind)) throw ApiException.bad("Invalid kind");
    if (!(body.get("definitionName") instanceof String name) || name.isBlank()
        || name.length() > 200 || UNSAFE_NAME.matcher(name).find())
      throw ApiException.bad("Invalid definitionName");
    Object revisionValue = body.get("revision");
    if (!(revisionValue instanceof Integer || revisionValue instanceof Long)
        || ((Number) revisionValue).longValue() < 1)
      throw ApiException.bad("Invalid revision");
    long revision = ((Number) revisionValue).longValue();
    if (!(body.get("createdAt") instanceof String createdAt)) throw ApiException.bad("Invalid createdAt");
    Instant created;
    try { created = Instant.parse(createdAt); }
    catch (DateTimeParseException invalid) { throw ApiException.bad("Invalid createdAt"); }
    if (created.isAfter(Instant.now().plusSeconds(60))) throw ApiException.bad("Invalid createdAt");
    if (!(body.get("excludedActors") instanceof List<?> actors) || actors.size() > 100)
      throw ApiException.bad("Invalid excludedActors");
    List<String> excluded = new ArrayList<>(actors.size());
    for (Object actor : actors) {
      if (!(actor instanceof String id) || id.isBlank() || id.indexOf('\0') >= 0
          || id.codePointCount(0, id.length()) > 120)
        throw ApiException.bad("Invalid excludedActors");
      excluded.add(id);
    }

    List<String> recipients = rbac.publisherRecipients(
        workflow ? Notifications.WORKFLOW_PUBLISHER : Notifications.DECISION_PUBLISHER, excluded);
    if (recipients.isEmpty()) throw new ApiException(503, "Workflow submission temporarily unavailable");
    InboxServiceClient shared = notifications.sharedInbox();
    if (shared != null) {
      try {
        return ((Number) shared.call("workflow-submission",
            Json.map("eventId", event.toString(), "kind", kind, "definitionId", definition.toString(),
                "definitionName", name, "revision", revision, "createdAt", created.toString(),
                "recipients", recipients))).intValue();
      } catch (ApiException failure) {
        if (failure.status != 404) throw failure;
        throw new ApiException(503, "Inbox could not accept the workflow submission");
      }
    }
    notifications.ready();
    String type = workflow ? "workflow-submission" : "decision-submission";
    String title = (workflow ? "Workflow" : "Decision table") + " awaiting publication: " + name;
    String preview = "Revision R" + revision + " was submitted for publication. Open it to review.";
    String target = "/workflow/" + (workflow ? "workflows/" : "decisions/") + definition + "/edit";
    int createdCount = db.transaction("notifications", false, q -> {
      if (q.update("insert into workbench_workflow_submission_receipts(event_id) values($1) on conflict do nothing", event) == 0)
        return 0;
      return q.update("""
          insert into workbench_notifications(id,recipient_key,source,event_type,event_id,title,preview,target_path)
          select gen_random_uuid(),recipient_key,'admin-workflows',$2,$1,left($3,120),$4,$5
          from unnest($6::text[]) as recipients(recipient_key)
          on conflict(source,event_type,event_id,recipient_key) do nothing
          """, event.toString(), type, title, preview, target, recipients);
    });
    if (createdCount > 0) recipients.forEach(notifications::changed);
    return createdCount;
  }

  private static UUID submissionId(Object value, String field) {
    if (value instanceof String id) {
      try {
        UUID parsed = UUID.fromString(id);
        if (parsed.toString().equalsIgnoreCase(id)) return parsed;
      } catch (IllegalArgumentException ignored) { }
    }
    throw ApiException.bad("Invalid " + field);
  }
}
