package com.uobkh.workflowplatform.acceptance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.access.WorkflowCaseAccess;
import com.uobkh.workflowplatform.access.WorkflowCaseAccessFilter;
import com.uobkh.workflowplatform.authoring.AuthoringAccess;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import com.uobkh.workflowplatform.decisiondefinition.api.*;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.executionhistory.ExecutionHistoryQueryService;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.api.WorkflowExecutionController;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.HistoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class DecisionFailureAcceptanceTest {
    @Autowired DecisionDefinitionService decisions;
    @Autowired WorkflowDefinitionService workflows;
    @Autowired WorkflowExecutionService executions;
    @Autowired ExecutionHistoryQueryService history;
    @Autowired ExecutionIncidentService incidents;
    @Autowired ExecutionAuditService executionAudit;
    @Autowired HistoryService flowableHistory;
    @Autowired RuntimeService runtime;
    @Autowired TaskService tasks;
    @Autowired com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService commands;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test void returnsAnActionableApiErrorAndDurableIncidentWithoutStartingAProcess() throws Exception {
        String key = createWorkflow("\"REVIEW\"");
        var mvc = MockMvcBuilders.standaloneSetup(new WorkflowExecutionController(executions, history, null, null, publisherAccess()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        for (boolean missing : List.of(true, false)) {
            String business = "no-match-" + UUID.randomUUID();
            String trace = UUID.randomUUID().toString();
            var request = new StartProcessRequest(key, 1, business, missing
                    ? Map.of("privatePayload", "secret-value") : Map.of("requestAmount", 1, "privatePayload", "secret-value"), ExecutionOrigin.TEST, null);
            var response = mvc.perform(publisherStart().contentType("application/json")
                    .requestAttr("traceId", trace).content(new ObjectMapper().writeValueAsString(request)))
                    .andReturn().getResponse();
            assertThat(response.getStatus()).isEqualTo(400);
            var error = new ObjectMapper().readTree(response.getContentAsString());
            assertThat(error.path("code").asText()).isEqualTo("DECISION_NO_MATCH");
            assertThat(error.path("traceId").asText()).isEqualTo(trace);
            assertThat(error.path("message").asText()).contains("Amount routing", "version 1", "Determine route",
                    "Check the decision input mappings").doesNotContain("secret-value");
            if (missing) assertThat(error.path("message").asText()).contains("Missing workflow variables: requestAmount");
            else assertThat(error.path("message").asText()).doesNotContain("Missing workflow variables");
            assertThat(runtime.createProcessInstanceQuery().processInstanceBusinessKey(business).count()).isZero();
            var incident = incidents.global(null, null, "PROCESS_START", 0, 100).items().stream()
                    .filter(item -> business.equals(item.businessKey())).findFirst().orElseThrow();
            assertThat(incident.errorCode()).isEqualTo("DECISION_NO_MATCH");
            assertThat(incident.safeMessage()).contains("Determine route").doesNotContain("secret-value");
            assertThat(incident.lastTraceId()).isEqualTo(trace);
        }
    }

    @Test void permitsAMatchedRuleWithABlankOutput() {
        String key = createWorkflow("");
        var instance = executions.start(new StartProcessRequest(key, 1, null, Map.of("requestAmount", 200)));
        try {
            assertThat(instance.variables()).containsKey("routing").containsEntry("routing", null);
            assertThat(tasks.createTaskQuery().processInstanceId(instance.processInstanceId()).count()).isEqualTo(1);
        } finally {
            runtime.deleteProcessInstance(instance.processInstanceId(), "test cleanup");
        }
    }

    @Test void reportsEvaluationFailureWithoutExposingEngineExceptions() throws Exception {
        String key = createWorkflow("null");
        var mvc = MockMvcBuilders.standaloneSetup(new WorkflowExecutionController(executions, history, null, null, publisherAccess()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var response = mvc.perform(publisherStart().contentType("application/json")
                .content(new ObjectMapper().writeValueAsString(
                        new StartProcessRequest(key, 1, null, Map.of("requestAmount", 200), ExecutionOrigin.TEST, null))))
                .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(400);
        var error = new ObjectMapper().readTree(response.getContentAsString());
        assertThat(error.path("code").asText()).isEqualTo("DECISION_EVALUATION_FAILED");
        assertThat(error.path("message").asText()).contains("Amount routing", "Determine route")
                .doesNotContain("FlowableException", "could not create result variable", "200");
    }

    @Test void publicStartRequiresTestOriginAndBothPublisherAndSuperadminRoles() throws Exception {
        String key = createWorkflow("\"REVIEW\"");
        var mapper = new ObjectMapper();
        for (var roles : List.of(List.<String>of(), List.of("workflow-publisher"), List.of("superadmin"))) {
                var controller = new WorkflowExecutionController(executions, history, null, null,
                        authoringAccess(roles));
                var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
                for (var origin : ExecutionOrigin.values()) {
                    String business = "origin-" + UUID.randomUUID();
                    var request = new StartProcessRequest(key, 1, business, Map.of("requestAmount", 200), origin, "123");
                    var response = mvc.perform(publisherStart().header("X-User-Roles", "workflow-publisher,superadmin")
                            .contentType("application/json").content(mapper.writeValueAsString(request))).andReturn().getResponse();
                    assertThat(response.getStatus()).isEqualTo(403);
                    assertThat(mapper.readTree(response.getContentAsString()).path("code").asText())
                            .isEqualTo(origin == ExecutionOrigin.TEST ? "AUTHORING_FORBIDDEN" : "PROCESS_ORIGIN_FORBIDDEN");
                    assertThat(runtime.createProcessInstanceQuery().processInstanceBusinessKey(business).count()).isZero();
                }
        }
    }

    @Test void publishedTestRejectsCaseOriginVariables() throws Exception {
        String key = createWorkflow("\"REVIEW\"");
        var controller = new WorkflowExecutionController(executions, history, null, null, publisherAccess());
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
        var mapper = new ObjectMapper();

        for (String variable : List.of("caseSource", "caseApplication")) {
            String business = "protected-origin-" + UUID.randomUUID();
            var request = new StartProcessRequest(key, 1, business, Map.of("requestAmount", 200, variable, "forged"),
                    ExecutionOrigin.TEST, "published");
            mvc.perform(publisherStart().contentType("application/json").content(mapper.writeValueAsString(request)))
                    .andExpect(status().isBadRequest())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                            .value("RESERVED_WORKFLOW_VARIABLE"));
            assertThat(runtime.createProcessInstanceQuery().processInstanceBusinessKey(business).count()).isZero();
        }
    }

    private static AuthoringAccess publisherAccess() {
        return authoringAccess(List.of("workflow-publisher", "superadmin"));
    }

    private static AuthoringAccess authoringAccess(List<String> roles) {
        var rbac = mock(WorkbenchRbac.class);
        when(rbac.caseSession("tester", "test-session")).thenReturn(new WorkbenchRbac.CaseSession("test-session", true, 0));
        when(rbac.context("tester")).thenReturn(new WorkbenchRbac.Context("tester", roles, List.of()));
        return new AuthoringAccess(rbac, mock(DelegationEntraTokens.class));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder publisherStart() {
        return post("/api/v1/process-instances")
                .requestAttr(DelegationEntraTokens.Identity.class.getName(), new DelegationEntraTokens.Identity("tester", ""))
                .header("X-Session-Id", "test-session");
    }

    @Test void review2PublicLastTaskCompletionPersistsProcessAudit() throws Exception {
        String key=createWorkflow("\"REVIEW\"");
        String process=executions.start(new StartProcessRequest(key,1,"audit-"+UUID.randomUUID(),Map.of("requestAmount",200)),"owner",null).processInstanceId();
        var task=tasks.createTaskQuery().processInstanceId(process).singleResult();tasks.setAssignee(task.getId(),"owner");
        var mvc=MockMvcBuilders.standaloneSetup(new com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController(commands))
            .setControllerAdvice(new GlobalExceptionHandler()).build();
        var identity=new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity("owner","");
        var response=mvc.perform(post("/api/v1/tasks/"+task.getId()+"/complete").requestAttr(identity.getClass().getName(),identity)
            .contentType("application/json").content("{\"variables\":{}}" )).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_audit_event WHERE process_instance_id=? AND event_type='PROCESS_COMPLETED'",Long.class,process)).isOne();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"owner", "tester"})
    void publishedTestAllowsAssigneeAndStarterAndRejectsOtherOrigins(String completer) throws Exception {
        String key=createWorkflow("\"REVIEW\"", "owner");
        var controller=new WorkflowExecutionController(executions,history,null,null,publisherAccess());
        var rbac = mock(WorkbenchRbac.class);
        for (String actor : List.of("owner", "outsider")) {
            when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor, List.of(), List.of()));
        }
        when(rbac.context("tester")).thenReturn(new WorkbenchRbac.Context("tester", List.of("superadmin", "workflow-publisher"), List.of()));
        var access = new WorkflowCaseAccess(tasks, flowableHistory, rbac,
                mock(com.uobkh.workflowplatform.groupvoting.CaseCreatorClient.class), executionAudit);
        var mvc=MockMvcBuilders.standaloneSetup(controller,new com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController(commands))
            .setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(new WorkflowCaseAccessFilter(rbac, access, tasks, flowableHistory)).build();
        var mapper=new ObjectMapper();
        var request=new StartProcessRequest(key,1,"published-test-"+UUID.randomUUID(),Map.of("requestAmount",200),ExecutionOrigin.TEST,"run-name");
        var response=mvc.perform(publisherStart().header("X-Actor","spoofed-actor").contentType("application/json").content(mapper.writeValueAsString(request))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        String process=mapper.readTree(response.getContentAsString()).path("processInstanceId").asText();
        try {
            var task=tasks.createTaskQuery().processInstanceId(process).singleResult();
            assertThat(task.getAssignee()).isEqualTo("owner");
            assertThat(executionAudit.startedByVerifiedPublisher(process, "tester")).isTrue();
            assertThat(executionAudit.startedByVerifiedPublisher(process, "spoofed-actor")).isFalse();
            String taskPath = "/api/v1/tasks/" + task.getId();
            String identityAttribute = DelegationEntraTokens.Identity.class.getName();
            var outsider = new DelegationEntraTokens.Identity("outsider", "");
            mvc.perform(get(taskPath).requestAttr(identityAttribute, outsider)).andExpect(status().isNotFound());
            mvc.perform(post(taskPath + "/complete").requestAttr(identityAttribute, outsider)
                    .contentType("application/json").content("{\"variables\":{}}")).andExpect(status().isNotFound());
            mvc.perform(get(taskPath).requestAttr(identityAttribute, new DelegationEntraTokens.Identity("owner", "")))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/v1/process-instances/" + process)
                    .requestAttr(identityAttribute, new DelegationEntraTokens.Identity("owner", ""))).andExpect(status().isOk());
            mvc.perform(post(taskPath + "/complete").requestAttr(identityAttribute, new DelegationEntraTokens.Identity(completer, ""))
                    .contentType("application/json").content("{\"variables\":{}}")).andExpect(status().isNoContent());
            assertThat(tasks.createTaskQuery().processInstanceId(process).count()).isZero();
            for (var origin : List.of(ExecutionOrigin.CASE, ExecutionOrigin.API)) {
                var forbidden = new StartProcessRequest(key, 1, "forbidden-" + UUID.randomUUID(),
                        Map.of("requestAmount", 200), origin, "123");
                var rejected = mvc.perform(publisherStart().contentType("application/json")
                        .content(mapper.writeValueAsString(forbidden))).andReturn().getResponse();
                assertThat(rejected.getStatus()).isEqualTo(403);
                assertThat(mapper.readTree(rejected.getContentAsString()).path("code").asText())
                        .isEqualTo("PROCESS_ORIGIN_FORBIDDEN");
                assertThat(runtime.createProcessInstanceQuery().processInstanceBusinessKey(forbidden.businessKey()).count()).isZero();
            }
            for(String reference:List.of("draft:"+UUID.randomUUID()+":r1"," Draft:forged ")) {
                var forged=new StartProcessRequest(key,1,"forged-"+UUID.randomUUID(),Map.of("requestAmount",200),ExecutionOrigin.TEST,reference);
                assertThat(mvc.perform(publisherStart().contentType("application/json").content(mapper.writeValueAsString(forged))).andReturn().getResponse().getStatus()).isEqualTo(403);
                assertThat(runtime.createProcessInstanceQuery().processInstanceBusinessKey(forged.businessKey()).count()).isZero();
            }
        } finally {
            if (runtime.createProcessInstanceQuery().processInstanceId(process).count() != 0) {
                runtime.deleteProcessInstance(process,"disposable published-test acceptance cleanup");
            }
        }
    }

    @Test void legacyAndRecoveredTestStartsDoNotGrantAccessToTheRecordedActor() {
        String key = createWorkflow("\"REVIEW\"");
        var rbac = mock(WorkbenchRbac.class);
        when(rbac.context("spoofed-actor")).thenReturn(new WorkbenchRbac.Context("spoofed-actor", List.of(), List.of()));
        when(rbac.context("operator")).thenReturn(new WorkbenchRbac.Context("operator", List.of("superadmin"), List.of()));
        var access = new WorkflowCaseAccess(tasks, flowableHistory, rbac,
                mock(com.uobkh.workflowplatform.groupvoting.CaseCreatorClient.class), executionAudit);
        var legacyRequest = new StartProcessRequest(key, 1, null, Map.of("requestAmount", 200), ExecutionOrigin.TEST, null);
        var legacy = executions.start(legacyRequest, "spoofed-actor", null);
        var recovered = executions.restartFailedStart(legacyRequest, "spoofed-actor", null);
        for (var run : List.of(legacy, recovered)) {
            try {
                String id = run.processInstanceId();
                assertThat(executionAudit.startedBy(id, "spoofed-actor")).isTrue();
                assertThat(access.canView(id, "spoofed-actor")).isFalse();
                assertThat(access.canView(id, "operator")).isTrue();
            } finally {
                runtime.deleteProcessInstance(run.processInstanceId(), "disposable test cleanup");
            }
        }
    }
    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"authoring_test_","AuThOrInG_TeSt_"})
    void r2ReservedWorkflowKeysAreRejectedForCreateAndCopy(String prefix) {
        String key=prefix+UUID.randomUUID().toString().replace("-","");
        var body=new CreateWorkflowRequest("Reserved key",key,WorkflowType.MAIN,null);
        try(var factory=jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(body)).isNotEmpty();
        }
        assertThatThrownBy(()->workflows.create(body,"author")).isInstanceOf(com.uobkh.workflowplatform.common.api.ApiException.class)
            .hasMessageContaining("reserved");
        assertThatThrownBy(()->org.springframework.test.util.ReflectionTestUtils.invokeMethod(workflows,"copyKey",key))
            .isInstanceOf(com.uobkh.workflowplatform.common.api.ApiException.class).hasMessageContaining("reserved");
    }

    private String createWorkflow(String output) {
        return createWorkflow(output, null);
    }

    private String createWorkflow(String output, String assignee) {
        String key = "no_match_" + UUID.randomUUID().toString().replace("-", "");
        var decision = decisions.create(new CreateDecisionRequest("Amount routing", key + "_decision", null), "test");
        String dmn = """
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="defs" name="Amount" namespace="test">
                  <decision id="decision" name="Amount"><decisionTable id="table" hitPolicy="FIRST">
                    <input id="input"><inputExpression id="expression" typeRef="number"><text>amount</text></inputExpression></input>
                    <output id="output" name="route" typeRef="string"/>
                    <rule id="rule"><inputEntry id="in"><text>&gt; 100</text></inputEntry><outputEntry id="out"><text>%s</text></outputEntry></rule>
                  </decisionTable></decision>
                </definitions>
                """.formatted(output);
        decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(dmn, decision.draft().lockVersion()));
        decisions.publish(decision.definition().id(), "test");
        var workflow = workflows.create(new CreateWorkflowRequest("No-match test", key, WorkflowType.MAIN, null), "test");
        String bpmn = """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:app="https://uobkh.example/workflow-platform/bpmn" targetNamespace="test">
                  <bpmn:process id="%s" isExecutable="true">
                    <bpmn:startEvent id="start"/>
                    <bpmn:businessRuleTask id="decisionStep" name="Determine route" app:decisionDefinitionId="%s" app:decisionVersion="1"
                      app:inputMappings="[{&quot;source&quot;:&quot;${requestAmount}&quot;,&quot;target&quot;:&quot;amount&quot;}]"
                      app:outputMappings="[{&quot;source&quot;:&quot;route&quot;,&quot;target&quot;:&quot;routing&quot;}]"/>
                    <bpmn:userTask id="review" name="Review" app:userTaskAction="COMPLETE"%s/>
                    <bpmn:endEvent id="end"/>
                    <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="decisionStep"/>
                    <bpmn:sequenceFlow id="f2" sourceRef="decisionStep" targetRef="review"/>
                    <bpmn:sequenceFlow id="f3" sourceRef="review" targetRef="end"/>
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(key, decision.definition().id(), assignee == null ? "" : " app:assignee=\"" + assignee + "\"");
        workflows.saveDraft(workflow.definition().id(), new SaveDraftRequest(bpmn, workflow.draft().lockVersion()));
        workflows.publish(workflow.definition().id(), "test");
        return key;
    }
}
