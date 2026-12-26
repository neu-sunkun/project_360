package com.uobkh.workflowplatform.live;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class WorkflowChangeDispatcher {
    final JdbcTemplate db;final WorkflowBroker broker;final WorkflowChanges changes;final Clock clock;final TransactionTemplate tx;
    public WorkflowChangeDispatcher(JdbcTemplate db,WorkflowBroker broker,WorkflowChanges changes,Clock clock,TransactionTemplate tx){this.db=db;this.broker=broker;this.changes=changes;this.clock=clock;this.tx=tx;}
    @Scheduled(fixedDelayString="${workflow.live.fallback-ms:60000}")public synchronized void tick(){
        if(!broker.enabled())return;
        try{
            broker.connect();
            for(int i=0;i<100;i++){
                UUID token=UUID.randomUUID();Instant now=clock.instant();
                var rows=tx.execute(status->{
                    var selected=db.queryForList("SELECT id,event_type,process_id,actor_id,resource_id,attempts FROM application.workflow_change_outbox WHERE delivered=FALSE AND available_at<=? AND (locked_until IS NULL OR locked_until<?) ORDER BY created_at,id LIMIT 1 FOR UPDATE SKIP LOCKED",Timestamp.from(now),Timestamp.from(now));
                    if(!selected.isEmpty())db.update("UPDATE application.workflow_change_outbox SET lease_token=?,locked_until=?,attempts=attempts+1 WHERE id=?",token,Timestamp.from(now.plusSeconds(30)),selected.getFirst().get("id"));
                    return selected;
                });
                if(rows==null||rows.isEmpty())return;
                var row=rows.getFirst();UUID id=(UUID)row.get("id");
                try{
                    broker.publish(changes.envelope(id,(String)row.get("event_type"),(String)row.get("process_id"),(String)row.get("actor_id"),(String)row.get("resource_id")));
                    db.update("UPDATE application.workflow_change_outbox SET delivered=TRUE,lease_token=NULL,locked_until=NULL WHERE id=? AND lease_token=?",id,token);
                }catch(Exception unavailable){
                    int delay=Math.min(300,1<<Math.min(8,((Number)row.get("attempts")).intValue()+1));
                    db.update("UPDATE application.workflow_change_outbox SET available_at=?,lease_token=NULL,locked_until=NULL WHERE id=? AND lease_token=?",Timestamp.from(now.plusSeconds(delay)),id,token);return;
                }
            }
        }catch(Exception unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Workflow event transport unavailable; durable changes retained");}
    }
    @Scheduled(fixedDelay=3600000)public void cleanup(){
        if(broker.enabled())db.update("DELETE FROM application.workflow_change_outbox WHERE id IN (SELECT id FROM application.workflow_change_outbox WHERE delivered=TRUE AND created_at<? ORDER BY created_at LIMIT 500)",Timestamp.from(clock.instant().minus(Duration.ofDays(1))));
    }
}
