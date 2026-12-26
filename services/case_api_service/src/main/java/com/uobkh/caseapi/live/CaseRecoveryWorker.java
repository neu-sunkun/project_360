package com.uobkh.caseapi.live;

import com.uobkh.caseapi.casehandling.CaseService;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/** Leased, bounded recovery. Remote calls never run inside a database transaction. */
@Component
public class CaseRecoveryWorker {
    private final JdbcTemplate db; private final TransactionTemplate tx; private final Clock clock;
    private final ObjectProvider<CaseService> cases; private final CaseChangeStore changes;
    private final ObjectProvider<CaseLiveChanges> live;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private CaseResultNotifications creatorResults;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.caseapi.casehandling.CaseBrowseSnapshots browseSnapshots;
    private final ExecutorService executor=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("case-recovery").factory());
    private final AtomicInteger pending=new AtomicInteger();
    public CaseRecoveryWorker(JdbcTemplate db,TransactionTemplate tx,Clock clock,ObjectProvider<CaseService> cases,
                              CaseChangeStore changes,ObjectProvider<CaseLiveChanges> live) {
        this.db=db;this.tx=tx;this.clock=clock;this.cases=cases;this.changes=changes;this.live=live;
    }
    @EventListener(ApplicationReadyEvent.class) public void ready() {wake();}
    @TransactionalEventListener public void changed(CaseChangeStore.Wake ignored) {wake();}
    public void wake() {
        if(pending.getAndIncrement()!=0)return;
        try {executor.execute(()->{
            int observed=1;
            do {tick();observed=pending.addAndGet(-observed);} while(observed>0&&!Thread.currentThread().isInterrupted());
        });} catch(RejectedExecutionException stopped) {pending.set(0);}
    }
    @Scheduled(fixedDelay=60000) public synchronized void tick() {
        try {
            if(browseSnapshots!=null)browseSnapshots.cleanup();
            if(creatorResults!=null)creatorResults.dispatch();
            for(int i=0;i<25;i++) {
                UUID token=UUID.randomUUID();Instant now=clock.instant();
                var rows=tx.execute(status->{
                    var selected=db.queryForList("""
                        SELECT event_id,case_id,attempts FROM case_live_work WHERE processed_at IS NULL
                        AND available_at<=? AND (locked_until IS NULL OR locked_until<?)
                        ORDER BY created_at,event_id LIMIT 1 FOR UPDATE SKIP LOCKED
                        """,Timestamp.from(now),Timestamp.from(now));
                    if(!selected.isEmpty())db.update("UPDATE case_live_work SET lease_token=?,locked_until=?,attempts=attempts+1 WHERE event_id=?",
                        token,Timestamp.from(now.plusSeconds(90)),selected.getFirst().get("event_id"));
                    return selected;
                });
                if(rows==null||rows.isEmpty())break;
                var row=rows.getFirst();UUID id=(UUID)row.get("event_id");long caseId=((Number)row.get("case_id")).longValue();
                try {
                    cases.getObject().synchronizeWorkflow(caseId,"workflow-events");
                    tx.executeWithoutResult(status->{
                        int completed=db.update("UPDATE case_live_work SET processed_at=?,lease_token=NULL,locked_until=NULL WHERE event_id=? AND lease_token=? AND processed_at IS NULL",
                            Timestamp.from(clock.instant()),id,token);
                        if(completed==1)changes.record(caseId);
                    });
                } catch(Exception unavailable) {
                    int delay=Math.min(300,1<<Math.min(8,((Number)row.get("attempts")).intValue()+1));
                    db.update("UPDATE case_live_work SET available_at=?,lease_token=NULL,locked_until=NULL WHERE event_id=? AND lease_token=?",
                        Timestamp.from(clock.instant().plusSeconds(delay)),id,token);
                    org.slf4j.LoggerFactory.getLogger(getClass()).warn("Case projection retained for retry for case {}",caseId);
                }
            }
            var notifications=db.queryForList("SELECT case_id,revision FROM case_live_revision WHERE notified_revision<revision ORDER BY case_id LIMIT 100");
            if(!notifications.isEmpty()) {
                live.getObject().resync();
                for(var row:notifications)db.update("UPDATE case_live_revision SET notified_revision=GREATEST(notified_revision,?) WHERE case_id=?",
                    row.get("revision"),row.get("case_id"));
            }
        } catch(Exception unavailable) {org.slf4j.LoggerFactory.getLogger(getClass()).warn("Case recovery pending; scheduled retry retained");}
    }
    @Scheduled(fixedDelay=3600000) public void cleanup() {
        if(browseSnapshots!=null)browseSnapshots.cleanup();
        db.update("DELETE FROM case_live_work WHERE event_id IN (SELECT event_id FROM case_live_work WHERE processed_at<? ORDER BY processed_at LIMIT 500)",
            Timestamp.from(clock.instant().minus(Duration.ofDays(1))));
    }
    @jakarta.annotation.PreDestroy public void stop() {executor.shutdownNow();}
}
