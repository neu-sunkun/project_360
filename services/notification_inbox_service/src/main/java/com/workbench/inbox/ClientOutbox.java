package com.workbench.inbox;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sharedservices owns durable client intake, including the migrated gateway backlog. */
@Component
public class ClientOutbox {
  final JdbcClient jdbc;
  final TransactionTemplate tx;
  final InboxService inbox;
  public ClientOutbox(JdbcClient jdbc, TransactionTemplate tx, InboxService inbox) {
    this.jdbc=jdbc;this.tx=tx;this.inbox=inbox;
  }
  static String hash(Object value) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
        .digest(Json.encode(value).getBytes(StandardCharsets.UTF_8))); }
    catch(Exception invalid) { throw new IllegalStateException("Cannot hash event"); }
  }
  public int enqueue(Map<String,Object> body) {
    var n=inbox.validateClient(body);
    String id=hash(List.of(n.get("source"),n.get("eventType"),n.get("eventId"),n.get("recipientKey")));
    String digest=hash(new TreeMap<>(n));
    var safe=new LinkedHashMap<>(n);String owner=Json.text(safe.remove("recipientKey"));int colon=owner.indexOf(':');
    safe.put("recipient",Json.map("provider",owner.substring(0,colon),"oid",owner.substring(colon+1)));
    String payload=Json.encode(Json.map("version",1,"kind","client","body",safe));
    return tx.execute(status->{
      int added=jdbc.sql("insert into workbench_inbox_outbox(id,request_hash,payload) values(:id,:hash,cast(:payload as jsonb)) on conflict do nothing")
          .param("id",id).param("hash",digest).param("payload",payload).update();
      String existing=jdbc.sql("select request_hash from workbench_inbox_outbox where id=:id").param("id",id).query(String.class).single();
      if(!digest.equals(existing)) throw new InboxException(409,"Inbox event identity was reused with different content");
      return added;
    });
  }
  @Scheduled(fixedDelay=1000,initialDelay=5000)
  public void dispatch() {
    try {
      for(int i=0;i<20;i++) {
        String token=UUID.randomUUID().toString();
        var rows=jdbc.sql("""
          with candidate as (select id from workbench_inbox_outbox
            where published_at is null and next_attempt_at<=now()
              and (lease_until is null or lease_until<now())
            order by created_at,id for update skip locked limit 1)
          update workbench_inbox_outbox o set lease_token=cast(:token as uuid),
            lease_until=now()+interval '2 minutes',attempts=attempts+1
          from candidate where o.id=candidate.id returning o.id,o.payload,o.attempts
          """).param("token",token).query().listOfRows();
        if(rows.isEmpty())return;
        var row=rows.getFirst();
        try {
          var envelope=Json.object(Json.decode(row.get("payload").toString()));
          if(!"client".equals(envelope.get("kind")))throw InboxException.bad("Unsupported queued event");
          inbox.client(Json.object(envelope.get("body")));
          jdbc.sql("update workbench_inbox_outbox set published_at=now(),payload=null,lease_token=null,lease_until=null where id=:id and lease_token=cast(:token as uuid)")
              .param("id",row.get("id")).param("token",token).update();
        } catch(Exception unavailable) {
          int attempt=((Number)row.get("attempts")).intValue();
          jdbc.sql("update workbench_inbox_outbox set lease_token=null,lease_until=null,next_attempt_at=now()+(:delay * interval '1 second') where id=:id and lease_token=cast(:token as uuid)")
              .param("id",row.get("id")).param("token",token).param("delay",Math.min(300,1<<Math.min(attempt,8))).update();
        }
      }
    } catch(Exception unavailable) {
      org.slf4j.LoggerFactory.getLogger(getClass()).warn("Shared inbox outbox pending retry");
    }
  }
}
