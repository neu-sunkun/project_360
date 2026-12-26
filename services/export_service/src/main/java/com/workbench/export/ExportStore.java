package com.workbench.export;

import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ExportStore {
  final Database db;
  private volatile boolean ready;

  public ExportStore(Database db) {
    this.db = db;
  }

  synchronized void ready() {
    if (ready) return;
    for (Object sql : Json.array(Resources.json("sql/export-schema.json")))
      db.update("exports", Json.text(sql));
    ready = true;
  }

  public Map<String, Object> enqueue(User user, String report, Map<String, Object> spec) {
    return enqueue(user, report, 1, spec);
  }

  public Map<String, Object> enqueue(
      User user, String report, int version, Map<String, Object> spec) {
    ready();
    return db.transaction(
        "exports",
        false,
        q -> {
          q.query("select pg_advisory_xact_lock(hashtext($1))", "export:" + user.ownerKey());
          long active =
              ((Number)
                      q.query(
                              "select count(*) as total from export_jobs where owner_key=$1 and"
                                  + " status in ('queued','running')",
                              user.ownerKey())
                          .getFirst()
                          .get("total"))
                  .longValue();
          if (active >= 3) throw new ApiException(429, "Maximum of three active exports per user");
          return q.query(
                  "insert into"
                      + " export_jobs(id,owner_key,report_key,report_version,spec,principal,status)"
                      + " values ($1,$2,$3,$4,$5::jsonb,$6::jsonb,'queued') returning *",
                  UUID.randomUUID().toString(),
                  user.ownerKey(),
                  report,
                  version,
                  Json.encode(spec),
                  Json.encode(
                      Json.map(
                          "provider", user.provider(), "oid", user.oid(), "roles", user.roles())))
              .getFirst();
        });
  }

  public List<Map<String, Object>> list(User user) {
    ready();
    return db.query(
        "exports",
        "select * from export_jobs where owner_key=$1 and expires_at>now() order by created_at desc"
            + " limit 50",
        user.ownerKey());
  }

  public Map<String, Object> get(User user, String id) {
    ready();
    List<Map<String, Object>> rows =
        db.query(
            "exports",
            "select * from export_jobs where id=$1 and owner_key=$2 and expires_at>now()",
            id,
            user.ownerKey());
    return rows.isEmpty() ? null : rows.getFirst();
  }

  public Map<String, Object> cancel(User user, String id) {
    ready();
    List<Map<String, Object>> rows =
        db.query(
            "exports",
            "update export_jobs set status='failed',error_message='Cancelled by"
                + " user',completed_at=now(),expires_at=now()+interval '24"
                + " hours',lease_token=null,lease_until=null where id=$1 and owner_key=$2 and"
                + " status in ('queued','running') returning *",
            id,
            user.ownerKey());
    if (!rows.isEmpty()) return rows.getFirst();
    Map<String, Object> job = get(user, id);
    if (job == null) throw new ApiException(404, "Export not found");
    if (!"Cancelled by user".equals(job.get("error_message")))
      throw new ApiException(409, "Only queued or running exports can be cancelled");
    return job;
  }

  public Map<String, Object> claim() {
    ready();
    List<Map<String, Object>> rows =
        db.query(
            "exports",
            "with candidate as (select id from export_jobs where expires_at>now() and"
                + " (status='queued' or (status='running' and lease_until<now())) order by"
                + " created_at for update skip locked limit 1) update export_jobs j set"
                + " status='running',started_at=coalesce(j.started_at,now()),lease_token=$1,lease_until=now()+interval"
                + " '2 minutes',estimated_row_count=null,processed_row_count=0,progress_started_at=null"
                + " from candidate where j.id=candidate.id returning j.*",
            UUID.randomUUID().toString());
    return rows.isEmpty() ? null : rows.getFirst();
  }

  public boolean heartbeat(Object id, Object token) {
    return db.update(
            "exports",
            "update export_jobs set lease_until=now()+interval '2 minutes' where id=$1 and"
                + " lease_token=$2 and status='running'",
            id,
            token)
        == 1;
  }

  public boolean estimate(Object id, Object token, Long count) {
    return db.update(
            "exports",
            "update export_jobs set estimated_row_count=$3,progress_started_at=now() where id=$1"
                + " and lease_token=$2 and status='running'",
            id,
            token,
            count)
        == 1;
  }

  public boolean progress(Object id, Object token, long count) {
    return db.update(
            "exports",
            "update export_jobs set processed_row_count=greatest(processed_row_count,$3) where"
                + " id=$1 and lease_token=$2 and status='running'",
            id,
            token,
            count)
        == 1;
  }

  public boolean complete(Object id, Object token, String filename, long rows, long bytes) {
    return db.update(
            "exports",
            "update export_jobs set"
                + " status='completed',file_name=$3,row_count=$4::integer,processed_row_count=$4::integer,byte_count=$5,completed_at=now(),expires_at=now()+interval"
                + " '1 hour',lease_until=null,lease_token=null,notification_pending=(report_key in ('master-search','cdb-history'))"
                + " where id=$1 and lease_token=$2 and status='running'",
            id,
            token,
            filename,
            rows,
            bytes)
        == 1;
  }

  public void fail(Object id, Object token, String message) {
    db.update(
        "exports",
        "update export_jobs set"
            + " status='failed',error_message=$3,completed_at=now(),expires_at=now()+interval '24"
            + " hours',lease_until=null,lease_token=null where id=$1 and lease_token=$2 and"
            + " status='running'",
        id,
        token,
        message);
  }

  public List<Map<String, Object>> pending() {
    return db.query(
        "exports",
        "select id,principal,row_count,report_key,spec from export_jobs where status='completed'"
            + " and report_key in ('master-search','pdpa-audit','cdb-history') and notification_pending=true"
            + " and (report_key<>'cdb-history' or expires_at>now())"
            + " order by completed_at,id limit 20");
  }

  public void delivered(Object id) {
    db.update(
        "exports",
        "update export_jobs set notification_pending=false where id=$1 and status='completed'",
        id);
  }

  public void downloaded(User user, String id) {
    db.update(
        "exports",
        "update export_jobs set notification_pending=true,download_completed_at=now()"
            + " where id=$1 and owner_key=$2 and report_key='pdpa-audit' and status='completed'"
            + " and download_completed_at is null",
        id,
        user.ownerKey());
  }

  public List<Map<String, Object>> expired() {
    ready();
    return db.query(
        "exports",
        "select id,file_name from export_jobs where expires_at<=now() and (status in"
            + " ('completed','failed','queued') or (status='running' and lease_until<now()))");
  }

  public void remove(Object id) {
    db.update(
        "exports",
        "delete from export_jobs where id=$1 and expires_at<=now() and (status in"
            + " ('completed','failed','queued') or (status='running' and lease_until<now()))",
        id);
  }

  public static Map<String, Object> publicJob(Map<String, Object> job) {
    return Json.map(
        "format",Json.text(job.get("file_name")).endsWith(".xlsx")?"xlsx":"csv",
        "id",
        job.get("id"),
        "reportType",
        job.get("report_key"),
        "status",
        job.get("status"),
        "rowCount",
        job.get("row_count"),
        "byteCount",
        job.get("byte_count"),
        "estimatedRows",
        job.get("estimated_row_count"),
        "processedRows",
        job.getOrDefault("processed_row_count", 0),
        "progressStartedAt",
        job.get("progress_started_at"),
        "error",
        job.get("error_message"),
        "createdAt",
        job.get("created_at"),
        "startedAt",
        job.get("started_at"),
        "completedAt",
        job.get("completed_at"),
        "expiresAt",
        job.get("expires_at"),
        "downloadUrl",
        "completed".equals(job.get("status"))
            ? "/api/exports/" + job.get("id") + "/download"
            : null);
  }
}
