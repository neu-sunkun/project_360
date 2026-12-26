package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.access.WorkflowCaseAccess;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import com.uobkh.workflowplatform.delegation.DelegationEntraFilter;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.groupvoting.CaseCreatorClient;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import java.util.Map;
import java.util.UUID;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:externalCaseTask;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ExternalCaseTaskAcceptanceTest {
    private static final String ASSIGNEE = CaseParticipantEventsTest.BOB;
    private static final Map<String, Object> EXTERNAL = Map.of("caseSource", "pif-service", "caseApplication", "PIF");
    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired WorkflowTaskService commands;
    @Autowired RuntimeService runtime;
    @Autowired org.flowable.engine.HistoryService history;
    @Autowired com.uobkh.workflowplatform.serviceoperation.DelegatedTaskService delegated;
    @Autowired TaskService tasks;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CaseCreatorClient creators;
    @MockitoSpyBean WorkflowCaseAccess caseAccess;
    @MockitoSpyBean
    com.uobkh.workflowplatform.delegation.DelegationService delegation;
    @MockitoBean com.uobkh.workflowplatform.directory.UserDirectory directory;
    private MockMvc mvc;

    @BeforeEach void setup() {
        var tokens = mock(DelegationEntraTokens.class);
        when(tokens.verify(isNull())).thenThrow(new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_IDENTITY", "Identity required"));
        for (String role : new String[]{"assignee", "supervisor", "admin", "superadmin"}) {
            when(tokens.verify("Bearer " + role)).thenReturn(new DelegationEntraTokens.Identity(ASSIGNEE, role));
        }
        when(creators.creator(anyString(), anyString())).thenReturn(CaseParticipantEventsTest.ALICE);
        mvc = MockMvcBuilders.standaloneSetup(new WorkflowTaskController(commands))
                .addFilters(new DelegationEntraFilter(tokens)).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void casesCompleteOnExternalCaseIsRefused() throws Exception {
        refusedAndUnchanged(start("REVIEW", EXTERNAL, ""), "complete", json(Map.of("variables", Map.of())));
    }

    @Test void casesClaimOnExternalCaseIsRefused() throws Exception {
        refusedAndUnchanged(start("REVIEW", EXTERNAL, ""), "claim", json(Map.of("assignee", ASSIGNEE)));
    }

    @Test void directApiCallWithForgedHeadersIsRefused() throws Exception {
        Task task = start("REVIEW", EXTERNAL, "");
        mvc.perform(post("/api/v1/tasks/{id}/complete", task.getId()).header("X-Actor", ASSIGNEE)
                .header("X-User-Roles", "superadmin").contentType("application/json").content(json(Map.of("variables", Map.of()))))
                .andExpect(status().isUnauthorized());
        refusedAndUnchanged(task, "complete", json(Map.of("variables", Map.of())));
    }

    @Test void refusedCallChangesNothing() throws Exception {
        Task task = start("REVIEW", EXTERNAL, "");
        refusedAndUnchanged(task, "complete", json(Map.of("variables", Map.of("caseSource", "other"))));
        refusedAndUnchanged(task, "claim", json(Map.of("assignee", "other")));
    }

    @Test void adminMayReassignExternalReviewTask() throws Exception {
        Task task = start("REVIEW", EXTERNAL, "");
        mvc.perform(assign(task, "admin", "reviewer")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TASK_ASSIGNEE_INVALID"));
        mvc.perform(assign(task, "admin", CaseParticipantEventsTest.CAROL)).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignee").value(CaseParticipantEventsTest.CAROL));
        mvc.perform(assign(task, "superadmin", CaseParticipantEventsTest.ALICE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignee").value(CaseParticipantEventsTest.ALICE));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_audit_event WHERE task_id=? AND event_type='TASK_ASSIGNED'",
                Long.class, task.getId())).isEqualTo(2);
    }

    @Test void adminCannotReassignAnExternalReviewTaskDuringCover() throws Exception {
        Task task = start("REVIEW", EXTERNAL, "");
        doReturn(true).when(caseAccess).canAct(task.getProcessInstanceId(), ASSIGNEE);
        doReturn(new com.uobkh.workflowplatform.delegation.DelegationService.TaskActions(false, false))
                .when(delegation).taskActions(task.getId(), ASSIGNEE, "admin");
        doThrow(new ApiException(HttpStatus.CONFLICT, "DELEGATION_MANAGED_TASK", "Cover is active"))
                .when(delegation).guardTask(eq(task.getId()), eq(ASSIGNEE), nullable(String.class), eq("admin"), eq(true));

        mvc.perform(get("/api/v1/tasks/{id}", task.getId()).header("Authorization", "Bearer admin"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canReassign").value(false));
        mvc.perform(assign(task, "admin", CaseParticipantEventsTest.CAROL)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DELEGATION_MANAGED_TASK"));
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(ASSIGNEE);
    }

    @Test void supervisorMayNotReassignExternalTask() throws Exception {
        mvc.perform(assign(start("REVIEW", EXTERNAL, ""), "supervisor", "other"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_REASSIGN_FORBIDDEN"));
    }

    @Test void adminCannotReassignApprovalTask() throws Exception {
        mvc.perform(assign(start("APPROVAL", EXTERNAL, ""), "admin", "other"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_ASSIGNEE_READ_ONLY"));
    }

    @Test void taskResponseForExternalCase() throws Exception {
        Task task = start("REVIEW", EXTERNAL, "");
        doReturn(true).when(caseAccess).canAct(task.getProcessInstanceId(), ASSIGNEE);
        mvc.perform(get("/api/v1/tasks/{id}", task.getId()).header("Authorization", "Bearer assignee"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.externalApplication").value("PIF"))
                .andExpect(jsonPath("$.canComplete").value(false)).andExpect(jsonPath("$.canApprove").value(false))
                .andExpect(jsonPath("$.canReassign").value(false));
        mvc.perform(get("/api/v1/tasks/{id}", task.getId()).header("Authorization", "Bearer admin"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canReassign").value(true));
    }

    @Test void childProcessTaskOfExternalCaseIsExternal() throws Exception {
        String childKey = key();
        var child = publish(childKey, WorkflowType.REUSABLE, BpmnFixtures.reusableUserTask(childKey, "Child review"));
        String parentKey = key();
        publish(parentKey, WorkflowType.MAIN, BpmnFixtures.parent(parentKey, "childCall", child, 1));
        String process = startProcess(parentKey, EXTERNAL);
        String childProcess = runtime.createProcessInstanceQuery().superProcessInstanceId(process).singleResult().getId();
        Task task = tasks.createTaskQuery().processInstanceId(childProcess).singleResult();
        tasks.setAssignee(task.getId(), ASSIGNEE);
        mvc.perform(get("/api/v1/tasks/{id}", task.getId()).header("Authorization", "Bearer assignee"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.externalApplication").value("PIF"));
        refusedAndUnchanged(tasks.createTaskQuery().taskId(task.getId()).singleResult(), "complete", json(Map.of("variables", Map.of())));
    }

    @Test void existingCaseStartCanRetryWithOriginFields() {
        String key = key();
        publish(key, WorkflowType.MAIN, BpmnFixtures.reusableUserTask(key, "Legacy review"));
        String process = startProcess(key, Map.of("requestId", "same"));
        var retry = new java.util.LinkedHashMap<>(EXTERNAL);
        retry.put("requestId", "same");
        assertThat(startProcess(key, retry)).isEqualTo(process);
        assertThat(commands.get(tasks.createTaskQuery().processInstanceId(process).singleResult().getId())
                .externalApplication()).isNull();
        retry.put("requestId", "changed");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> startProcess(key, retry))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getCode()).isEqualTo("CASE_START_REUSED"));
    }

    @Test void reconciledStartClassifiesAnExistingExternalProcess() throws Exception {
        String key = key();
        publish(key, WorkflowType.MAIN, BpmnFixtures.reusableUserTask(key, "Recovered review"));
        String process = startProcess(key, EXTERNAL);
        jdbc.update("""
                UPDATE application.case_start_identity SET status='STARTING', process_instance_id=NULL,
                    origin_classified=FALSE, external_source=NULL, external_application=NULL WHERE origin_reference=?
                """, key);
        assertThat(startProcess(key, EXTERNAL)).isEqualTo(process);
        var task = tasks.createTaskQuery().processInstanceId(process).singleResult();
        assertThat(commands.get(task.getId()).externalApplication()).isEqualTo("PIF");
        refusedAndUnchanged(task, "complete", json(Map.of("variables", Map.of())));
    }

    @Test void internalCaseUnchanged() throws Exception {
        Task task = start("COMPLETE", Map.of(), "");
        mvc.perform(get("/api/v1/tasks/{id}", task.getId()).header("Authorization", "Bearer assignee"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.externalApplication").doesNotExist());
        mvc.perform(post("/api/v1/tasks/{id}/complete", task.getId()).header("Authorization", "Bearer assignee")
                .contentType("application/json").content(json(Map.of("variables", Map.of())))).andExpect(status().isNoContent());
    }

    @Test void newInternalCaseIgnoresLegacyDelegatedService() throws Exception {
        Task task = start("COMPLETE", Map.of(), "app:delegatedService='pif-service' app:delegatedOutputVariables='decision'");
        var process = history.createHistoricProcessInstanceQuery().processInstanceId(task.getProcessInstanceId()).singleResult();
        var trust = new com.uobkh.workflowplatform.serviceoperation.ServiceOperationTrust(
                mock(com.uobkh.workflowplatform.access.ServiceJwt.class));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> delegated.occurrence(
                        process.getId(), task.getTaskDefinitionKey(), process.getReferenceId(), null, "pif-service", trust))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getCode()).isEqualTo("SERVICE_NOT_ALLOWED"));
        mvc.perform(post("/api/v1/tasks/{id}/complete", task.getId()).header("Authorization", "Bearer assignee")
                .contentType("application/json").content(json(Map.of("variables", Map.of()))))
                .andExpect(status().isNoContent());
    }

    @Test void legacyDelegatedServiceStillServiceBound() throws Exception {
        Task task = start("REVIEW", Map.of(), "app:delegatedService='pif-service' app:delegatedOutputVariables='decision'");
        jdbc.update("UPDATE application.case_start_identity SET origin_classified=FALSE WHERE process_instance_id=?",
                task.getProcessInstanceId());
        mvc.perform(post("/api/v1/tasks/{id}/complete", task.getId()).header("Authorization", "Bearer assignee")
                .contentType("application/json").content(json(Map.of("variables", Map.of()))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_SERVICE_BOUND"));
    }

    private void refusedAndUnchanged(Task task, String action, String body) throws Exception {
        var variables = tasks.getVariables(task.getId());
        mvc.perform(post("/api/v1/tasks/{id}/{action}", task.getId(), action).header("Authorization", "Bearer assignee")
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CASE_HANDLED_EXTERNALLY"))
                .andExpect(jsonPath("$.message").value("Handled in PIF. Act from there."));
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(task.getAssignee());
        assertThat(tasks.getVariables(task.getId())).isEqualTo(variables);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_audit_event WHERE task_id=? AND event_type='TASK_COMPLETED'",
                Long.class, task.getId())).isZero();
    }

    private MockHttpServletRequestBuilder assign(Task task, String role, String assignee) {
        return put("/api/v1/tasks/{id}/assignee", task.getId()).header("Authorization", "Bearer " + role)
                .contentType("application/json").content(json(Map.of("assignee", assignee)));
    }

    private Task start(String action, Map<String, Object> origin, String attributes) {
        String key = key();
        String xml = BpmnFixtures.reusableUserTask(key, "Review order").replace("<bpmn:userTask ",
                "<bpmn:userTask app:userTaskAction='" + action + "' " + attributes + " ");
        publish(key, WorkflowType.MAIN, xml);
        var task = tasks.createTaskQuery().processInstanceId(startProcess(key, origin)).singleResult();
        tasks.setAssignee(task.getId(), ASSIGNEE);
        return tasks.createTaskQuery().taskId(task.getId()).singleResult();
    }

    private String startProcess(String key, Map<String, Object> origin) {
        return executions.start(new StartProcessRequest(key, 1, key, origin, ExecutionOrigin.CASE, key)).processInstanceId();
    }

    private UUID publish(String key, WorkflowType type, String xml) {
        var draft = definitions.create(new CreateWorkflowRequest(key, key, type, null), "test");
        var id = draft.definition().id();
        definitions.saveDraft(id, new SaveDraftRequest(xml, draft.draft().lockVersion()), "test");
        definitions.publish(id, "test");
        return id;
    }

    private static String json(Map<String, Object> body) {
        return new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(body).toString();
    }

    private static String key() {
        return "caseProof" + UUID.randomUUID().toString().replace("-", "");
    }
}
