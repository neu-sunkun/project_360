package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.notification.NotificationOutcomeClient;
import com.uobkh.workflowplatform.notification.NotificationOutcomeReconciler;
import com.uobkh.workflowplatform.notification.NotificationOutboxRepository;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.executionhistory.IncidentInput;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.api.RestartExecutionRequest;
import com.uobkh.workflowplatform.workflowexecution.application.ExecutionRecoveryService;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doReturn;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:notificationOutcomes;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class NotificationOutcomeAcceptanceTest {
    @MockitoBean NotificationOutcomeClient client;
    @Autowired NotificationOutcomeReconciler reconciler;
    @Autowired NotificationOutboxRepository outbox;
    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired JdbcTemplate jdbc;
    @Autowired ExecutionContextResolver contexts;
    @Autowired ExecutionIncidentService incidents;
    @Autowired ExecutionRecoveryService recovery;
    @DynamicPropertySource static void credentials(DynamicPropertyRegistry registry) {
        ExecutionRecoveryAcceptanceTest.credentials(registry);
    }

    record SentProcess(String processId, List<UUID> commands) { }

    SentProcess start(String key, int count) {
        var definition = definitions.create(new CreateWorkflowRequest(key, key, WorkflowType.MAIN, null), "test");
        var body = new StringBuilder("<bpmn:startEvent id=\"start\"/><bpmn:endEvent id=\"end\"/>");
        for (int i=0; i<count; i++) {
            body.append("""
                    <bpmn:serviceTask id="send%s" name="Email" app:activityType="INTERNAL" app:action="SEND_NOTIFICATION"
                      app:notificationTemplateKey="workflow.test" app:notificationTemplateVersion="1" app:notificationTo="test@example.com"/>
                    <bpmn:sequenceFlow id="flow%s" sourceRef="%s" targetRef="send%s"/>
                    """.formatted(i, i, i==0 ? "start" : "send"+(i-1), i));
        }
        body.append("<bpmn:sequenceFlow id=\"last\" sourceRef=\"send"+(count-1)+"\" targetRef=\"end\"/>");
        definitions.saveDraft(definition.definition().id(), new SaveDraftRequest(BpmnFixtures.definitions(key, body.toString()), definition.draft().lockVersion()), "test");
        definitions.publish(definition.definition().id(), "test");
        String process = executions.start(new StartProcessRequest(key, 1, key, Map.of())).processInstanceId();
        assertThat(executions.get(process).status()).isEqualTo("COMPLETED");
        var ids = jdbc.query("SELECT id FROM application.notification_outbox WHERE aggregate_id=? ORDER BY created_at,id",
                (rs, row) -> rs.getObject(1, UUID.class), process);
        assertThat(ids).hasSize(count);
        ids.forEach(outbox::markPublished);
        return new SentProcess(process, ids);
    }

    NotificationOutcomeClient.Outcome outcome(UUID command, String state, boolean failed, boolean settled, String action) {
        return new NotificationOutcomeClient.Outcome("workflow:"+command, state, failed, settled, action, state);
    }
    void observe(NotificationOutcomeClient.Outcome... values) {
        doReturn(List.of(values)).when(client).get(anyList());
        reconciler.reconcile();
    }

    @Test void completedWorkflowRetainsDeliveryErrorThroughReplayAndOutageUntilConfirmedSent() {
        var process = start("notificationCompletion", 1);
        UUID command = process.commands().getFirst();
        var failed = outcome(command, "DLQ", true, false, "NOTIFICATION_DLQ");
        observe(failed);
        var error = executions.get(process.processId());
        assertThat(error.status()).isEqualTo("FAILED");
        assertThat(error.engineStatus()).isEqualTo("COMPLETED");
        assertThat(error.recoveryAction()).isEqualTo("NOTIFICATION_DLQ");
        assertThat(executions.list("notificationCompletion", null, "FAILED", null, null, null, false, 0, 25).totalElements()).isEqualTo(1);
        assertThat(executions.list("notificationCompletion", null, "COMPLETED", null, null, null, false, 0, 25).totalElements()).isZero();
        Long events = jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_incident_event WHERE incident_id=?", Long.class, UUID.fromString(error.failureId()));
        observe(failed);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_incident_event WHERE incident_id=?", Long.class, UUID.fromString(error.failureId()))).isEqualTo(events);
        observe(outcome(command, "RETRYING", true, false, "NOTIFICATION_DELIVERY"));
        assertThat(executions.get(process.processId()).status()).isEqualTo("FAILED");
        when(client.get(anyList())).thenThrow(new IllegalStateException("unavailable"));
        reconciler.reconcile();
        assertThat(executions.get(process.processId()).status()).isEqualTo("FAILED");
        observe(outcome(command, "PENDING", false, false, "NOTIFICATION_DELIVERY"));
        assertThat(executions.get(process.processId()).status()).isEqualTo("FAILED");
        observe(outcome(command, "SENT", false, true, "NOTIFICATION_DELIVERY"));
        assertThat(executions.get(process.processId()).status()).isEqualTo("COMPLETED");
        assertThat(executions.get(process.processId()).failureId()).isNull();
        assertThat(executions.list("notificationCompletion", null, "FAILED", null, null, null, false, 0, 25).totalElements()).isZero();
    }

    @Test void eachEmailMustRecoverAndCompletedPagingExcludesUnresolvedDeliveryFailures() {
        var process = start("notificationMultiple", 2);
        UUID first = process.commands().get(0), second = process.commands().get(1);
        observe(outcome(first, "FAILED", true, false, "NOTIFICATION_DELIVERY"), outcome(second, "DLQ", true, false, "NOTIFICATION_DLQ"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_incident WHERE root_process_instance_id=? AND status<>'RESOLVED'", Integer.class, process.processId())).isEqualTo(2);
        observe(outcome(first, "SENT", false, true, "NOTIFICATION_DELIVERY"), outcome(second, "DLQ", true, false, "NOTIFICATION_DLQ"));
        assertThat(executions.get(process.processId()).status()).isEqualTo("FAILED");
        // All use the same definition to exercise page boundaries with interspersed Error executions.
        for (int i=0; i<4; i++) executions.start(new StartProcessRequest("notificationMultiple", 1, "page"+i, Map.of()));
        var page0 = executions.list("notificationMultiple", null, "COMPLETED", null, null, null, false, 0, 2);
        var page1 = executions.list("notificationMultiple", null, "COMPLETED", null, null, null, false, 1, 2);
        assertThat(page0.totalElements()).isEqualTo(4);
        assertThat(page0.items()).hasSize(2).allSatisfy(item -> assertThat(item.status()).isEqualTo("COMPLETED"));
        assertThat(page1.items()).hasSize(2).doesNotContainAnyElementsOf(page0.items());
        observe(outcome(second, "SENT", false, true, "NOTIFICATION_DELIVERY"));
        assertThat(executions.get(process.processId()).status()).isEqualTo("COMPLETED");
    }

    @Test void notificationRecoveryCannotRestartTheWorkflowOrClearAnUnrelatedEngineIncident() {
        var process = start("notificationIsolated", 1);
        UUID command = process.commands().getFirst();
        observe(outcome(command, "FAILED", true, false, "NOTIFICATION_DELIVERY"));
        UUID failure = UUID.fromString(executions.get(process.processId()).failureId());
        assertThatThrownBy(() -> recovery.restart(failure, new RestartExecutionRequest(Map.of(), null, null, null, false),
                "sup", null, ExecutionRecoveryAcceptanceTest.GATEWAY_KEY, "sup", false)).hasMessageContaining("Recover notification failures");
        UUID engine = incidents.record(new IncidentInput(contexts.resolve(process.processId()), null, null, null,
                "TASK_COMPLETE", "ERROR", "TEST_ENGINE_ERROR", "Unrelated workflow error", null, "test", null, "native-"+command));
        observe(outcome(command, "SENT", false, true, "NOTIFICATION_DELIVERY"));
        assertThat(incidents.detail(failure).incident().status()).isEqualTo("RESOLVED");
        assertThat(incidents.detail(engine).incident().status()).isEqualTo("OPEN");
        assertThat(executions.get(process.processId()).status()).isEqualTo("FAILED");
    }
}
