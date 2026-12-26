package com.uobkh.caseapi.live;

import com.uobkh.caseapi.access.CaseAccess;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Database-owned revisions are also durable notification intents; no business payloads. */
@Component
public class CaseChangeStore {
    public record Wake() {}
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    public CaseChangeStore(JdbcTemplate db, TransactionTemplate tx, Clock clock, ApplicationEventPublisher events) {
        this.db=db; this.tx=tx; this.clock=clock; this.events=events;
    }
    /** Called in the same transaction as case history/status, or completion of durable task-change work. */
    public void record(long caseId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Case revision requires the case transaction");
        db.update("""
            INSERT INTO case_live_revision(case_id,revision) VALUES (?,1)
            ON CONFLICT(case_id) DO UPDATE SET revision=case_live_revision.revision+1
            """,caseId);
        events.publishEvent(new Wake());
    }
    /** Acknowledging RabbitMQ is safe only after this committed durable handoff. */
    public void accept(UUID eventId,long caseId) {
        tx.executeWithoutResult(status->{
            var now=Timestamp.from(clock.instant());
            db.update("""
                INSERT INTO case_live_work(event_id,case_id,created_at,available_at) VALUES (?,?,?,?)
                ON CONFLICT(event_id) DO NOTHING
                """,eventId,caseId,now,now);
            events.publishEvent(new Wake());
        });
    }
    /** Internal only: sum cannot hide out-of-order commits of independently increasing case counters. */
    public String watermark() {
        return db.queryForObject("SELECT COALESCE(sum(revision),0)::text FROM case_live_revision",String.class);
    }
    /** Filter by CURRENT authorization before hashing. Never expose a global counter. */
    public String revision(CaseAccess.Scope scope) {
        if (scope==null || scope.actor()==null || scope.actor().isBlank())
            throw new IllegalStateException("Verified case scope required");
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            digest.update((scope.actor()+":"+scope.all()+"\n").getBytes(StandardCharsets.UTF_8));
            if(!scope.requestTypes().isEmpty())
                digest.update((new java.util.TreeMap<>(scope.requestTypes())+"\n").getBytes(StandardCharsets.UTF_8));
            var arguments=new ArrayList<Object>();
            String filter=" WHERE "+CaseAccess.predicate(scope,arguments);
            db.query("SELECT c.id,COALESCE(r.revision,0) revision FROM business_case c LEFT JOIN case_live_revision r ON r.case_id=c.id"
                    +filter+" ORDER BY c.id",(RowCallbackHandler)row->digest.update(
                    (row.getLong("id")+":"+row.getLong("revision")+"\n").getBytes(StandardCharsets.UTF_8)),arguments.toArray());
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException impossible) {throw new IllegalStateException(impossible);}
    }
}
