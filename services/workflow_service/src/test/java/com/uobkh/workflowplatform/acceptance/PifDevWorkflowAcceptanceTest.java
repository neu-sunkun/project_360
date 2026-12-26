package com.uobkh.workflowplatform.acceptance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.decisiondefinition.api.CreateDecisionRequest;
import com.uobkh.workflowplatform.decisiondefinition.api.SaveDecisionDraftRequest;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.externaltask.ExternalTaskMessages.TaskResult;
import com.uobkh.workflowplatform.groupvoting.CaseCreatorClient;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:pifDevWorkflow;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PifDevWorkflowAcceptanceTest {
    @org.springframework.test.context.DynamicPropertySource
    static void userProofTrust(org.springframework.test.context.DynamicPropertyRegistry registry) {
        UserProofFixture.configure(registry);
    }

    private static final String WORKFLOW_KEY = "pif_workflow_a9ad90da90974ca4bc0b9e1050f95bde";
    private static final String TASK_KEY = "Activity_0iy81ie";
    private static final String APPROVAL = "Activity_pifEitherApproval";
    private static final String SEND_ORDER = "pif.send-order";
    private static final String SEND_APPROVAL_REQUEST = "pif.send-eam-approval-request";
    private static final String SERVICE = "pif-service";
    private static final String DEV_DECISION = "0f269466-494b-4420-94f1-2204bba069ba";
    // Task-action authorization compares canonical Entra actor ids with the assignee.
    private static final String REVIEWER = "entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

    @Autowired WorkflowDefinitionService workflows;
    @Autowired DecisionDefinitionService decisions;
    @Autowired WorkflowExecutionService executions;
    @Autowired DelegatedTaskService delegated;
    @Autowired ExternalTaskResults results;
    @Autowired HistoryService history;
    @Autowired ManagementService management;
    @Autowired TaskService tasks;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @MockitoBean CaseStatusClient caseStatus;
    @MockitoBean CaseCreatorClient creators;

    private ServiceOperationTrust trust;

    @BeforeAll
    void publishDesignerRevision() throws Exception {
        var decision = decisions.create(new CreateDecisionRequest("Check EAM Client", "check_eam_client", null), "test");
        decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest("""
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="defs" name="Check EAM" namespace="test">
                  <decision id="decision" name="Check EAM">
                    <decisionTable id="table" hitPolicy="FIRST">
                      <input id="input"><inputExpression id="expression" typeRef="boolean"><text>isEAM</text></inputExpression></input>
                      <output id="output" name="sendemail" typeRef="boolean"/>
                      <rule id="eam"><inputEntry id="eamIn"><text>true</text></inputEntry><outputEntry id="eamOut"><text>true</text></outputEntry></rule>
                      <rule id="tr"><inputEntry id="trIn"><text>false</text></inputEntry><outputEntry id="trOut"><text>false</text></outputEntry></rule>
                    </decisionTable>
                  </decision>
                </definitions>
                """, decision.draft().lockVersion()));
        decisions.publish(decision.definition().id(), "test");

        var definition = workflows.create(new CreateWorkflowRequest("PIF workflow", WORKFLOW_KEY, WorkflowType.MAIN, null), "test");
        String xml = Files.readString(Path.of("deployment/workflows/pif-dev.bpmn"))
                .replace(DEV_DECISION, decision.definition().id().toString());
        workflows.saveDraft(definition.definition().id(), new SaveDraftRequest(xml, definition.draft().lockVersion()), "test");
        workflows.publish(definition.definition().id(), "test");

        trust = new ServiceOperationTrust(mock(ServiceJwt.class));
    }

    @BeforeEach
    void verifiedCaseCreator() {
        // REVIEW completions require a verified case creator who is not the reviewer.
        when(creators.creator(anyString(), anyString())).thenReturn("local-pif-creator");
    }

    @Test
    void aNonEamOrderCompletesAfterTheOrderEmailResult() throws Exception {
        var order = start(91L);
        submit(order, 3);

        var request = requests(order).getFirst();
        assertThat(request.path("topic").asText()).isEqualTo(SEND_ORDER);
        assertThat(request.path("variables").path("pifOrderId").asText()).isEqualTo(order.orderId());
        assertThat(request.path("variables").path("pifOrderVersion").asInt()).isEqualTo(3);
        assertThat(ended(order)).isFalse();

        reply(order, request, Map.of("pifSendOutcome", "SENT"));
        assertThat(ended(order)).isTrue();
        assertThat(waitingTasks(order)).isEmpty();
        assertThat(requests(order)).containsExactly(request);
        assertThat(notifications(order)).isZero();
        verify(caseStatus).update(order.caseId(), "COMPLETED", "PIF and Products Desk emails queued",
                order.processId(), order.businessKey());
    }

    @Test
    void completionWithoutSubmitReturnsToReviewWithoutDispatching() throws Exception {
        var order = start(92L);
        tasks.complete(waitingTask(order), Map.of("pifDecision", "RETURN", "pifOrderVersion", 3));
        drain(order);

        assertThat(waitingTask(order)).isNotBlank();
        assertThat(requests(order)).isEmpty();
    }

    @Test
    void completionWithoutADecisionIsRefusedAndTheReviewStaysOpen() throws Exception {
        var order = start(95L);
        String task = waitingTask(order);

        // The expression sandbox refuses unknown variables, so PIF must always send pifDecision and pifOrderVersion.
        assertThatThrownBy(() -> tasks.complete(task)).hasMessageContaining("Expression sandbox refused");
        assertThat(waitingTask(order)).isEqualTo(task);
        assertThat(requests(order)).isEmpty();
    }

    @Test
    void anOrderThatWasNotSubmittedCanBeReviewedAndSubmittedAgain() throws Exception {
        var order = start(93L);
        submit(order, 3);
        var first = requests(order).getFirst();
        reply(order, first, Map.of("pifSendOutcome", "NOT_SUBMITTED"));

        assertThat(waitingTask(order)).isNotBlank();
        submit(order, 4);

        var notifications = requests(order);
        assertThat(notifications).hasSize(2);
        assertThat(notifications.getLast().path("requestId").asText()).isNotEqualTo(first.path("requestId").asText());
        assertThat(notifications.getLast().path("variables").path("pifOrderVersion").asInt()).isEqualTo(4);
    }

    @Test
    void anEamOrderWaitsForTheApprovalEmailsBeforeOpeningOneApprovalTask() throws Exception {
        var order = start(94L, Map.of("isEAM", true));
        assertThat(waitingTasks(order)).containsExactly(TASK_KEY);
        assertThat(requests(order)).isEmpty();

        var request = requestApprovalEmails(order, 3);
        assertThat(ended(order)).isFalse();
        assertThat(waitingTasks(order)).isEmpty();
        assertThat(request.path("variables")).isEqualTo(json.valueToTree(
                Map.of("pifOrderId", order.orderId(), "pifOrderVersion", 3)));

        reply(order, request, Map.of("pifEamApprovalEmailOutcome", "QUEUED"));
        assertThat(ended(order)).isFalse();
        assertThat(waitingTasks(order)).containsExactly(APPROVAL);
        assertThat(notifications(order)).isZero();
        verify(caseStatus, never()).update(eq(order.caseId()), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void aSingleApprovalThroughTheOwningServiceCompletesTheEamCase() throws Exception {
        var order = start(97L, Map.of("isEAM", true));
        reply(order, requestApprovalEmails(order, 3), Map.of("pifEamApprovalEmailOutcome", "QUEUED"));

        approve(order, "APPROVED");
        assertThat(ended(order)).isTrue();
        assertThat(waitingTasks(order)).isEmpty();
        verify(caseStatus).update(order.caseId(), "COMPLETED", "Approval received", order.processId(), order.businessKey());
        assertThat(notifications(order)).isZero();
    }

    @Test
    void aFailedApprovalEmailRequestLeavesTheCaseAtTheExternalTask() throws Exception {
        var order = start(98L, Map.of("isEAM", true));
        var request = requestApprovalEmails(order, 3);

        assertThat(results.apply(new TaskResult(request.path("requestId").asText(), request.path("taskId").asText(),
                SEND_APPROVAL_REQUEST, "FAILED", Map.of(), null, "APPROVAL_EMAIL_UNAVAILABLE", null)))
                .isEqualTo(ExternalTaskResults.Applied.FAILED);
        drain(order);

        assertThat(ended(order)).isFalse();
        assertThat(waitingTasks(order)).isEmpty();
        assertThat(management.createDeadLetterJobQuery().processInstanceId(order.processId()).count()).isEqualTo(1L);
    }

    @Test
    void anApprovalWithoutApprovedReturnsToTheSameApprovalTask() throws Exception {
        var order = start(99L, Map.of("isEAM", true));
        reply(order, requestApprovalEmails(order, 3), Map.of("pifEamApprovalEmailOutcome", "QUEUED"));
        String first = waitingTask(order, APPROVAL);

        approve(order, "PENDING");
        assertThat(ended(order)).isFalse();
        assertThat(waitingTasks(order)).containsExactly(APPROVAL);
        assertThat(waitingTask(order, APPROVAL)).isNotEqualTo(first);
        assertThat(requests(order)).hasSize(2);
        verify(caseStatus, never()).update(eq(order.caseId()), anyString(), anyString(), anyString(), anyString());
        assertThat(notifications(order)).isZero();
    }

    private record Order(String processId, long caseId, String businessKey, String orderId) { }

    private Order start(long caseId) {
        return start(caseId, Map.of("isEAM", false));
    }

    private Order start(long caseId, Map<String, Object> caseVariables) {
        String businessKey = "PIF-202611-" + caseId;
        String orderId = UUID.randomUUID().toString();
        var variables = new LinkedHashMap<>(caseVariables);
        variables.putAll(Map.of("requestType", "PIF", "caseId", caseId, "verifier", REVIEWER, "pifOrderId", orderId,
                "caseSource", SERVICE, "caseApplication", "PIF"));
        String processId = executions.start(new StartProcessRequest(WORKFLOW_KEY, 1, businessKey,
                variables, ExecutionOrigin.CASE, Long.toString(caseId))).processInstanceId();
        when(creators.origin(Long.toString(caseId), businessKey))
                .thenReturn(new CaseCreatorClient.ExternalOrigin(businessKey, SERVICE, orderId));
        var order = new Order(processId, caseId, businessKey, orderId);
        drain(order);
        return order;
    }

    private String waitingTask(Order order) {
        return waitingTask(order, TASK_KEY);
    }

    private String waitingTask(Order order, String taskKey) {
        var task = tasks.createTaskQuery().processInstanceId(order.processId()).taskDefinitionKey(taskKey).singleResult();
        assertThat(task).as(taskKey + " task").isNotNull();
        return task.getId();
    }

    private List<String> waitingTasks(Order order) {
        return tasks.createTaskQuery().processInstanceId(order.processId()).list().stream()
                .map(task -> task.getTaskDefinitionKey()).toList();
    }

    private int notifications(Order order) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM application.notification_outbox WHERE aggregate_id=?",
                Integer.class, order.processId());
    }

    private void submit(Order order, int version) {
        String reference = Long.toString(order.caseId());
        var occurrence = delegated.occurrence(order.processId(), TASK_KEY, reference, order.businessKey(), SERVICE, trust);
        if (occurrence.assignee() == null) tasks.addCandidateUser(occurrence.taskId(), REVIEWER);
        var command = new CompletionRequest(occurrence.taskId(), order.processId(), TASK_KEY, reference,
                order.businessKey(), occurrence.revision(), UUID.randomUUID().toString(), REVIEWER,
                Map.of("pifDecision", "SUBMIT", "pifOrderVersion", version));
        delegated.authorize(command.authorization(), SERVICE, trust, UserProofFixture.proof(REVIEWER, order.orderId()));
        delegated.complete(command, SERVICE, trust, null);
        drain(order);
    }

    private void approve(Order order, String approval) {
        String reference = Long.toString(order.caseId());
        var occurrence = delegated.occurrence(order.processId(), APPROVAL, reference, order.businessKey(), SERVICE, trust);
        if (occurrence.assignee() == null) tasks.addCandidateUser(occurrence.taskId(), REVIEWER);
        var command = new CompletionRequest(occurrence.taskId(), order.processId(), APPROVAL, reference,
                order.businessKey(), occurrence.revision(), UUID.randomUUID().toString(), REVIEWER,
                Map.of("pifApproval", approval));
        delegated.authorize(command.authorization(), SERVICE, trust, UserProofFixture.proof(REVIEWER, order.orderId()));
        delegated.complete(command, SERVICE, trust, null);
        drain(order);
    }

    private JsonNode requestApprovalEmails(Order order, int version) throws Exception {
        submit(order, version);
        var firstRequest = requests(order).getFirst();
        assertThat(requests(order)).containsExactly(firstRequest);
        assertThat(firstRequest.path("topic").asText()).isEqualTo(SEND_ORDER);
        reply(order, firstRequest, Map.of("pifSendOutcome", "SENT"));
        var requests = requests(order);
        assertThat(requests).extracting(request -> request.path("topic").asText())
                .containsExactly(SEND_ORDER, SEND_APPROVAL_REQUEST);
        return requests.getLast();
    }

    private List<JsonNode> requests(Order order) throws Exception {
        var payloads = jdbc.queryForList("SELECT payload FROM application.external_task_outbox WHERE process_instance_id=? ORDER BY created_at",
                String.class, order.processId());
        List<JsonNode> requests = new ArrayList<>();
        for (String payload : payloads) requests.add(json.readTree(payload));
        return requests;
    }

    private void reply(Order order, JsonNode request, Map<String, Object> variables) {
        assertThat(results.apply(new TaskResult(request.path("requestId").asText(), request.path("taskId").asText(),
                request.path("topic").asText(), "COMPLETED", variables, null)))
                .isEqualTo(ExternalTaskResults.Applied.CONTINUED);
        drain(order);
    }

    private boolean ended(Order order) {
        return history.createHistoricProcessInstanceQuery().processInstanceId(order.processId()).finished().count() == 1;
    }

    private void drain(Order order) {
        for (int pass = 0; pass < 10; pass++) {
            var jobs = management.createJobQuery().processInstanceId(order.processId()).list();
            if (jobs.isEmpty()) return;
            jobs.forEach(job -> management.executeJob(job.getId()));
        }
        throw new IllegalStateException("Process still has runnable jobs");
    }
}
