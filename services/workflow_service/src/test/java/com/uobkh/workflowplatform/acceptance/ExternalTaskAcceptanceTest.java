package com.uobkh.workflowplatform.acceptance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.DeadLetterJobIncidentReconciler;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.externaltask.ExternalTaskDelegate;
import com.uobkh.workflowplatform.externaltask.ExternalTaskMessages.TaskResult;
import com.uobkh.workflowplatform.externaltask.ExternalTaskOutboxRepository;
import com.uobkh.workflowplatform.externaltask.ExternalTaskResults;
import com.uobkh.workflowplatform.internalactivity.CaseStatusClient;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ManagementService;
import org.flowable.engine.RuntimeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * An EXTERNAL_TASK step end to end without a broker: the step writes its workflow.task.v1 request in the job's
 * transaction and waits; a matching workflow.task-result.v1 continues it with its variables; stale, duplicate and
 * foreign replies change nothing. The RabbitMQ dispatcher and listener are off in tests (messaging.enabled=false).
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:externalTasks;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ExternalTaskAcceptanceTest {
    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired ExternalTaskResults results;
    @Autowired ManagementService management;
    @Autowired RuntimeService runtime;
    @Autowired HistoryService history;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired ExternalTaskOutboxRepository outbox;
    @Autowired DeadLetterJobIncidentReconciler reconciler;
    @Autowired ExecutionIncidentService incidents;
    @MockitoBean CaseStatusClient caseStatus;

    private static final String SEND = """
            <bpmn:startEvent id="start"/>
            <bpmn:serviceTask id="sendOrder" name="Send order" app:activityType="INTERNAL" app:action="EXTERNAL_TASK"
              app:externalTopic="pif.send-order" app:externalInputVariables="pifOrderId,pifOrderVersion"
              app:externalOutputVariables="pifSendOutcome"/>
            <bpmn:exclusiveGateway id="sent" name="Sent?" default="toUnsent"/>
            <bpmn:endEvent id="done"/>
            <bpmn:endEvent id="notDone"/>
            <bpmn:sequenceFlow id="toSend" sourceRef="start" targetRef="sendOrder"/>
            <bpmn:sequenceFlow id="toGateway" sourceRef="sendOrder" targetRef="sent"/>
            <bpmn:sequenceFlow id="toDone" sourceRef="sent" targetRef="done">
              <bpmn:conditionExpression xsi:type="bpmn:tFormalExpression">${pifSendOutcome == 'SENT'}</bpmn:conditionExpression>
            </bpmn:sequenceFlow>
            <bpmn:sequenceFlow id="toUnsent" sourceRef="sent" targetRef="notDone"/>
            """;

    private void publish(String key, String body) {
        var definition = definitions.create(new CreateWorkflowRequest(key, key, WorkflowType.MAIN, null), "test");
        definitions.saveDraft(definition.definition().id(),
                new SaveDraftRequest(BpmnFixtures.definitions(key, body), definition.draft().lockVersion()), "test");
        definitions.publish(definition.definition().id(), "test");
    }

    private record Waiting(String processId, String executionId, JsonNode request) { }

    /** Starts the process and runs the async step, as the job executor would. */
    private Waiting startAndRunStep(String key) throws Exception {
        String process = executions.start(new StartProcessRequest(key, 1, "ORD-1",
                Map.of("pifOrderId", "8c1f-order", "pifOrderVersion", 3, "unrelated", "kept out"))).processInstanceId();
        var job = management.createJobQuery().processInstanceId(process).singleResult();
        assertThat(job).as("the step is asynchronous").isNotNull();
        management.executeJob(job.getId());
        var execution = runtime.createExecutionQuery().processInstanceId(process).activityId("sendOrder").singleResult();
        String payload = jdbc.queryForObject(
                "SELECT payload FROM application.external_task_outbox WHERE process_instance_id = ?", String.class, process);
        return new Waiting(process, execution.getId(), json.readTree(payload));
    }

    private boolean ended(String process) {
        return runtime.createProcessInstanceQuery().processInstanceId(process).count() == 0;
    }

    @Test void caseStatusUpdateRequiresMatchingCaseOriginOnTheRootExecution() {
        String key = "verifiedStatusUpdate";
        publish(key, """
                <bpmn:startEvent id="start"/>
                <bpmn:serviceTask id="status" name="Status" app:activityType="INTERNAL"
                  app:action="UPDATE_CASE_STATUS" app:caseStatus="IN_PROGRESS" app:currentStep="Review"/>
                <bpmn:endEvent id="done"/>
                <bpmn:sequenceFlow id="toStatus" sourceRef="start" targetRef="status"/>
                <bpmn:sequenceFlow id="toDone" sourceRef="status" targetRef="done"/>
                """);
        var test = new StartProcessRequest(key, 1, "CASE-42", Map.of("caseId", 42), ExecutionOrigin.TEST, "42");
        var wrongCase = new StartProcessRequest(key, 1, "CASE-99", Map.of("caseId", 42), ExecutionOrigin.CASE, "99");
        for (var rejected : java.util.List.of(test, wrongCase)) {
            assertThatThrownBy(() -> executions.start(rejected))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("UPDATE_CASE_STATUS requires an execution bound to the requested case");
        }
        verify(caseStatus, never()).update(anyLong(), any(), any(), any(), any());

        var valid = new StartProcessRequest(key, 1, "CASE-42", Map.of("caseId", 42), ExecutionOrigin.CASE, "42");
        String process = executions.start(valid).processInstanceId();
        verify(caseStatus).update(42L, "IN_PROGRESS", "Review", process, "CASE-42");
    }

    @Test
    void theStepSendsItsRequestWaitsAndContinuesWithTheResultVariables() throws Exception {
        publish("externalSend", SEND);
        Waiting waiting = startAndRunStep("externalSend");

        JsonNode request = waiting.request();
        assertThat(request.path("topic").asText()).isEqualTo("pif.send-order");
        assertThat(request.path("taskId").asText()).isEqualTo(waiting.executionId());
        assertThat(request.path("processInstanceId").asText()).isEqualTo(waiting.processId());
        assertThat(request.path("businessKey").asText()).isEqualTo("ORD-1");
        assertThat(request.path("variables").path("pifOrderId").asText()).isEqualTo("8c1f-order");
        assertThat(request.path("variables").path("pifOrderVersion").asInt()).isEqualTo(3);
        assertThat(request.path("variables").has("unrelated")).isFalse();
        String requestId = request.path("requestId").asText();
        assertThat(runtime.getVariableLocal(waiting.executionId(), ExternalTaskDelegate.REQUEST_VARIABLE)).isEqualTo(requestId);
        assertThat(ended(waiting.processId())).isFalse();

        TaskResult result = new TaskResult(requestId, waiting.executionId(), "pif.send-order", "COMPLETED",
                Map.of("pifSendOutcome", "SENT"), "2026-11-02T03:00:00Z");
        assertThat(results.apply(result)).isEqualTo(ExternalTaskResults.Applied.CONTINUED);

        assertThat(ended(waiting.processId())).isTrue();
        assertThat(history.createHistoricActivityInstanceQuery().processInstanceId(waiting.processId())
                .activityId("done").count()).isEqualTo(1);
        assertThat(history.createHistoricVariableInstanceQuery().processInstanceId(waiting.processId())
                .variableName("pifSendOutcome").singleResult().getValue()).isEqualTo("SENT");
        // The same reply again, or one arriving late, changes nothing.
        assertThat(results.apply(result)).isEqualTo(ExternalTaskResults.Applied.STALE);
    }

    @Test
    void aFailedResultLeavesTheStepWaitingWithADeadLetterJobForOperators() throws Exception {
        publish("externalFailed", SEND);
        Waiting waiting = startAndRunStep("externalFailed");
        String requestId = waiting.request().path("requestId").asText();

        TaskResult failed = new TaskResult(requestId, waiting.executionId(), "pif.send-order", "FAILED", Map.of(),
                null, "ORDER_LOCKED", "Order 8c1f is locked by an amendment");
        assertThat(results.apply(failed)).isEqualTo(ExternalTaskResults.Applied.FAILED);

        assertThat(ended(waiting.processId())).isFalse();
        assertThat(runtime.createExecutionQuery().executionId(waiting.executionId()).activityId("sendOrder").count())
                .as("the step is still waiting").isEqualTo(1);
        assertThat(management.createDeadLetterJobQuery().processInstanceId(waiting.processId()).list())
                .singleElement().satisfies(job -> {
                    assertThat(job.getExecutionId()).isEqualTo(waiting.executionId());
                    assertThat(job.getElementId()).isEqualTo("sendOrder");
                    assertThat(job.getExceptionMessage()).contains("ORDER_LOCKED");
                });
    }

    @Test
    void aCompletedResultAfterAFailureContinuesTheStepAndClearsTheFailure() throws Exception {
        publish("externalLateSuccess", SEND.replace("targetRef=\"done\"", "targetRef=\"check\"")
                + """
                <bpmn:userTask id="check" name="Check"/>
                <bpmn:sequenceFlow id="toEnd" sourceRef="check" targetRef="done"/>
                """);
        Waiting waiting = startAndRunStep("externalLateSuccess");
        String requestId = waiting.request().path("requestId").asText();
        results.apply(new TaskResult(requestId, waiting.executionId(), "pif.send-order", "FAILED", Map.of(), null,
                "ORDER_LOCKED", null));
        reconciler.reconcile();

        assertThat(results.apply(new TaskResult(requestId, waiting.executionId(), "pif.send-order", "COMPLETED",
                Map.of("pifSendOutcome", "SENT"), null))).isEqualTo(ExternalTaskResults.Applied.CONTINUED);

        assertThat(runtime.createActivityInstanceQuery().processInstanceId(waiting.processId()).activityId("check")
                .unfinished().count()).as("the process moved on and is still running").isEqualTo(1);
        assertThat(management.createDeadLetterJobQuery().processInstanceId(waiting.processId()).count()).isZero();
        assertThat(incidents.forProcesses(java.util.List.of(waiting.processId()), 0, 10).items())
                .singleElement().satisfies(incident -> assertThat(incident.status()).isEqualTo("RESOLVED"));
    }

    @Test
    void aRepeatedFailureLeavesOneDeadLetterJobAndAFailureForAnotherRequestIsStale() throws Exception {
        publish("externalFailedTwice", SEND);
        Waiting waiting = startAndRunStep("externalFailedTwice");
        TaskResult failed = new TaskResult(waiting.request().path("requestId").asText(), waiting.executionId(),
                "pif.send-order", "FAILED", Map.of(), null, "ORDER_LOCKED", null);

        assertThat(results.apply(failed)).isEqualTo(ExternalTaskResults.Applied.FAILED);
        assertThat(results.apply(failed)).isEqualTo(ExternalTaskResults.Applied.STALE);
        assertThat(results.apply(new TaskResult(UUID.randomUUID().toString(), waiting.executionId(), "pif.send-order",
                "FAILED", Map.of(), null, "ORDER_LOCKED", null))).isEqualTo(ExternalTaskResults.Applied.STALE);

        assertThat(management.createDeadLetterJobQuery().processInstanceId(waiting.processId()).count()).isEqualTo(1);
    }

    @Test
    void operatorsSeeTheFailureAsAnIncidentNamingTheWorkersErrorCodeButNotItsMessage() throws Exception {
        publish("externalIncident", SEND);
        Waiting waiting = startAndRunStep("externalIncident");
        results.apply(new TaskResult(waiting.request().path("requestId").asText(), waiting.executionId(),
                "pif.send-order", "FAILED", Map.of(), null, "ORDER_LOCKED", "Order 8c1f is locked by client S1234567A"));

        reconciler.reconcile();

        assertThat(incidents.forProcesses(java.util.List.of(waiting.processId()), 0, 10).items())
                .singleElement().satisfies(incident -> {
                    assertThat(incident.category()).isEqualTo("DEAD_LETTER_JOB");
                    assertThat(incident.activityId()).isEqualTo("sendOrder");
                    assertThat(incident.errorCode()).isEqualTo("ORDER_LOCKED");
                    assertThat(incident.safeMessage()).contains("pif.send-order").doesNotContain("S1234567A");
                });
    }

    @Test
    void retryingTheDeadLetterJobRepublishesTheSameRequestAndItsResultStillContinuesTheStep() throws Exception {
        publish("externalRetry", SEND);
        Waiting waiting = startAndRunStep("externalRetry");
        UUID requestId = UUID.fromString(waiting.request().path("requestId").asText());
        assertThat(claimed(requestId)).as("the dispatcher publishes the request").isTrue();
        outbox.markPublished(requestId);

        results.apply(new TaskResult(requestId.toString(), waiting.executionId(), "pif.send-order", "FAILED", Map.of(),
                null, "ORDER_LOCKED", null));
        assertThat(claimed(requestId)).as("a failure alone republishes nothing").isFalse();

        var deadLetter = management.createDeadLetterJobQuery().processInstanceId(waiting.processId()).singleResult();
        management.moveDeadLetterJobToExecutableJob(deadLetter.getId(), 3);
        management.executeJob(management.createJobQuery().processInstanceId(waiting.processId()).singleResult().getId());

        assertThat(claimed(requestId)).as("the operator's retry republishes the same request").isTrue();
        assertThat(management.createDeadLetterJobQuery().processInstanceId(waiting.processId()).count()).isZero();
        assertThat(ended(waiting.processId())).isFalse();
        assertThat(results.apply(new TaskResult(requestId.toString(), waiting.executionId(), "pif.send-order",
                "COMPLETED", Map.of("pifSendOutcome", "SENT"), null))).isEqualTo(ExternalTaskResults.Applied.CONTINUED);
        assertThat(ended(waiting.processId())).isTrue();
    }

    /**
     * Whether the dispatcher would publish this request now. Read from the outbox row, as the request itself is above:
     * the dispatcher's claim query is PostgreSQL-only.
     */
    private boolean claimed(UUID requestId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM application.external_task_outbox WHERE id = ? AND status = 'PENDING'"
                + " AND publish_attempts = 0", Integer.class, requestId) == 1;
    }

    @Test
    void aReplyForAnotherRequestIsStaleAndTheStepKeepsWaiting() throws Exception {
        publish("externalStale", SEND);
        Waiting waiting = startAndRunStep("externalStale");

        TaskResult earlier = new TaskResult(UUID.randomUUID().toString(), waiting.executionId(), "pif.send-order",
                "COMPLETED", Map.of("pifSendOutcome", "SENT"), null);
        assertThat(results.apply(earlier)).isEqualTo(ExternalTaskResults.Applied.STALE);
        assertThat(results.apply(new TaskResult(UUID.randomUUID().toString(), "no-such-execution", "pif.send-order",
                "COMPLETED", Map.of(), null))).isEqualTo(ExternalTaskResults.Applied.STALE);
        assertThat(ended(waiting.processId())).isFalse();
    }

    @Test
    void refusesResultsThatCanNeverApply() throws Exception {
        publish("externalInvalid", SEND);
        Waiting waiting = startAndRunStep("externalInvalid");
        String requestId = waiting.request().path("requestId").asText();

        assertThatThrownBy(() -> results.apply(new TaskResult(requestId, waiting.executionId(), "pif.return-order",
                "COMPLETED", Map.of(), null))).isInstanceOf(ExternalTaskResults.InvalidResultException.class);
        assertThatThrownBy(() -> results.apply(new TaskResult(requestId, waiting.executionId(), "pif.send-order",
                "FAILED", Map.of(), null))).isInstanceOf(ExternalTaskResults.InvalidResultException.class);
        assertThatThrownBy(() -> results.apply(new TaskResult(requestId, waiting.executionId(), "pif.send-order",
                "FAILED", Map.of(), null, "order_locked", null))).isInstanceOf(ExternalTaskResults.InvalidResultException.class);
        assertThatThrownBy(() -> results.apply(new TaskResult(requestId, waiting.executionId(), "pif.send-order",
                "FAILED", Map.of(), null, "ORDER_LOCKED", "x".repeat(501))))
                .isInstanceOf(ExternalTaskResults.InvalidResultException.class);
        assertThatThrownBy(() -> results.apply(new TaskResult(requestId, waiting.executionId(), "pif.send-order",
                "COMPLETED", Map.of("pifSendOutcome", Map.of("nested", true)), null)))
                .isInstanceOf(ExternalTaskResults.InvalidResultException.class);
        assertThat(ended(waiting.processId())).isFalse();
    }

    @Test
    void publishingChecksTheTopicAndAllowsOnlyATimeoutTimerOnAnExternalTask() {
        String badTopic = SEND.replace("app:externalTopic=\"pif.send-order\"", "app:externalTopic=\"Send Order\"");
        var bad = definitions.create(new CreateWorkflowRequest("externalBadTopic", "externalBadTopic", WorkflowType.MAIN, null), "test");
        definitions.saveDraft(bad.definition().id(), new SaveDraftRequest(
                BpmnFixtures.definitions("externalBadTopic", badTopic), bad.draft().lockVersion()), "test");
        assertThatThrownBy(() -> definitions.publish(bad.definition().id(), "test")).isInstanceOf(ApiException.class);

        String timeout = """
                <bpmn:boundaryEvent id="gaveUp" name="Gave up" attachedToRef="sendOrder" cancelActivity="true">
                  <bpmn:timerEventDefinition><bpmn:timeDuration>PT30M</bpmn:timeDuration></bpmn:timerEventDefinition>
                </bpmn:boundaryEvent>
                <bpmn:sequenceFlow id="toGaveUp" sourceRef="gaveUp" targetRef="notDone"/>
                """;
        publish("externalTimeout", SEND + timeout);

        String otherTimeout = """
                <bpmn:startEvent id="start"/>
                <bpmn:serviceTask id="status" name="Status" app:activityType="INTERNAL" app:action="UPDATE_CASE_STATUS"
                  app:caseStatus="IN_PROGRESS"/>
                <bpmn:boundaryEvent id="gaveUp" name="Gave up" attachedToRef="status" cancelActivity="true">
                  <bpmn:timerEventDefinition><bpmn:timeDuration>PT30M</bpmn:timeDuration></bpmn:timerEventDefinition>
                </bpmn:boundaryEvent>
                <bpmn:endEvent id="end"/>
                <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="status"/>
                <bpmn:sequenceFlow id="f2" sourceRef="status" targetRef="end"/>
                <bpmn:sequenceFlow id="f3" sourceRef="gaveUp" targetRef="end"/>
                """;
        var other = definitions.create(new CreateWorkflowRequest("otherTimeout", "otherTimeout", WorkflowType.MAIN, null), "test");
        definitions.saveDraft(other.definition().id(), new SaveDraftRequest(
                BpmnFixtures.definitions("otherTimeout", otherTimeout), other.draft().lockVersion()), "test");
        assertThat(definitions.validate(other.definition().id()).issues())
                .anyMatch(issue -> issue.code().equals("UNSUPPORTED_BOUNDARY_EVENT"));
    }
}
