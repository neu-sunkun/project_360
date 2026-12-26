package com.uobkh.caseapi.live;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;

/** Case-owned durable creator results. Capture precedes history insertion in the SAME transaction. */
@Component
public class CaseResultNotifications {
    private static final Set<String> RESULTS=Set.of("APPROVED","REJECTED","COMPLETED","CANCELLED");
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final CaseResultPublisher publisher;
    private final ApplicationEventPublisher events;
    public CaseResultNotifications(JdbcTemplate db,TransactionTemplate tx,Clock clock,
                                   CaseResultPublisher publisher,ApplicationEventPublisher events) {
        this.db=db;this.tx=tx;this.clock=clock;this.publisher=publisher;this.events=events;
    }
    public void capture(long caseId,String status) {
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Case result requires the case transaction");
        if(!RESULTS.contains(status))return;
        var owner=db.queryForMap("SELECT case_number,created_by FROM business_case WHERE id=? FOR UPDATE",caseId);
        // A case a service opened (service:pif-service) has no user to notify in the Workbench inbox.
        if(String.valueOf(owner.get("created_by")).startsWith("service:"))return;
        var previous=db.queryForList("SELECT status FROM case_status_history WHERE case_id=? ORDER BY id DESC LIMIT 1",String.class,caseId);
        if(!previous.isEmpty()&&status.equals(previous.getFirst()))return;
        var now=Timestamp.from(clock.instant());
        db.update("""
            INSERT INTO case_creator_result_outbox(event_id,case_id,case_number,creator_id,status,created_at,available_at)
            VALUES(?,?,?,?,?,?,?)
            """,UUID.randomUUID(),caseId,owner.get("case_number"),owner.get("created_by"),status,now,now);
        events.publishEvent(new CaseChangeStore.Wake());
    }
    /** Existing startup/post-commit/60s Case recovery lane calls this; no new timer or executor. */
    public void dispatch() {
        for(int i=0;i<10&&!Thread.currentThread().isInterrupted();i++) {
            UUID token=UUID.randomUUID();Instant now=clock.instant();
            var rows=tx.execute(transaction->{
                var selected=db.queryForList("""
                    SELECT * FROM case_creator_result_outbox result WHERE delivered_at IS NULL AND available_at<=?
                    AND (locked_until IS NULL OR locked_until<?)
                    AND NOT EXISTS (SELECT 1 FROM case_creator_result_outbox earlier WHERE earlier.case_id=result.case_id
                        AND earlier.delivered_at IS NULL AND earlier.event_order<result.event_order)
                    ORDER BY event_order LIMIT 1 FOR UPDATE SKIP LOCKED
                    """,Timestamp.from(now),Timestamp.from(now));
                if(!selected.isEmpty())db.update("UPDATE case_creator_result_outbox SET lease_token=?,locked_until=?,attempts=attempts+1 WHERE event_id=?",
                        token,Timestamp.from(now.plusSeconds(90)),selected.getFirst().get("event_id"));
                return selected;
            });
            if(rows==null||rows.isEmpty())return;
            var row=rows.getFirst();Object id=row.get("event_id");
            try {
                publisher.publish(Map.of("eventId",id.toString(),"caseId",row.get("case_id").toString(),
                        "caseNumber",row.get("case_number"),"creatorId",row.get("creator_id"),"status",row.get("status")));
                db.update("UPDATE case_creator_result_outbox SET delivered_at=?,lease_token=NULL,locked_until=NULL,last_error=NULL WHERE event_id=? AND lease_token=? AND delivered_at IS NULL",
                        Timestamp.from(clock.instant()),id,token);
            } catch(Exception unavailable) {
                if(unavailable instanceof InterruptedException)Thread.currentThread().interrupt();
                int delay=Math.min(300,1<<Math.min(8,((Number)row.get("attempts")).intValue()+1));
                db.update("UPDATE case_creator_result_outbox SET available_at=?,lease_token=NULL,locked_until=NULL,last_error='CASE_RESULT_DELIVERY_PENDING' WHERE event_id=? AND lease_token=? AND delivered_at IS NULL",
                        Timestamp.from(clock.instant().plusSeconds(delay)),id,token);
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Case creator result retained for retry for case {}",row.get("case_id"));
            }
        }
    }
}
