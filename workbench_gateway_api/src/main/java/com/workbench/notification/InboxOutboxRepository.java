package com.workbench.notification;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("'${INBOX_SERVICE_URL:}'.isEmpty()")
public class InboxOutboxRepository {
  final Database db;

  public InboxOutboxRepository(Database db) { this.db = db; }

  int enqueue(String id, String hash, Map<String, Object> envelope) {
    return db.transaction("notifications", false, q -> {
      var existing = q.query("select request_hash from workbench_inbox_outbox where id=$1", id);
      if (!existing.isEmpty()) {
        if (!hash.equals(existing.getFirst().get("request_hash")))
          throw new ApiException(409, "Inbox event identity was reused with different content");
        return 0;
      }
      int inserted = q.update("insert into workbench_inbox_outbox(id,request_hash,payload)"
          + " values($1,$2,$3::jsonb) on conflict do nothing", id, hash, Json.encode(envelope));
      // A concurrent publisher may have inserted between the read and insert.
      if (inserted == 0 && !hash.equals(q.query(
          "select request_hash from workbench_inbox_outbox where id=$1", id)
          .getFirst().get("request_hash")))
        throw new ApiException(409, "Inbox event identity was reused with different content");
      return inserted;
    });
  }

  Map<String, Object> claim(String token) {
    var rows = db.query("notifications", """
        with candidate as (
          select id from workbench_inbox_outbox
          where published_at is null and next_attempt_at<=now()
            and (lease_until is null or lease_until<now())
          order by created_at,id for update skip locked limit 1
        ) update workbench_inbox_outbox o
          set lease_token=$1,lease_until=now()+interval '2 minutes',attempts=attempts+1
          from candidate where o.id=candidate.id returning o.id,o.payload,o.attempts
        """, token);
    return rows.isEmpty() ? null : rows.getFirst();
  }

  void published(Object id, String token) {
    db.update("notifications", "update workbench_inbox_outbox set published_at=now(),payload=null,"
        + " lease_token=null,lease_until=null where id=$1 and lease_token=$2", id, token);
  }

  void retry(Object id, String token, int attempt) {
    db.update("notifications", "update workbench_inbox_outbox set lease_token=null,lease_until=null,"
        + " next_attempt_at=now()+($3 * interval '1 second') where id=$1 and lease_token=$2",
        id, token, Math.min(300, 1 << Math.min(attempt, 8)));
  }
}
