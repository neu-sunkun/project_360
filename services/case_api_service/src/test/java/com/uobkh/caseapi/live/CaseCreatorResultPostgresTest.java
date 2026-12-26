package com.uobkh.caseapi.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.casehandling.*;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="RECOVERY_PROBE_DB_URL",matches=".*recovery_probe.*")
class CaseCreatorResultPostgresTest {
    CaseRecoveryPostgresTest f;CaseResultPublisher publisher;CaseResultNotifications results;CaseService service;
    @BeforeEach void setup() {
        f=new CaseRecoveryPostgresTest();f.setup();publisher=mock(CaseResultPublisher.class);
        results=results(f.now);
        service=new CaseService(f.db,null,mock(WorkflowServiceClient.class),new ObjectMapper(),Clock.fixed(f.now,ZoneOffset.UTC),f.tx);
        ReflectionTestUtils.setField(service,"creatorResults",results);
        f.db.update("UPDATE business_case SET created_by='keycloak:creator' WHERE id=?",f.id);
    }
    CaseResultNotifications results(Instant time) {return new CaseResultNotifications(f.db,f.tx,Clock.fixed(time,ZoneOffset.UTC),publisher,mock(ApplicationEventPublisher.class));}
    void status(String status) {
        service.updateWorkflowStatusFromWorkflow(f.id,
                new CaseDtos.ServiceWorkflowStatusRequest(status, "COMPLETED".equals(status) ? "COMPLETED" : "RUNNING",
                        null, "fixture-1", "FIXTURE-1"),
                "workflow-service");
    }
    long count() {return f.count("case_creator_result_outbox");}
    @Test void resultAndCaseHistoryCommitAndRollBackTogether() {
        f.tx.executeWithoutResult(tx->{status("COMPLETED");tx.setRollbackOnly();});
        assertThat(count()).isZero();assertThat(f.count("case_status_history")).isZero();
        assertThat(service.get(f.id).status()).isEqualTo("IN_PROGRESS");
        status("COMPLETED");assertThat(count()).isEqualTo(1);assertThat(f.count("case_status_history")).isEqualTo(1);
        var event=f.db.queryForMap("SELECT * FROM case_creator_result_outbox");
        assertThat(event.get("creator_id")).isEqualTo("keycloak:creator");assertThat(event.get("delivered_at")).isNull();
    }
    @Test void duplicateReadsOrCommandsDoNotDuplicateResultsAndAllChangedOutcomesAreCaptured() {
        status("PENDING_APPROVAL");assertThat(count()).isZero();
        for(String value:List.of("APPROVED","COMPLETED","REJECTED","CANCELLED")){
            f.db.update("UPDATE business_case SET status='IN_PROGRESS' WHERE id=?",f.id);
            status(value);status(value);
        }
        assertThat(count()).isEqualTo(4);
        f.db.update("UPDATE business_case SET status='IN_PROGRESS' WHERE id=?",f.id);
        status("IN_PROGRESS");status("COMPLETED");assertThat(count()).isEqualTo(5);
    }
    @Test void restartRetriesAnOutageUsingTheSameEventIdAndCreator() throws Exception {
        status("REJECTED");doThrow(new IllegalStateException("fixture unavailable")).doNothing().when(publisher).publish(anyMap());
        results.dispatch();assertThat(f.db.queryForObject("SELECT delivered_at IS NULL FROM case_creator_result_outbox",Boolean.class)).isTrue();
        results(f.now.plusSeconds(60)).dispatch();
        var events=org.mockito.ArgumentCaptor.forClass(Map.class);verify(publisher,times(2)).publish(events.capture());
        assertThat(events.getAllValues().get(0)).isEqualTo(events.getAllValues().get(1));
        assertThat(events.getValue().get("creatorId")).isEqualTo("keycloak:creator");
        assertThat(f.db.queryForObject("SELECT delivered_at IS NOT NULL FROM case_creator_result_outbox",Boolean.class)).isTrue();
    }
    @Test void abandonedLeaseIsRetriedOnlyAfterExpiry() throws Exception {
        status("CANCELLED");UUID lease=UUID.randomUUID();
        f.db.update("UPDATE case_creator_result_outbox SET lease_token=?,locked_until=?",lease,Timestamp.from(f.now.plusSeconds(90)));
        results.dispatch();verify(publisher,never()).publish(anyMap());
        results(f.now.plusSeconds(91)).dispatch();verify(publisher).publish(anyMap());
        assertThat(f.db.queryForObject("SELECT delivered_at IS NOT NULL FROM case_creator_result_outbox",Boolean.class)).isTrue();
    }
    @Test void recoveredCompletionUsesOriginalCreatorWithoutReplayingTaskCommands() {
        var workflow=mock(WorkflowServiceClient.class);
        when(workflow.runtime("fixture-1")).thenReturn(new WorkflowServiceClient.WorkflowRuntime("COMPLETED",List.of(),List.of(),Map.of()));
        var recovered=new CaseService(f.db,null,workflow,new ObjectMapper(),Clock.fixed(f.now.plusSeconds(1),ZoneOffset.UTC),f.tx);
        ReflectionTestUtils.setField(recovered,"creatorResults",results);
        recovered.synchronizeWorkflow(f.id,"workflow-events");recovered.synchronizeWorkflow(f.id,"workflow-events");
        assertThat(count()).isEqualTo(1);assertThat(f.db.queryForObject("SELECT creator_id FROM case_creator_result_outbox",String.class)).isEqualTo("keycloak:creator");
        verify(workflow,times(2)).runtime("fixture-1");verifyNoMoreInteractions(workflow);
    }
    @Test void aLaterResultCannotOvertakeAnEarlierResultWhoseDeliveryIsRetrying() throws Exception {
        status("APPROVED");status("COMPLETED");
        doThrow(new IllegalStateException("fixture unavailable")).doNothing().when(publisher).publish(anyMap());
        results.dispatch();verify(publisher,times(1)).publish(anyMap());
        results(f.now.plusSeconds(60)).dispatch();
        var captured=org.mockito.ArgumentCaptor.forClass(Map.class);verify(publisher,times(3)).publish(captured.capture());
        assertThat(captured.getAllValues().stream().map(event->event.get("status"))).containsExactly("APPROVED","APPROVED","COMPLETED");
    }
}
