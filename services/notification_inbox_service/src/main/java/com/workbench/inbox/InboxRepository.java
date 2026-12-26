package com.workbench.inbox;

import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class InboxRepository {
  final JdbcClient jdbc;
  final TransactionTemplate tx;
  static final String COLUMNS = "id,source,event_type,title,preview,target_path,created_at,read_at";
  private static final String VISIBILITY = """
      recipient_key=:owner
        and (event_type<>'workflow-review' or :review)
        and (event_type<>'workflow-submission' or :publishWorkflows)
        and (event_type<>'decision-submission' or :publishDecisions)
      """;
  public InboxRepository(JdbcClient jdbc, TransactionTemplate tx) { this.jdbc = jdbc; this.tx = tx; }

  Map<String, Object> bindings(Map<String, Object> n) {
    var args = new HashMap<>(n); args.put("id", UUID.randomUUID()); return args;
  }
  int insert(Map<String, Object> n) {
    return jdbc.sql("""
        insert into workbench_notifications(id,recipient_key,source,event_type,event_id,title,preview,target_path)
        values(:id,:recipientKey,:source,:eventType,:eventId,:title,:preview,:targetPath)
        on conflict(source,event_type,event_id,recipient_key) do nothing
        """).params(bindings(n)).update();
  }
  public Map<String, Object> publish(Map<String, Object> n) {
    return tx.execute(status -> {
      int receipt = jdbc.sql("insert into workbench_client_notification_receipts(source,event_type,event_id,recipient_key)"
          + " values(:source,:eventType,:eventId,:recipientKey) on conflict do nothing").params(n).update();
      int created = receipt == 0 ? 0 : insert(n);
      var rows = jdbc.sql("select " + COLUMNS + " from workbench_notifications where source=:source and"
          + " event_type=:eventType and event_id=:eventId and recipient_key=:recipientKey")
          .params(n).query().listOfRows();
      // A dismissed duplicate can have a receipt without a visible row.
      return Json.map("notification", rows.isEmpty() ? null : view(rows.getFirst()), "created", created > 0);
    });
  }
  public int client(Map<String, Object> n) {
    return tx.execute(status -> {
      int created = jdbc.sql("insert into workbench_client_notification_receipts(source,event_type,event_id,recipient_key)"
          + " values(:source,:eventType,:eventId,:recipientKey) on conflict do nothing").params(n).update();
      return created == 0 ? 0 : insert(n);
    });
  }
  public int batch(List<Map<String, Object>> items) {
    // One set-based statement preserves receipt atomicity and bumps each owner's revision once per batch.
    var unique=new LinkedHashMap<List<Object>,Map<String,Object>>();
    for (var n : items) unique.putIfAbsent(List.of(n.get("eventId"),n.get("recipientKey")),bindings(n));
    return tx.execute(status -> jdbc.sql("""
        with candidates as (
          select cast(n->>'id' as uuid) id,n->>'recipientKey' recipient_key,n->>'source' source,
            n->>'eventType' event_type,n->>'eventId' event_id,n->>'title' title,n->>'preview' preview,
            n->>'targetPath' target_path from jsonb_array_elements(cast(:items as jsonb)) n
        ), receipts as (
          insert into workbench_case_notification_receipts(event_id,recipient_key)
            select event_id,recipient_key from candidates order by recipient_key,event_id
            on conflict do nothing returning event_id,recipient_key
        )
        insert into workbench_notifications(id,recipient_key,source,event_type,event_id,title,preview,target_path)
          select n.id,n.recipient_key,n.source,n.event_type,n.event_id,n.title,n.preview,n.target_path
          from candidates n join receipts r using(event_id,recipient_key)
          order by n.recipient_key,n.event_id on conflict(source,event_type,event_id,recipient_key) do nothing
        """).param("items",Json.encode(unique.values())).update());
  }
  public Object summary(Map<String,?> scope) {
    int count = jdbc.sql("select count(*) from workbench_notifications where read_at is null and " + VISIBILITY)
        .params(scope)
        .query(Integer.class).single();
    return Json.map("unreadCount", count, "items", list(scope, 8, 0));
  }
  public Object list(Map<String,?> scope, int limit, int offset) {
    return jdbc.sql("select " + COLUMNS + " from workbench_notifications where " + VISIBILITY
        + " order by created_at desc,id desc limit :limit offset :offset")
        .params(scope).param("limit", limit).param("offset", offset)
        .query().listOfRows().stream().map(InboxRepository::view).toList();
  }
  public int clear(Map<String,?> scope) {
    return jdbc.sql("delete from workbench_notifications where " + VISIBILITY).params(scope).update();
  }
  public int markAll(Map<String,?> scope) {
    return jdbc.sql("update workbench_notifications set read_at=now() where read_at is null and " + VISIBILITY)
        .params(scope).update();
  }
  public Object mark(Map<String,?> scope, UUID id) {
    var rows = jdbc.sql("update workbench_notifications set read_at=coalesce(read_at,now()) where id=:id and "
        + VISIBILITY + " returning " + COLUMNS)
        .params(scope).param("id", id).query().listOfRows();
    return rows.isEmpty() ? null : view(rows.getFirst());
  }
  public boolean watching(String owner, UUID workflow) {
    return !jdbc.sql("select 1 from workbench_workflow_watches where workflow_id=:workflow and recipient_key=:owner")
        .param("workflow", workflow).param("owner", owner).query().listOfRows().isEmpty();
  }
  public void watch(String owner, UUID workflow, boolean watching) {
    jdbc.sql(watching ? "insert into workbench_workflow_watches(workflow_id,recipient_key) values(:workflow,:owner) on conflict do nothing"
        : "delete from workbench_workflow_watches where workflow_id=:workflow and recipient_key=:owner")
        .param("workflow", workflow).param("owner", owner).update();
  }
  public List<String> workflow(UUID event, UUID workflow, String created, String title, String preview) {
    return tx.execute(status -> {
      if (jdbc.sql("insert into workbench_workflow_review_receipts(event_id) values(:event) on conflict do nothing")
          .param("event", event).update() == 0) return List.of();
      return jdbc.sql("""
          insert into workbench_notifications(id,recipient_key,source,event_type,event_id,title,preview,target_path)
          select gen_random_uuid(),recipient_key,'admin-workflows','workflow-review',:event,:title,:preview,:path
          from workbench_workflow_watches where workflow_id=:workflow and created_at<=cast(:created as timestamptz)
          on conflict(source,event_type,event_id,recipient_key) do nothing returning recipient_key
          """).param("event", event.toString()).param("title", title).param("preview", preview)
          .param("path", "/workflow/workflows/" + workflow + "/edit").param("workflow", workflow)
          .param("created", created).query(String.class).list();
    });
  }
  public int workflowSubmission(UUID event, String type, String title, String preview, String path, Instant created,
      List<String> recipients) {
    return jdbc.sql("""
        with receipts as (
          insert into workbench_client_notification_receipts(source,event_type,event_id,recipient_key)
            select distinct 'admin-workflows',:type,:event,recipient_key
            from jsonb_array_elements_text(cast(:recipients as jsonb)) as recipients(recipient_key)
            order by recipient_key on conflict do nothing returning recipient_key,source,event_type,event_id
        )
        insert into workbench_notifications(id,recipient_key,source,event_type,event_id,title,preview,target_path,created_at)
          select gen_random_uuid(),recipient_key,source,event_type,event_id,:title,:preview,:path,cast(:created as timestamptz)
          from receipts order by recipient_key on conflict(source,event_type,event_id,recipient_key) do nothing
        """).param("event", event.toString()).param("type", type).param("title", title).param("preview", preview)
        .param("path", path).param("created", created.toString()).param("recipients", Json.encode(recipients)).update();
  }
  public Map<String,Object> revisions(Object requested) {
    if (!(requested instanceof List<?> owners) || owners.isEmpty() || owners.size()>200)
      throw InboxException.bad("Expected 1 to 200 inbox owners");
    var unique=owners.stream().map(InboxService::owner).distinct().toList();
    var result=new LinkedHashMap<String,Object>();
    unique.forEach(owner -> result.put(owner,0L));
    jdbc.sql("select owner_key,revision from workbench_inbox_owner_state where owner_key in (:owners)")
        .param("owners",unique).query().listOfRows()
        .forEach(row -> result.put(Json.text(row.get("owner_key")),row.get("revision")));
    return Map.of("revisions",result);
  }
  public void revisionsReady() {
    jdbc.sql("select revision from workbench_inbox_owner_state limit 1").query().listOfRows();
    int triggers=jdbc.sql("""
        select count(*) from pg_trigger where tgrelid='workbench_notifications'::regclass
          and tgname in ('inbox_revision_insert','inbox_revision_update','inbox_revision_delete')
          and tgenabled in ('O','A') and tgfoid=to_regprocedure('workbench_inbox_track_changes()')
        """).query(Integer.class).single();
    if (triggers!=3) throw new IllegalStateException("Inbox revision migration required");
  }
  public boolean ready() {
    jdbc.sql("select 1 from workbench_notifications limit 1").query().listOfRows();
    revisionsReady(); return true;
  }
  static Object instant(Object value) {
    return value instanceof java.sql.Timestamp time ? time.toInstant().toString()
        : value instanceof java.time.OffsetDateTime time ? time.toInstant().toString() : value;
  }
  static Map<String, Object> view(Map<String, Object> row) {
    return Json.map("id", row.get("id"), "source", row.get("source"), "eventType", row.get("event_type"),
        "title", row.get("title"), "preview", row.get("preview"), "targetPath", row.get("target_path"),
        "createdAt", instant(row.get("created_at")), "readAt", instant(row.get("read_at")));
  }
}
