package com.uobkh.workflowplatform.acceptance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.externaltask.ExternalTaskMessages.TaskResult;
import com.uobkh.workflowplatform.externaltask.ExternalTaskResults;
import com.uobkh.workflowplatform.internalactivity.CaseStatusClient;
import com.uobkh.workflowplatform.serviceoperation.DelegatedTaskDtos.CompletionRequest;
import com.uobkh.workflowplatform.serviceoperation.DelegatedTaskService;
import com.uobkh.workflowplatform.serviceoperation.ServiceOperationTrust;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ManagementService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.mock;

/**
 * Publishes and runs the real PIF order workflow. The test plays the PIF service by completing delegated tasks
 * and answering external tasks, with a mocked CaseStatusClient. The test skips when its BPMN fixture is absent.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:pifOrderWorkflow;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class PifOrderWorkflowAcceptanceTest {
    @org.springframework.test.context.DynamicPropertySource
    static void userProofTrust(org.springframework.test.context.DynamicPropertyRegistry registry) {
        UserProofFixture.configure(registry);
    }

    private static final Path SNAPSHOT_BPMN = Path.of("../pif_service/workflow/pif-order.bpmn");
    private static final Path BPMN = Path.of(System.getProperty("pif.order.bpmn",
            Files.isRegularFile(SNAPSHOT_BPMN) ? SNAPSHOT_BPMN.toString() : "../pif-service/workflow/pif-order.bpmn"));
    private static final String PIF = "pif-service";

    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired DelegatedTaskService delegated;
    @Autowired ExternalTaskResults results;
    @Autowired ManagementService management;
    @Autowired TaskService tasks;
    @Autowired HistoryService history;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @MockitoBean CaseStatusClient caseStatus;
    @MockitoBean com.uobkh.workflowplatform.groupvoting.CaseCreatorClient caseCreators;

    @org.junit.jupiter.api.BeforeEach
    void caseCreator() {
        org.mockito.Mockito.when(caseCreators.creator(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString())).thenReturn(CaseParticipantEventsTest.ALICE);
    }

    @BeforeAll
    static void pifServiceCheckedOut() {
        assumeTrue(Files.exists(BPMN), "PIF workflow fixture missing: " + BPMN);
    }

    private static final AtomicLong CASE_IDS = new AtomicLong();

    private record Order(String processId, long caseId, String externalReference, String number, ServiceOperationTrust trust) { }

    private Order receive() throws Exception {
        String key = "pif" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String xml = Files.readString(BPMN).replace("id=\"pif_order\"", "id=\"" + key + "\"")
                .replace("bpmnElement=\"pif_order\"", "bpmnElement=\"" + key + "\"");
        var definition = definitions.create(new CreateWorkflowRequest(key, key, WorkflowType.MAIN, null), "test");
        definitions.saveDraft(definition.definition().id(), new SaveDraftRequest(xml, definition.draft().lockVersion()), "test");
        definitions.publish(definition.definition().id(), "test");
        String externalReference = UUID.randomUUID().toString();
        String number = "PIF-" + externalReference.substring(0, 8);
        long caseId = CASE_IDS.incrementAndGet();
        String caseReference = Long.toString(caseId);
        String process = executions.start(new StartProcessRequest(key, 1, number, Map.of("requestType", "PIF_ORDER",
                "caseId", caseId, "verifier", CaseParticipantEventsTest.BOB, "pifOrderId", UUID.randomUUID().toString(),
                "pifOrderVersion", 1, "caseSource", PIF, "caseApplication", "PIF"), ExecutionOrigin.CASE, caseReference)).processInstanceId();
        org.mockito.Mockito.when(caseCreators.origin(caseReference, number)).thenReturn(
                new com.uobkh.workflowplatform.groupvoting.CaseCreatorClient.ExternalOrigin(number, PIF, externalReference));
        return new Order(process, caseId, externalReference, number, new ServiceOperationTrust(mock(ServiceJwt.class)));
    }

    /** pif-service completing a delegated task for a person, as its HTTP adapter does. */
    private void decide(Order order, String taskKey, Map<String, Object> outputs) {
        String caseReference = Long.toString(order.caseId());
        var occurrence = delegated.occurrence(order.processId(), taskKey, caseReference, order.number(), PIF, order.trust());
        String actor = occurrence.assignee() == null ? CaseParticipantEventsTest.BOB : occurrence.assignee();
        if (occurrence.assignee() == null) tasks.addCandidateUser(occurrence.taskId(), actor);
        var command = new CompletionRequest(occurrence.taskId(), order.processId(), taskKey, caseReference,
                order.number(), occurrence.revision(), UUID.randomUUID().toString(), actor, outputs);
        delegated.authorize(command.authorization(), PIF, order.trust(), UserProofFixture.proof(actor, order.externalReference()));
        delegated.complete(command, PIF, order.trust(), null);
        runJobs(order);
    }

    /** Runs the asynchronous steps that are due, as the job executor would. Timers are left alone. */
    private void runJobs(Order order) {
        for (int pass = 0; pass < 10; pass++) {
            var due = management.createJobQuery().processInstanceId(order.processId()).list();
            if (due.isEmpty()) return;
            due.forEach(job -> management.executeJob(job.getId()));
        }
    }

    private record Request(String requestId, String executionId, String topic) { }

    /** The external task request the process is waiting on now. */
    private Request waitingRequest(Order order) throws Exception {
        String payload = jdbc.queryForObject("""
                SELECT payload FROM application.external_task_outbox WHERE process_instance_id = ?
                 ORDER BY created_at DESC LIMIT 1""", String.class, order.processId());
        JsonNode request = json.readTree(payload);
        return new Request(request.path("requestId").asText(), request.path("taskId").asText(), request.path("topic").asText());
    }

    /** pif-service answering the external task. */
    private void reply(Order order, Request request, Map<String, Object> variables) {
        assertThat(results.apply(new TaskResult(request.requestId(), request.executionId(), request.topic(), "COMPLETED",
                variables, null))).isEqualTo(ExternalTaskResults.Applied.CONTINUED);
        runJobs(order);
    }

    /** The business statuses the workflow reported to Case API, in order. */
    private List<String> reportedStatuses(Order order) {
        return mockingDetails(caseStatus).getInvocations().stream()
                .filter(call -> call.getMethod().getName().equals("update") && call.getArgument(0).equals(order.caseId()))
                .map(call -> (String) call.getArgument(1)).toList();
    }

    private boolean ended(Order order) {
        return history.createHistoricProcessInstanceQuery().processInstanceId(order.processId()).finished().count() == 1;
    }

    /** Lets the step's PT1H timeout fire now. */
    private void timeOut(Order order) {
        var timer = management.createTimerJobQuery().processInstanceId(order.processId()).singleResult();
        assertThat(timer).as("the waiting step has a timeout").isNotNull();
        management.executeJob(management.moveTimerToExecutableJob(timer.getId()).getId());
        runJobs(order);
    }

    private boolean waitingAt(Order order, String taskKey) {
        return tasks.createTaskQuery().processInstanceId(order.processId()).taskDefinitionKey(taskKey).count() == 1;
    }

    @Test
    void aSendThatTimesOutGoesToOpsAndRetrySendsAFreshRequest() throws Exception {
        Order order = receive();
        decide(order, "verifyOrder", Map.of("pifDecision", "SUBMIT", "pifOrderVersion", 1));
        Request first = waitingRequest(order);

        timeOut(order);
        assertThat(waitingAt(order, "resolveSendTimeout")).isTrue();
        decide(order, "resolveSendTimeout", Map.of("pifOpsOutcome", "RETRY", "pifOpsNote", "Broker was down"));

        Request retry = waitingRequest(order);
        assertThat(retry.topic()).isEqualTo("pif.send-order");
        assertThat(retry.requestId()).isNotEqualTo(first.requestId());
        reply(order, retry, Map.of("pifSendOutcome", "SENT"));
        assertThat(reportedStatuses(order)).containsExactly("COMPLETED");
        assertThat(ended(order)).isTrue();
    }

    @Test
    void opsCanMarkATimedOutSendAsHandledAndTheCaseCompletes() throws Exception {
        Order order = receive();
        decide(order, "verifyOrder", Map.of("pifDecision", "SUBMIT", "pifOrderVersion", 1));
        timeOut(order);

        decide(order, "resolveSendTimeout", Map.of("pifOpsOutcome", "MARK_HANDLED", "pifOpsNote", "Sent by hand"));

        assertThat(reportedStatuses(order)).containsExactly("COMPLETED");
        assertThat(ended(order)).isTrue();
    }

    @Test
    void opsCanCancelATimedOutSendAndTheCaseIsCancelled() throws Exception {
        Order order = receive();
        decide(order, "verifyOrder", Map.of("pifDecision", "SUBMIT", "pifOrderVersion", 1));
        timeOut(order);

        decide(order, "resolveSendTimeout", Map.of("pifOpsOutcome", "CANCEL", "pifOpsNote", "Client withdrew"));

        assertThat(reportedStatuses(order)).containsExactly("CANCELLED");
        assertThat(ended(order)).isTrue();
    }

    @Test
    void aReturnedOrderWaitsForTheTrsCorrectionThenGoesBackToVerifyAtTheNewVersion() throws Exception {
        Order order = receive();
        decide(order, "verifyOrder", Map.of("pifDecision", "RETURN", "pifOrderVersion", 1, "pifReturnNote", "Wrong ISIN"));
        Request notice = waitingRequest(order);
        assertThat(notice.topic()).isEqualTo("pif.return-order");
        reply(order, notice, Map.of("pifReturnOutcome", "RETURNED"));

        assertThat(reportedStatuses(order)).containsExactly("RETURNED");
        assertThat(waitingAt(order, "correctOrder")).as("waiting for the TR, not the reviewer").isTrue();
        assertThat(waitingAt(order, "verifyOrder")).isFalse();

        decide(order, "correctOrder", Map.of("pifOrderVersion", 2));

        assertThat(reportedStatuses(order)).containsExactly("RETURNED", "PENDING_APPROVAL");
        assertThat(waitingAt(order, "verifyOrder")).isTrue();
        decide(order, "verifyOrder", Map.of("pifDecision", "SUBMIT", "pifOrderVersion", 2));
        assertThat(waitingRequest(order).topic()).isEqualTo("pif.send-order");
        assertThat(history.createHistoricVariableInstanceQuery().processInstanceId(order.processId())
                .variableName("pifOrderVersion").singleResult().getValue()).isEqualTo(2);
    }

    private Order returnedAndTimedOut() throws Exception {
        Order order = receive();
        decide(order, "verifyOrder", Map.of("pifDecision", "RETURN", "pifOrderVersion", 1, "pifReturnNote", "Wrong ISIN"));
        timeOut(order);
        assertThat(waitingAt(order, "resolveReturnTimeout")).isTrue();
        return order;
    }

    @Test
    void opsDecideATimedOutReturnNotice() throws Exception {
        Order retried = returnedAndTimedOut();
        String first = waitingRequest(retried).requestId();
        decide(retried, "resolveReturnTimeout", Map.of("pifOpsOutcome", "RETRY", "pifOpsNote", "Broker was down"));
        Request again = waitingRequest(retried);
        assertThat(again.topic()).isEqualTo("pif.return-order");
        assertThat(again.requestId()).isNotEqualTo(first);

        Order handled = returnedAndTimedOut();
        decide(handled, "resolveReturnTimeout", Map.of("pifOpsOutcome", "MARK_HANDLED", "pifOpsNote", "Phoned the TR"));
        assertThat(reportedStatuses(handled)).containsExactly("RETURNED");
        assertThat(waitingAt(handled, "correctOrder")).isTrue();

        Order cancelled = returnedAndTimedOut();
        decide(cancelled, "resolveReturnTimeout", Map.of("pifOpsOutcome", "CANCEL", "pifOpsNote", "Client withdrew"));
        assertThat(reportedStatuses(cancelled)).containsExactly("CANCELLED");
        assertThat(ended(cancelled)).isTrue();
    }

    @Test
    void aSubmittedOrderIsSentAndTheCaseCompletes() throws Exception {
        Order order = receive();

        decide(order, "verifyOrder", Map.of("pifDecision", "SUBMIT", "pifOrderVersion", 1));
        Request send = waitingRequest(order);
        assertThat(send.topic()).isEqualTo("pif.send-order");
        reply(order, send, Map.of("pifSendOutcome", "SENT"));

        assertThat(reportedStatuses(order)).containsExactly("COMPLETED");
        assertThat(ended(order)).isTrue();
    }
}
