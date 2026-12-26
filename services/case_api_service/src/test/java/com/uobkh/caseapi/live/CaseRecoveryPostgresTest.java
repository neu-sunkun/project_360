package com.uobkh.caseapi.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.access.CaseAccess;
import com.uobkh.caseapi.casehandling.*;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Run only against an explicitly supplied disposable fixture database. */
@EnabledIfEnvironmentVariable(named="RECOVERY_PROBE_DB_URL",matches=".*recovery_probe.*")
class CaseRecoveryPostgresTest {
    JdbcTemplate db;TransactionTemplate tx;CaseChangeStore changes;CaseService cases;CaseLiveChanges feed;
    final Instant now=Instant.parse("2026-10-23T00:00:00Z");long id,other;
    @BeforeEach void setup() {
        String url=System.getenv("RECOVERY_PROBE_DB_URL");
        var admin=new JdbcTemplate(new DriverManagerDataSource(url,"probe","fixture-only"));
        admin.execute("DROP SCHEMA IF EXISTS case_application CASCADE");
        Flyway.configure().dataSource(url,"probe","fixture-only").defaultSchema("case_application").schemas("case_application")
            .locations("classpath:db/migration").target("7").load().migrate();
        var source=new DriverManagerDataSource(url+"?currentSchema=case_application","probe","fixture-only");
        db=new JdbcTemplate(source);tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        long type=db.queryForObject("INSERT INTO request_type(code,name,workflow_definition_key,created_by,created_at,updated_by,updated_at) VALUES('FIXTURE','Fixture','fixture','fixture',?,'fixture',?) RETURNING id",Long.class,Timestamp.from(now),Timestamp.from(now));
        long scheme=db.queryForObject("INSERT INTO numbering_scheme(request_type_id,version_number,prefix,effective_from,created_by,created_at) VALUES(?,1,'FIX',DATE '2026-01-01','fixture',?) RETURNING id",Long.class,type,Timestamp.from(now));
        id=seed(type,scheme,"owner",1);other=seed(type,scheme,"other",2);
        Flyway.configure().dataSource(url,"probe","fixture-only").defaultSchema("case_application").schemas("case_application").locations("classpath:db/migration").load().migrate();
        changes=new CaseChangeStore(db,tx,Clock.fixed(now,ZoneOffset.UTC),mock(ApplicationEventPublisher.class));cases=mock(CaseService.class);feed=mock(CaseLiveChanges.class);
    }
    long seed(long type,long scheme,String owner,int suffix) {
        long result=db.queryForObject("INSERT INTO business_case(case_number,request_type_id,numbering_scheme_id,numbering_scheme_version,status,created_by,created_at,updated_at) VALUES(?,?,?,1,'IN_PROGRESS',?,?,?) RETURNING id",Long.class,"FIXTURE-"+suffix,type,scheme,owner,Timestamp.from(now),Timestamp.from(now));
        db.update("INSERT INTO case_workflow(case_id,workflow_definition_key,workflow_instance_id,workflow_status,updated_at) VALUES(?,'fixture',?,'RUNNING',?)",result,"fixture-"+suffix,Timestamp.from(now));return result;
    }
    @SuppressWarnings("unchecked") CaseRecoveryWorker worker(Instant time) {
        ObjectProvider<CaseService> provider=mock(ObjectProvider.class);when(provider.getObject()).thenReturn(cases);
        ObjectProvider<CaseLiveChanges> streams=mock(ObjectProvider.class);when(streams.getObject()).thenReturn(feed);
        return new CaseRecoveryWorker(db,tx,Clock.fixed(time,ZoneOffset.UTC),provider,changes,streams);
    }
    long count(String table) {return db.queryForObject("SELECT count(*) FROM "+table,Long.class);}
    @Test void migrationIsAdditiveAndLegacyCasesHaveStableScopedRevision() {
        assertThat(count("business_case")).isEqualTo(2);assertThat(count("case_workflow")).isEqualTo(2);
        assertThat(count("case_live_revision")).isZero();assertThat(count("case_live_work")).isZero();
        assertThat(changes.revision(new CaseAccess.Scope("owner",false,Set.of()))).hasSize(64);
        assertThat(db.queryForObject("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1",String.class)).isEqualTo("17");
    }
    @Test void committedCaseRecoveryAndNotificationIntentSurviveNewWorker() {
        tx.executeWithoutResult(status->{db.update("UPDATE business_case SET status='COMPLETED' WHERE id=?",id);changes.record(id);});
        assertThat(db.queryForObject("SELECT notified_revision FROM case_live_revision WHERE case_id=?",Long.class,id)).isZero();
        var restarted=worker(now);try {restarted.tick();}finally {restarted.stop();}
        verify(feed).resync();assertThat(db.queryForObject("SELECT revision=notified_revision FROM case_live_revision WHERE case_id=?",Boolean.class,id)).isTrue();
    }
    @Test void rollbackRemovesBothRecoveredStateAndNotificationIntent() {
        tx.executeWithoutResult(status->{db.update("UPDATE business_case SET status='COMPLETED' WHERE id=?",id);changes.record(id);status.setRollbackOnly();});
        assertThat(db.queryForObject("SELECT status FROM business_case WHERE id=?",String.class,id)).isEqualTo("IN_PROGRESS");assertThat(count("case_live_revision")).isZero();
    }
    @Test void duplicateEventsDoNotRepeatProjectionOrAdvanceRevision() {
        UUID event=UUID.randomUUID();changes.accept(event,id);changes.accept(event,id);
        var worker=worker(now);try {worker.tick();changes.accept(event,id);worker.tick();}finally {worker.stop();}
        verify(cases).synchronizeWorkflow(id,"workflow-events");assertThat(count("case_live_work")).isEqualTo(1);
        assertThat(db.queryForObject("SELECT revision FROM case_live_revision WHERE case_id=?",Long.class,id)).isEqualTo(1);
    }
    @Test void failedProjectionRemainsPendingAndSuccessfulRetryCreatesNotification() {
        changes.accept(UUID.randomUUID(),id);when(cases.synchronizeWorkflow(id,"workflow-events")).thenThrow(new IllegalStateException("fixture unavailable")).thenReturn(null);
        var first=worker(now);try {first.tick();}finally {first.stop();}
        assertThat(db.queryForObject("SELECT processed_at IS NULL FROM case_live_work",Boolean.class)).isTrue();assertThat(count("case_live_revision")).isZero();
        var recovered=worker(now.plusSeconds(60));try {recovered.tick();}finally {recovered.stop();}
        assertThat(db.queryForObject("SELECT processed_at IS NOT NULL FROM case_live_work",Boolean.class)).isTrue();verify(feed).resync();
    }
    @Test void abandonedLeaseRecoversOnlyAfterExpiry() {
        changes.accept(UUID.randomUUID(),id);db.update("UPDATE case_live_work SET lease_token=?,locked_until=?",UUID.randomUUID(),Timestamp.from(now.plusSeconds(90)));
        var first=worker(now);try {first.tick();}finally {first.stop();}verifyNoInteractions(cases);
        var recovered=worker(now.plusSeconds(91));try {recovered.tick();}finally {recovered.stop();}verify(cases).synchronizeWorkflow(id,"workflow-events");
    }
    @Test void revisionNeverRevealsAnotherOwnersChangesAndCurrentActionScopeIsIncluded() {
        var own=new CaseAccess.Scope("owner",false,Set.of());String before=changes.revision(own);
        tx.executeWithoutResult(status->changes.record(other));assertThat(changes.revision(own)).isEqualTo(before);
        assertThat(changes.revision(new CaseAccess.Scope("owner",false,Set.of("fixture-2")))).isNotEqualTo(before);
        tx.executeWithoutResult(status->changes.record(id));assertThat(changes.revision(own)).isNotEqualTo(before);
    }
    @Test void actualProjectionHistoryAndRevisionShareRollbackBoundary() {
        var workflows=mock(WorkflowServiceClient.class);
        when(workflows.runtime("fixture-1")).thenReturn(new WorkflowServiceClient.WorkflowRuntime("COMPLETED",List.of(),List.of(),Map.of()));
        var service=new CaseService(db,null,workflows,new ObjectMapper(),Clock.fixed(now.plusSeconds(1),ZoneOffset.UTC),tx);
        ReflectionTestUtils.setField(service,"liveChanges",changes);
        tx.executeWithoutResult(status->{service.synchronizeWorkflow(id,"fixture-recovery");status.setRollbackOnly();});
        assertThat(count("case_status_history")).isZero();assertThat(count("case_live_revision")).isZero();
        service.synchronizeWorkflow(id,"fixture-recovery");assertThat(count("case_status_history")).isEqualTo(1);assertThat(count("case_live_revision")).isEqualTo(1);
        service.synchronizeWorkflow(id,"fixture-recovery");assertThat(count("case_status_history")).isEqualTo(1);
    }
}
