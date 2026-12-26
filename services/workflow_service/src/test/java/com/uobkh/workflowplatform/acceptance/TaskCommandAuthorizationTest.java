package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.access.*;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import com.uobkh.workflowplatform.delegation.*;
import com.uobkh.workflowplatform.executionhistory.*;
import com.uobkh.workflowplatform.groupvoting.*;
import com.uobkh.workflowplatform.serviceoperation.CaseOrigin;
import com.uobkh.workflowplatform.workflowexecution.api.WorkflowExecutionController;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowtask.application.*;
import com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController;
import java.util.*;
import org.flowable.engine.*;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TaskCommandAuthorizationTest {
    private static CaseOrigin internalCaseOrigin() {
        var origin = mock(CaseOrigin.class);
        when(origin.of(nullable(String.class))).thenReturn(new CaseOrigin.Origin(null, null));
        when(origin.rootProcessId(anyString())).thenAnswer(call -> call.getArgument(0));
        when(origin.ofRoot(anyString())).thenReturn(new CaseOrigin.Origin(null, null));
        return origin;
    }

    private static final String CREATOR = "entra-11111111-1111-1111-1111-111111111111-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    static ProcessEngine engine;
    WorkflowTaskService service;
    CaseOrigin caseOrigin;
    WorkflowCaseAccess cases;
    CaseCreatorClient creators;
    ApprovalCaseCreators approvalCreators;
    ExecutionAuditService audit;
    DelegationService delegation;
    GroupVotingService voting;
    MockMvc mvc;
    TaskService taskQueries;
    @BeforeAll static void engine() {
        engine=ProcessEngineConfiguration.createStandaloneInMemProcessEngineConfiguration()
            .setJdbcUrl("jdbc:h2:mem:task_commands;DB_CLOSE_DELAY=-1").setDatabaseSchemaUpdate("true")
            .setAsyncExecutorActivate(false).buildProcessEngine();
    }
    @AfterAll static void close(){engine.close();}
    @BeforeEach void setup() {
        cases=mock(WorkflowCaseAccess.class); creators=mock(CaseCreatorClient.class);
        audit=mock(ExecutionAuditService.class); delegation=mock(DelegationService.class); voting=mock(GroupVotingService.class);
        when(cases.root(anyString())).thenAnswer(invocation->engine.getHistoryService().createHistoricProcessInstanceQuery()
            .processInstanceId(invocation.getArgument(0)).singleResult());
        when(creators.creator("1","CASE-1")).thenReturn(CREATOR);
        approvalCreators = new ApprovalCaseCreators(creators, new TrustedCaseCreators(""));
        when(cases.candidateGroups("candidate")).thenReturn(List.of("rbac-reviewers"));
        taskQueries=spy(engine.getTaskService());
        caseOrigin=internalCaseOrigin();
        service=new WorkflowTaskService(taskQueries,engine.getHistoryService(),mock(ExecutionContextResolver.class),
            audit,mock(ExecutionIncidentService.class),engine.getRepositoryService(),mock(com.uobkh.workflowplatform.directory.UserDirectory.class),delegation,voting,new TaskActionAccess(cases,taskQueries,approvalCreators,audit),engine.getManagementService(), caseOrigin);
        ReflectionTestUtils.setField(service,"caseInteractions",mock(com.uobkh.workflowplatform.caseinteraction.CaseInteractionOutbox.class));
        when(delegation.taskActions(anyString(),anyString(),anyString())).thenReturn(new DelegationService.TaskActions(true,true));
        mvc=MockMvcBuilders.standaloneSetup(new WorkflowTaskController(service)).setControllerAdvice(new GlobalExceptionHandler()).build();
    }
    Task task(String action,String origin,String assignee) {return task(action,origin,assignee,true);}
    Task task(String action,String origin,String assignee,boolean personal) {
        return task(action, origin, assignee, personal, "");
    }
    Task serviceBoundTask(String action, String assignee) {
        return task(action, "CASE", assignee, true, " app:delegatedService=\"invoice-service\"");
    }
    private Task task(String action, String origin, String assignee, boolean personal, String extraAttributes) {
        String key=(origin.equals("TEST")&&personal?"authoring_test_":"task")+UUID.randomUUID().toString().replace("-", "");
        String xml="""
          <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:flowable="http://flowable.org/bpmn"
            xmlns:app="https://uobkh.example/workflow-platform/bpmn" targetNamespace="task-auth">
            <process id="%s" isExecutable="true"><startEvent id="start"/>
              <sequenceFlow id="flow" sourceRef="start" targetRef="task"/>
              <userTask id="task" app:userTaskAction="%s"%s/><sequenceFlow id="endFlow" sourceRef="task" targetRef="end"/><endEvent id="end"/>
            </process>
          </definitions>
          """.formatted(key, action, extraAttributes);
        engine.getRepositoryService().createDeployment().addString(key+".bpmn20.xml",xml).deploy();
        var process=engine.getRuntimeService().createProcessInstanceBuilder().processDefinitionKey(key).businessKey("CASE-1")
            .referenceType(origin).referenceId(origin.equals("TEST")?"draft:"+UUID.randomUUID()+":r1":"1").start();
        Task task=engine.getTaskService().createTaskQuery().processInstanceId(process.getId()).singleResult();
        if(assignee!=null)engine.getTaskService().setAssignee(task.getId(),assignee);
        return engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult();
    }
    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder command(Task task,String action,String actor,String roles,String body) {
        var request=(action.equals("assignee")?put("/api/v1/tasks/"+task.getId()+"/assignee"):post("/api/v1/tasks/"+task.getId()+"/"+action));
        return request.contentType(MediaType.APPLICATION_JSON).content(body).header("X-Actor","spoofed").header("X-User-Roles","superadmin")
            .requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity(actor,roles));
    }
    void denied(Task task,String actor,String code) throws Exception {
        mvc.perform(command(task,"complete",actor,"","{\"variables\":{}}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(code));
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(task.getAssignee());
        verify(audit,never()).record(any(),anyString(),any(),any(),any(),any(),any(),any(),any(),any());
        verify(delegation,never()).completed(any(),any(),any(),any());
    }
    @Test void assigneeCompletesOwnTask() throws Exception {
        Task task=task("COMPLETE","API","owner");
        mvc.perform(command(task,"complete","owner","","{\"variables\":{}}" )).andExpect(status().isNoContent());
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult()).isNull();
    }
    @ParameterizedTest @ValueSource(strings={"API","CASE"}) void nonAssigneeCannotComplete(String origin) throws Exception {
        denied(task("COMPLETE",origin,"owner"),"stranger","TASK_NOT_ASSIGNEE");
    }
    @Test void candidateCompletesUnassignedTaskAndIsAudited() throws Exception {
        Task task=task("COMPLETE","API",null); engine.getTaskService().addCandidateGroup(task.getId(),"rbac-reviewers");
        mvc.perform(command(task,"complete","candidate","","{\"variables\":{}}" )).andExpect(status().isNoContent());
        verify(audit).record(any(),eq("TASK_CLAIMED"),any(),eq(task.getId()),eq("candidate"),any(),any(),any(),any(),any());
        verify(audit).record(any(),eq("TASK_COMPLETED"),any(),eq(task.getId()),eq("candidate"),any(),any(),any(),any(),any());
    }
    @Test void nonCandidateCannotCompleteUnassignedTask() throws Exception {denied(task("COMPLETE","API",null),"stranger","TASK_NOT_CANDIDATE");}
    @ParameterizedTest @ValueSource(strings={"APPROVAL","REVIEW"}) void creatorCannotApproveOrReview(String action) throws Exception {
        denied(task(action,"CASE",CREATOR),CREATOR,"TASK_SELF_APPROVAL_FORBIDDEN");
    }
    @Test void creatorCannotApproveSomeoneElsesTask() throws Exception {denied(task("APPROVAL","CASE","owner"),CREATOR,"TASK_SELF_APPROVAL_FORBIDDEN");}
    @Test void creatorMaySubmitInformation() throws Exception {
        Task task=task("SUBMIT_INFORMATION","CASE","creator");
        mvc.perform(command(task,"complete","creator","","{\"variables\":{\"submittedInformation\":\"details\"}}" )).andExpect(status().isNoContent());
    }
    @Test void candidateClaimsForSelf() throws Exception {
        Task task=task("COMPLETE","API",null);engine.getTaskService().addCandidateUser(task.getId(),"candidate");
        mvc.perform(command(task,"claim","candidate","","{\"assignee\":\"candidate\"}" )).andExpect(status().isOk());
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo("candidate");
    }
    @Test void candidateCannotClaimForAnotherUser() throws Exception {
        Task task=task("COMPLETE","API",null);engine.getTaskService().addCandidateUser(task.getId(),"candidate");
        mvc.perform(command(task,"claim","candidate","","{\"assignee\":\"owner\"}" )).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_CLAIM_FOR_OTHER_FORBIDDEN"));
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isNull();
    }
    @Test void nonCandidateCannotClaim() throws Exception {
        Task task=task("COMPLETE","API",null);
        mvc.perform(command(task,"claim","stranger","","{\"assignee\":\"stranger\"}" )).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_NOT_CANDIDATE"));
    }
    @ParameterizedTest @ValueSource(strings={"owner:","admin:superadmin","reviewer:supervisor","reviewer:sup","reviewer:hod"})
    void authorizedUserReassigns(String identity) throws Exception {
        String[] parts=identity.split(":",-1);Task task=task("COMPLETE","API","owner");
        mvc.perform(command(task,"assignee",parts[0],parts[1],"{\"assignee\":\"replacement\"}" )).andExpect(status().isOk());
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo("replacement");
    }
    @ParameterizedTest @ValueSource(strings={"creator","stranger"}) void otherUserCannotReassign(String actor) throws Exception {
        Task task=task("COMPLETE","CASE","owner");
        mvc.perform(command(task,"assignee",actor,"","{\"assignee\":\"replacement\"}" )).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_REASSIGN_FORBIDDEN"));
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo("owner");
    }
    @Test void requestTypeAccessRoutesOnlyAllowReadAndReassignment() throws Exception {
        Task task=task("REVIEW","CASE","owner");
        var rbac=mock(WorkbenchRbac.class);
        when(creators.owner("1","CASE-1",null,task.getProcessInstanceId())).thenReturn(
                new CaseCreatorClient.Owner("CASE-1",CREATOR,false,true,true,"PIF_ORDER"));
        String actor="grant-holder";
        when(creators.owner("1","CASE-1",actor,task.getProcessInstanceId())).thenReturn(
                new CaseCreatorClient.Owner("CASE-1",CREATOR,false,true,true,"PIF_ORDER"));
        var caseAccess=spy(new WorkflowCaseAccess(taskQueries,engine.getHistoryService(),rbac,creators,audit));
        service=new WorkflowTaskService(taskQueries,engine.getHistoryService(),mock(ExecutionContextResolver.class),
                audit,mock(ExecutionIncidentService.class),engine.getRepositoryService(),mock(com.uobkh.workflowplatform.directory.UserDirectory.class),
                delegation,voting,new TaskActionAccess(caseAccess,taskQueries,approvalCreators,audit),engine.getManagementService(), internalCaseOrigin());
        ReflectionTestUtils.setField(service,"caseAccess",caseAccess);
        ReflectionTestUtils.setField(service,"caseInteractions",mock(com.uobkh.workflowplatform.caseinteraction.CaseInteractionOutbox.class));
        var executions=mock(WorkflowExecutionService.class);
        var filter=new WorkflowCaseAccessFilter(rbac,caseAccess,taskQueries,engine.getHistoryService());
        mvc=MockMvcBuilders.standaloneSetup(new WorkflowTaskController(service),
                        new WorkflowExecutionController(executions,null,null,null,null))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(filter).build();
        var identity=new DelegationEntraTokens.Identity(actor,"");
        String path="/api/v1/tasks/"+task.getId();
        String executionPath="/api/v1/process-instances/"+task.getProcessInstanceId();
        for (var grants : List.of(Map.<String,String>of(),Map.of("OTHER","WRITE"))) {
            when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor,List.of(),List.of(),grants));
            mvc.perform(get(path).requestAttr(DelegationEntraTokens.Identity.class.getName(),identity))
                    .andExpect(status().isNotFound());
            mvc.perform(get(executionPath+"/history").requestAttr(DelegationEntraTokens.Identity.class.getName(),identity))
                    .andExpect(status().isNotFound());
            mvc.perform(command(task,"assignee",actor,"","{\"assignee\":\"replacement\"}"))
                    .andExpect(status().isNotFound());
        }
        when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor,List.of(),List.of(),Map.of("PIF_ORDER","READ")));
        mvc.perform(get(path).requestAttr(DelegationEntraTokens.Identity.class.getName(),identity))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canReassign").value(false));
        for (String method : List.of("GET", "HEAD")) {
            var versionRequest = new MockHttpServletRequest(method, executionPath + "/workflow-versions/" + UUID.randomUUID() + "/1");
            versionRequest.setAttribute(DelegationEntraTokens.Identity.class.getName(), identity);
            var chain = new MockFilterChain();
            filter.doFilter(versionRequest, new MockHttpServletResponse(), chain);
            verify(caseAccess).requireVisibleCase(task.getProcessInstanceId(), versionRequest);
            assertThat(chain.getRequest()).isSameAs(versionRequest);
        }
        for (String resource:List.of("history","diagram")) {
            mvc.perform(get(executionPath+"/"+resource).requestAttr(DelegationEntraTokens.Identity.class.getName(),identity))
                    .andExpect(status().isOk());
        }
        verify(executions).history(task.getProcessInstanceId());
        verify(executions).diagram(task.getProcessInstanceId());
        mvc.perform(command(task,"assignee",actor,"","{\"assignee\":\"replacement\"}"))
                .andExpect(status().isNotFound());

        when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor,List.of(),List.of(),Map.of("PIF_ORDER","WRITE")));
        for (boolean bound:List.of(false,true)) {
            var historical=new CaseCreatorClient.Owner("CASE-1",CREATOR,false,bound,false,"PIF_ORDER");
            when(creators.owner("1","CASE-1",null,task.getProcessInstanceId())).thenReturn(historical);
            when(creators.owner("1","CASE-1",actor,task.getProcessInstanceId())).thenReturn(historical);
            mvc.perform(get(path).requestAttr(DelegationEntraTokens.Identity.class.getName(),identity))
                    .andExpect(status().is(bound?200:404));
            mvc.perform(command(task,"assignee",actor,"","{\"assignee\":\"replacement\"}"))
                    .andExpect(status().isNotFound());
        }
        var current=new CaseCreatorClient.Owner("CASE-1",CREATOR,false,true,true,"PIF_ORDER");
        when(creators.owner("1","CASE-1",null,task.getProcessInstanceId())).thenReturn(current);
        when(creators.owner("1","CASE-1",actor,task.getProcessInstanceId())).thenReturn(current);
        mvc.perform(get(path).requestAttr(DelegationEntraTokens.Identity.class.getName(),identity))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canReassign").value(true))
                .andExpect(jsonPath("$.canComplete").value(false));
        mvc.perform(command(task,"claim",actor,"","{\"assignee\":\"grant-holder\"}")).andExpect(status().isNotFound());
        mvc.perform(command(task,"complete",actor,"","{\"variables\":{}}")).andExpect(status().isNotFound());
        mvc.perform(command(task,"complete",actor,"","{\"variables\":{\"approved\":true}}")).andExpect(status().isNotFound());
        mvc.perform(command(task,"assignee",actor,"","{\"assignee\":\"grant-holder\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_REASSIGN_FORBIDDEN"));
        mvc.perform(command(task,"assignee",actor,"","{\"assignee\":\"replacement\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assignee").value("replacement"));
        taskQueries.addCandidateUser(task.getId(),actor);
        mvc.perform(command(task,"assignee",actor,"","{\"assignee\":\"grant-holder\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assignee").value(actor));
        when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor,List.of("superadmin"),List.of()));
        mvc.perform(command(task,"assignee",actor,"superadmin","{\"assignee\":\"replacement\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assignee").value("replacement"));
    }
    @Test void externalAdminCannotReassignDelegationManagedTask() throws Exception {
        String actor = "grant-holder";
        Task task = externalReviewTask(actor, "admin", "WRITE");
        when(delegation.taskActions(task.getId(), actor, "admin"))
                .thenReturn(new DelegationService.TaskActions(false, false));
        doThrow(new ApiException(HttpStatus.CONFLICT, "DELEGATION_MANAGED_TASK", "Cover is active"))
                .when(delegation).guardTask(task.getId(), actor, null, "admin", true);

        mvc.perform(externalTaskDetail(task, actor, "admin"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canReassign").value(false));
        mvc.perform(command(task, "assignee", actor, "admin", "{\"assignee\":\"replacement\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DELEGATION_MANAGED_TASK"));
        assertThat(taskQueries.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo("owner");
    }

    @Test void externalNonAdminCannotReassignWithRequestTypeWriteGrant() throws Exception {
        String actor = "grant-holder";
        Task task = externalReviewTask(actor, "supervisor", "WRITE");

        mvc.perform(externalTaskDetail(task, actor, "supervisor"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canReassign").value(false));
        mvc.perform(command(task, "assignee", actor, "supervisor", "{\"assignee\":\"replacement\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_REASSIGN_FORBIDDEN"));
        assertThat(taskQueries.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo("owner");
    }

    @Test void externalAdminWithReadGrantCannotReassign() throws Exception {
        String actor = "grant-holder";
        Task task = externalReviewTask(actor, "admin", "READ");

        mvc.perform(externalTaskDetail(task, actor, "admin"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canReassign").value(false));
        mvc.perform(command(task, "assignee", actor, "admin", "{\"assignee\":\"replacement\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"));
        assertThat(taskQueries.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo("owner");
    }

    private Task externalReviewTask(String actor, String role, String grant) {
        Task task = task("REVIEW", "CASE", "owner");
        String processId = task.getProcessInstanceId();
        when(caseOrigin.of(processId)).thenReturn(new CaseOrigin.Origin("pif-service", "PIF", true));
        var rbac = mock(WorkbenchRbac.class);
        when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor, List.of(role), List.of(), Map.of("PIF_ORDER", grant)));
        var owner = new CaseCreatorClient.Owner("CASE-1", CREATOR, false, true, true, "PIF_ORDER");
        when(creators.owner("1", "CASE-1", null, processId)).thenReturn(owner);
        var caseAccess = new WorkflowCaseAccess(taskQueries, engine.getHistoryService(), rbac, creators, audit);
        ReflectionTestUtils.setField(service, "caseAccess", caseAccess);
        mvc = MockMvcBuilders.standaloneSetup(new WorkflowTaskController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new WorkflowCaseAccessFilter(rbac, caseAccess, taskQueries, engine.getHistoryService())).build();
        return task;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder externalTaskDetail(
            Task task, String actor, String role) {
        return get("/api/v1/tasks/{id}", task.getId())
                .requestAttr(DelegationEntraTokens.Identity.class.getName(), new DelegationEntraTokens.Identity(actor, role));
    }

    @Test void approvalAssigneeRemainsReadOnly() throws Exception {
        Task task=task("APPROVAL","API","owner");
        mvc.perform(command(task,"assignee","admin","superadmin","{\"assignee\":\"replacement\"}" )).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_ASSIGNEE_READ_ONLY"));
    }
    @ParameterizedTest
    @ValueSource(strings = {"APPROVAL", "REVIEW"})
    void serviceBoundApprovalsAndReviewsRejectClaimsAndReassignment(String action) throws Exception {
        Task assigned = serviceBoundTask(action, "owner");
        for (var actor : Map.of("owner", "", "supervisor", "supervisor").entrySet()) {
            mvc.perform(command(assigned, "assignee", actor.getKey(), actor.getValue(), "{\"assignee\":\"replacement\"}"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_SERVICE_BOUND"))
                    .andExpect(jsonPath("$.message").value("This task is completed through its owning service and cannot be reassigned"));
        }
        assertThat(taskQueries.createTaskQuery().taskId(assigned.getId()).singleResult().getAssignee()).isEqualTo("owner");

        Task unassigned = serviceBoundTask(action, null);
        taskQueries.addCandidateUser(unassigned.getId(), "candidate");
        mvc.perform(command(unassigned, "claim", "candidate", "", "{\"assignee\":\"candidate\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_SERVICE_BOUND"))
                .andExpect(jsonPath("$.message").value("This task is completed through its owning service and cannot be reassigned"));
        assertThat(taskQueries.createTaskQuery().taskId(unassigned.getId()).singleResult().getAssignee()).isNull();
        verifyNoInteractions(audit, delegation, voting);
    }

    @ParameterizedTest
    @CsvSource({"APPROVAL,false", "REVIEW,false", "COMPLETE,true"})
    void serviceBoundTasksStayVisibleAndRejectAssigneeCompletion(String action, boolean canReassign) throws Exception {
        Task task = serviceBoundTask(action, "owner");
        denied(task, "owner", "TASK_SERVICE_BOUND");
        verifyNoInteractions(creators);

        ReflectionTestUtils.setField(service, "caseAccess", cases);
        when(cases.visibleProcess(task.getProcessInstanceId())).thenReturn(true);
        when(cases.canAct(task.getProcessInstanceId(), "owner")).thenReturn(true);
        var viewer = new DelegationEntraTokens.Identity("owner", "");
        String identityKey = DelegationEntraTokens.Identity.class.getName();
        mvc.perform(get("/api/v1/tasks/{id}", task.getId()).requestAttr(identityKey, viewer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(task.getId()))
                .andExpect(jsonPath("$.canApprove").value(false)).andExpect(jsonPath("$.canComplete").value(false))
                .andExpect(jsonPath("$.canReassign").value(canReassign));
        mvc.perform(get("/api/v1/tasks/case-page").param("processInstanceIds", task.getProcessInstanceId())
                        .requestAttr(identityKey, viewer))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].available").value(true))
                .andExpect(jsonPath("$[0].tasks[0].id").value(task.getId()))
                .andExpect(jsonPath("$[0].tasks[0].canApprove").value(false))
                .andExpect(jsonPath("$[0].tasks[0].canComplete").value(false))
                .andExpect(jsonPath("$[0].tasks[0].canReassign").value(canReassign));
    }

    @Test void serviceBoundGeneralTaskRetainsClaimAndReassignment() throws Exception {
        Task task = serviceBoundTask("COMPLETE", null);
        taskQueries.addCandidateUser(task.getId(), "candidate");
        mvc.perform(command(task, "claim", "candidate", "", "{\"assignee\":\"candidate\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assignee").value("candidate"));
        mvc.perform(command(task, "assignee", "supervisor", "supervisor", "{\"assignee\":\"replacement\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assignee").value("replacement"));
    }
    @Test void superadminCannotCompleteForSomeoneElse() throws Exception {
        Task task=task("COMPLETE","API","owner");
        mvc.perform(command(task,"complete","admin","superadmin","{\"variables\":{}}" )).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_NOT_ASSIGNEE"));
    }
    @Test void testerMayClaimForChosenAssigneeAndComplete() throws Exception {
        Task task=task("APPROVAL","TEST",null);when(audit.starter(task.getProcessInstanceId())).thenReturn("tester");
        mvc.perform(command(task,"claim","tester","","{\"assignee\":\"test-approver\"}" )).andExpect(status().isOk())
            .andExpect(jsonPath("$.canApprove").value(true)).andExpect(jsonPath("$.canComplete").value(true)).andExpect(jsonPath("$.canReassign").value(false));
        mvc.perform(get("/api/v1/tasks/"+task.getId()).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("stranger","")))
            .andExpect(jsonPath("$.canApprove").value(false)).andExpect(jsonPath("$.canComplete").value(false)).andExpect(jsonPath("$.canReassign").value(false));
        mvc.perform(command(task,"complete","stranger","","{\"variables\":{\"approved\":true}}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_NOT_ASSIGNEE"));
        mvc.perform(command(task,"complete","tester","","{\"variables\":{\"approved\":true}}" )).andExpect(status().isNoContent());
        verifyNoInteractions(creators);
    }
    @Test void anotherTesterCannotUseTestException() throws Exception {denied(task("APPROVAL","TEST","selected"),"stranger","TASK_NOT_ASSIGNEE");}
    @Test void unavailableCreatorFailsClosed() throws Exception {
        when(creators.creator("1","CASE-1")).thenThrow(new IllegalStateException("unavailable"));
        denied(task("APPROVAL","CASE","owner"),"owner","TASK_CREATOR_UNAVAILABLE");
    }
    @Test void responseFlagsRespectActorAndAction() throws Exception {
        Task task=task("APPROVAL","CASE",CREATOR);
        mvc.perform(get("/api/v1/tasks/"+task.getId()).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity(CREATOR,"")))
            .andExpect(jsonPath("$.canApprove").value(false)).andExpect(jsonPath("$.canComplete").value(false)).andExpect(jsonPath("$.canReassign").value(false));
        Task normal=task("COMPLETE","API","owner");
        for(String actor:List.of("owner","stranger","supervisor")) {
            mvc.perform(get("/api/v1/tasks/"+normal.getId()).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity(actor,actor.equals("supervisor")?"sup":"")))
                .andExpect(jsonPath("$.canComplete").value(actor.equals("owner"))).andExpect(jsonPath("$.canReassign").value(!actor.equals("stranger")));
        }
        Task candidate=task("APPROVAL","API",null);engine.getTaskService().addCandidateGroup(candidate.getId(),"rbac-reviewers");
        mvc.perform(get("/api/v1/tasks/"+candidate.getId()).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("candidate","")))
            .andExpect(jsonPath("$.canApprove").value(true)).andExpect(jsonPath("$.canComplete").value(true));
    }
    @Test void invalidCompletionRollsBackAutomaticClaim() throws Exception {
        Task task=task("COMPLETE","API",null);engine.getTaskService().addCandidateUser(task.getId(),"candidate");
        mvc.perform(command(task,"complete","candidate","","{\"variables\":{\"taskAction\":\"APPROVAL\"}}"))
            .andExpect(status().isBadRequest());
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isNull();
        verify(delegation,never()).completed(any(),any(),any(),any());
    }
    @Test void responseHintsRespectDelegationValidation() throws Exception {
        Task task=task("REVIEW","API","owner");
        when(delegation.taskActions(task.getId(),"owner","")).thenReturn(new DelegationService.TaskActions(false,false));
        mvc.perform(get("/api/v1/tasks/"+task.getId()).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("owner","")))
            .andExpect(jsonPath("$.canComplete").value(false)).andExpect(jsonPath("$.canReassign").value(false));
    }
    @Test void concurrentReassignmentInvalidatesEarlierCompletionAuthority() throws Exception {
        Task task=task("APPROVAL","CASE","owner");
        when(voting.vote(any(),anyMap(),eq("owner"))).thenAnswer(invocation -> {
            var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
            try { executor.submit(() -> engine.getTaskService().setAssignee(task.getId(),"new-owner")).get(); }
            finally { executor.shutdown(); }
            return false;
        });
        assertThatThrownBy(() -> service.complete(task.getId(),Map.of("approved",true),"owner",null,null,""))
            .isInstanceOf(org.flowable.common.engine.api.FlowableOptimisticLockingException.class);
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo("new-owner");
    }
    @Test void creatorExclusionUsesReusableChildRoot() throws Exception {
        Task task=task("REVIEW","API",CREATOR);
        var root=mock(org.flowable.engine.history.HistoricProcessInstance.class);
        when(root.getReferenceType()).thenReturn("CASE");when(root.getReferenceId()).thenReturn("1");when(root.getBusinessKey()).thenReturn("CASE-1");
        when(cases.root(task.getProcessInstanceId())).thenReturn(root);
        denied(task,CREATOR,"TASK_SELF_APPROVAL_FORBIDDEN");
    }
    @Test void candidateNamingUsesCurrentRbacMembership() {
        var rbac=mock(WorkbenchRbac.class);
        String actor="entra-11111111-1111-4111-8111-111111111111-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
        when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor,List.of(),List.of(Map.of("id","local-id","entra_object_id","entra-id"))));
        var access=new WorkflowCaseAccess(engine.getTaskService(),engine.getHistoryService(),rbac,creators,audit);
        assertThat(access.candidateGroups(actor)).containsExactly("rbac-local-id","entra-id","entra-group-11111111-1111-4111-8111-111111111111-entra-id");
    }
    @ParameterizedTest @ValueSource(strings={"%61bsent","missing"}) void encodedOrUnknownTaskFailsClosed(String id) throws Exception {
        Task task=task("COMPLETE","API","owner");var rbac=mock(WorkbenchRbac.class);
        var filtered=MockMvcBuilders.standaloneSetup(new WorkflowTaskController(service)).setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(new WorkflowCaseAccessFilter(rbac,cases,engine.getTaskService(),engine.getHistoryService())).build();
        String encoded=id.equals("missing")?id:"%"+Integer.toHexString(task.getId().charAt(0))+task.getId().substring(1);
        filtered.perform(post(java.net.URI.create("/api/v1/tasks/"+encoded+"/complete")).contentType(MediaType.APPLICATION_JSON).content("{\"variables\":{}}")
            .requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("owner","")))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"));
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult()).isNotNull();
    }
    ExecutionAuditService realAudit(String process,String... actors) {
        var data=new org.springframework.jdbc.datasource.DriverManagerDataSource("jdbc:h2:mem:audit"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");
        var jdbc=new org.springframework.jdbc.core.JdbcTemplate(data);
        jdbc.execute("CREATE SCHEMA application");jdbc.execute("CREATE TABLE application.execution_audit_event(process_instance_id VARCHAR,event_type VARCHAR,actor VARCHAR,source VARCHAR)");
        for(String actor:actors)jdbc.update("INSERT INTO application.execution_audit_event VALUES (?,'PROCESS_STARTED',?,'API')",process,actor);
        return new ExecutionAuditService(jdbc,new com.fasterxml.jackson.databind.ObjectMapper(),java.time.Clock.systemUTC());
    }
    @Test void review1ForgedTestRootHasNoTesterAuthorityWithRealAudit() throws Exception {
        Task task=task("APPROVAL","TEST","owner",false);
        var stored=realAudit(task.getProcessInstanceId(),"attacker");
        assertThat(stored.startedBy(task.getProcessInstanceId(),"attacker")).isTrue();
        assertThat(stored.startedByVerifiedPublisher(task.getProcessInstanceId(),"attacker")).isFalse();
        ReflectionTestUtils.setField(service,"actionAccess",new TaskActionAccess(cases,engine.getTaskService(),approvalCreators,stored));
        mvc.perform(command(task,"complete","attacker","","{\"variables\":{\"approved\":true}}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_NOT_ASSIGNEE"));
    }
    @Test void review2LastTaskCompletionAuditsProcessCompleted() throws Exception {
        Task task=task("COMPLETE","API","owner");
        mvc.perform(command(task,"complete","owner","","{\"variables\":{}}" )).andExpect(status().isNoContent());
        verify(audit).record(any(),eq("PROCESS_COMPLETED"),isNull(),isNull(),eq("owner"),eq("ENGINE"),eq("COMPLETED"),any(),any(),any());
    }
    @Test void review3RoutineDenialsAndValidationDoNotLogErrors() throws Exception {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger("org.flowable.common.engine.impl.interceptor.CommandContext");
        var capture=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();capture.start();logger.addAppender(capture);
        try {
            denied(task("COMPLETE","API","owner"),"stranger","TASK_NOT_ASSIGNEE");
            Task task=task("COMPLETE","API","owner");
            mvc.perform(command(task,"complete","owner","","{\"variables\":{\"taskAction\":\"APPROVAL\"}}" )).andExpect(status().isBadRequest());
            assertThat(capture.list).noneMatch(event->event.getLevel()==ch.qos.logback.classic.Level.ERROR);
        } finally {logger.detachAppender(capture);}
    }
    @Test void review4CreatorLookupPrecedesDelegationGuard() throws Exception {
        Task task=task("APPROVAL","CASE","owner");
        mvc.perform(command(task,"complete","owner","","{\"variables\":{\"approved\":true}}" )).andExpect(status().isNoContent());
        var order=inOrder(creators,delegation);order.verify(creators).creator("1","CASE-1");order.verify(delegation).guardTask(task.getId(),"owner",null,"",false);
    }
    @ParameterizedTest @ValueSource(strings={"sup","superadmin"}) void review6SupervisorCannotTakeOverUnlessCandidate(String roles) throws Exception {
        for(String selected:List.of("supervisor"," supervisor ")) {
            Task task=task("COMPLETE","API","owner");
            mvc.perform(command(task,"assignee","supervisor",roles,"{\"assignee\":\""+selected+"\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_REASSIGN_FORBIDDEN"));
            engine.getTaskService().addCandidateUser(task.getId(),"supervisor");
            mvc.perform(command(task,"assignee","supervisor",roles,"{\"assignee\":\""+selected+"\"}" )).andExpect(status().isOk());
        }
    }
    @Test void review7UnverifiedRoleHeaderCannotReassign() throws Exception {
        Task task=task("COMPLETE","API","owner");
        mvc.perform(put("/api/v1/tasks/"+task.getId()+"/assignee").header("X-Actor","stranger").header("X-User-Roles","superadmin")
            .contentType(MediaType.APPLICATION_JSON).content("{\"assignee\":\"other\"}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_REASSIGN_FORBIDDEN"));
    }
    @Test void review8NonEntraGroupsDoNotUseTenantSubstring() {
        var rbac=mock(WorkbenchRbac.class);
        when(rbac.context("local-alice")).thenReturn(new WorkbenchRbac.Context("local-alice",List.of(),List.of(Map.of("id","id","entra_object_id","group"))));
        assertThat(new WorkflowCaseAccess(engine.getTaskService(),engine.getHistoryService(),rbac,creators,audit).candidateGroups("local-alice"))
            .containsExactly("rbac-id","group");
    }
    @Test void review9DuplicateStartActorsAgreeAndConflictsDeny() {
        assertThat(realAudit("root","tester","tester").startedBy("root","tester")).isTrue();
        assertThat(realAudit("root","tester","other").startedBy("root","tester")).isFalse();
        assertThat(realAudit("root").startedBy("root","tester")).isFalse();
    }
    @Test void review10AutoClaimDoesNotBuildDiscardedTaskResponse() throws Exception {
        Task task=task("APPROVAL","CASE",null);engine.getTaskService().addCandidateUser(task.getId(),"candidate");
        mvc.perform(command(task,"complete","candidate","","{\"variables\":{\"approved\":true}}" )).andExpect(status().isNoContent());
        verify(voting,never()).taskVoting(any());
    }
    @Test void review11InvisibleAndUnknownTasksHaveIdenticalErrors() throws Exception {
        Task task=task("COMPLETE","CASE","owner");var rbac=mock(WorkbenchRbac.class);
        var filtered=MockMvcBuilders.standaloneSetup(new WorkflowTaskController(service)).setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(new WorkflowCaseAccessFilter(rbac,cases,engine.getTaskService(),engine.getHistoryService())).build();
        for(String id:List.of(task.getId(),"absent")) {
            filtered.perform(post("/api/v1/tasks/"+id+"/complete").contentType(MediaType.APPLICATION_JSON).content("{\"variables\":{}}")
                .requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("stranger","")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TASK_NOT_FOUND")).andExpect(jsonPath("$.message").value("Task not found"));
        }
    }

    String parallelCase() {
        String key="cached"+UUID.randomUUID().toString().replace("-","");
        String xml="""
          <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:f="http://flowable.org/bpmn" xmlns:app="https://uobkh.example/workflow-platform/bpmn" targetNamespace="cache">
          <process id="%s" isExecutable="true"><startEvent id="s"/><sequenceFlow id="a" sourceRef="s" targetRef="fork"/><parallelGateway id="fork"/>
          <sequenceFlow id="b" sourceRef="fork" targetRef="approval"/><userTask id="approval" f:assignee="owner" app:userTaskAction="APPROVAL"/>
          <sequenceFlow id="c" sourceRef="fork" targetRef="review"/><userTask id="review" f:assignee="owner" app:userTaskAction="REVIEW"/>
          </process></definitions>
          """.formatted(key);
        engine.getRepositoryService().createDeployment().addString(key+".bpmn20.xml",xml).deploy();
        return engine.getRuntimeService().createProcessInstanceBuilder().processDefinitionKey(key).businessKey("CASE-1").referenceType("CASE").referenceId("1").start().getId();
    }
    @Test void review5CreatorAndAncestryAreCachedWithinRequestOnly() throws Exception {
        String process=parallelCase();
        var history=spy(engine.getHistoryService());
        var access=new WorkflowCaseAccess(engine.getTaskService(),history,mock(WorkbenchRbac.class),creators,audit);
        ReflectionTestUtils.setField(service,"actionAccess",new TaskActionAccess(access,engine.getTaskService(),approvalCreators,audit));
        for(int request=1;request<=2;request++) {
            mvc.perform(get("/api/v1/tasks").param("processInstanceId",process).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("owner","")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
            verify(creators,times(request)).creator("1","CASE-1");
            verify(history,times(request)).createHistoricProcessInstanceQuery();
        }
    }
    @Test void review9TestOriginAgreesWithDelegationAndStarterIsCached() throws Exception {
        Task task=task("APPROVAL","TEST","test-approver");when(audit.starter(task.getProcessInstanceId())).thenReturn("tester");
        var root=cases.root(task.getProcessInstanceId());
        assertThat(ExecutionDefinitions.origin(root)).isEqualTo(new DelegationExecutionContext(engine.getHistoryService()).resolve(task.getProcessInstanceId()).origin()).isEqualTo("TEST");
        mvc.perform(get("/api/v1/tasks/"+task.getId()).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("tester","")))
            .andExpect(jsonPath("$.canComplete").value(true)).andExpect(jsonPath("$.canReassign").value(false));
        verify(audit,times(1)).starter(task.getProcessInstanceId());
    }

    @Test void onlyTrustedServiceAndPersonCreatorsAreUsable(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        String key = "task-auth-synthetic-case-service-key-0001";
        var keyFile = directory.resolve("case.key");
        java.nio.file.Files.writeString(keyFile, key);
        var creator=new java.util.concurrent.atomic.AtomicReference<String>("service:pif-service");
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1/internal/cases/1",exchange->{
            if (!key.equals(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"))) {
                exchange.sendResponseHeaders(403, -1); exchange.close(); return;
            }
            byte[] body=("{\"caseNumber\":\"CASE-1\",\"createdBy\":\""+creator.get()+"\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,body.length);
            try(var output=exchange.getResponseBody()){output.write(body);}
        });server.start();
        var client=new CaseCreatorClient("http://127.0.0.1:"+server.getAddress().getPort());
        ReflectionTestUtils.setField(client, "caseKeyFile", keyFile.toString());
        var list = directory.resolve("creators.json");
        java.nio.file.Files.writeString(list, "[]");
        var realCreators = new ApprovalCaseCreators(client, new TrustedCaseCreators(list.toString()));
        ReflectionTestUtils.setField(service,"actionAccess",new TaskActionAccess(cases,engine.getTaskService(),realCreators,audit));
        try {
            denied(task("APPROVAL","CASE","owner"),"owner","TASK_CREATOR_NOT_TRUSTED");
            java.nio.file.Files.writeString(list, "[\"service:pif-service\"]");
            for(String id:List.of("service:pif-service","local-alice")) {
                creator.set(id);assertThat(client.creator("1","CASE-1")).isEqualTo(id);
                Task task=task("APPROVAL","CASE","owner");
                mvc.perform(command(task,"complete","owner","","{\"variables\":{\"approved\":true}}" )).andExpect(status().isNoContent());
            }
            java.nio.file.Files.writeString(list, "[]");
            creator.set("service:pif-service");
            Task removed = task("APPROVAL","CASE","owner");
            mvc.perform(command(removed,"complete","owner","","{\"variables\":{}}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_CREATOR_NOT_TRUSTED"));
            for (String invalid : List.of("arbitrary-creator", "local-invalid:creator", " ")) {
                creator.set(invalid);
                Task malformed = task("APPROVAL","CASE","owner");
                mvc.perform(command(malformed,"complete","owner","","{\"variables\":{}}"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_CREATOR_NOT_TRUSTED"))
                    .andExpect(jsonPath("$.message").value("Case creator is not a trusted person or service"));
            }
            assertThatThrownBy(()->client.creator("1","WRONG")).isInstanceOf(IllegalArgumentException.class);
        } finally {server.stop(0);}
        Task task=task("REVIEW","CASE","owner");
        mvc.perform(command(task,"complete","owner","","{\"variables\":{}}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_CREATOR_UNAVAILABLE"));
        assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult()).isNotNull();
    }

    @ParameterizedTest
    @CsvSource({
        "app:assignee, ${senderEntraId}",
        "flowable:assignee, ${ senderEntraId.trim() }",
        "app:candidateGroup, ${senderEntraId}",
        "flowable:candidateGroups, ${senderEntraId}",
        "flowable:candidateUsers, #{senderEntraId}"
    })
    void earlierTaskCannotChangeAssignmentVariables(String attribute, String expression) throws Exception {
        String inactiveAppAssignment = "flowable:assignee".equals(attribute) ? " app:assignee=\"${\"" : "";
        Task earlier = beforeAssignmentStep("<userTask id=\"later\" %s=\"%s\"%s/>"
                .formatted(attribute, expression, inactiveAppAssignment), Map.of("senderEntraId", CREATOR));
        rejectsAssignmentVariable(earlier, "senderEntraId");
        assertThat(engine.getRuntimeService().getVariable(earlier.getProcessInstanceId(),"senderEntraId")).isEqualTo(CREATOR);

        mvc.perform(command(earlier,"complete","owner","","{\"variables\":{\"senderEntraIdNote\":\"detail\",\"trim\":\"unrelated\"}}"))
            .andExpect(status().isNoContent());
        assertThat(engine.getTaskService().createTaskQuery().processInstanceId(earlier.getProcessInstanceId()).singleResult().getTaskDefinitionKey())
            .isEqualTo("later");
    }

    @ParameterizedTest @ValueSource(strings={"reviewers", "${'reviewers'}"})
    void multiInstanceCollectionAndElementVariableAreProtected(String collection) throws Exception {
        Task earlier = beforeAssignmentStep("""
                <userTask id="later" flowable:assignee="${member}">
                  <multiInstanceLoopCharacteristics flowable:collection="%s" flowable:elementVariable="member"/>
                </userTask>
                """.formatted(collection), Map.of("reviewers", List.of(CREATOR)));
        rejectsAssignmentVariable(earlier, "reviewers");
        rejectsAssignmentVariable(earlier, "member");
    }

    @Test void enclosingMultiInstanceCollectionIsProtected() throws Exception {
        Task earlier = beforeAssignmentStep("""
                <subProcess id="later">
                  <multiInstanceLoopCharacteristics flowable:collection="#{reviewers}" flowable:elementVariable="member"/>
                  <startEvent id="reviewStart"/>
                  <userTask id="nestedReview" flowable:assignee="${member}"/>
                  <endEvent id="reviewEnd"/>
                  <sequenceFlow id="assignReview" sourceRef="reviewStart" targetRef="nestedReview"/>
                  <sequenceFlow id="finishReview" sourceRef="nestedReview" targetRef="reviewEnd"/>
                </subProcess>
                """, Map.of("reviewers", List.of(CREATOR)));
        rejectsAssignmentVariable(earlier, "reviewers");
    }

    @Test void malformedActiveAssignmentFailsClosed() throws Exception {
        Task earlier = beforeAssignmentStep("<userTask id=\"later\" flowable:assignee=\"#{\"/>", Map.of());
        rejectsAssignmentVariable(earlier, "unrelated");
        assertThat(engine.getTaskService().createTaskQuery().taskId(earlier.getId()).count()).isOne();
    }

    private Task beforeAssignmentStep(String later, Map<String, Object> variables) {
        String key = "assignment" + UUID.randomUUID().toString().replace("-", "");
        String xml = """
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:flowable="http://flowable.org/bpmn"
              xmlns:app="https://uobkh.example/workflow-platform/bpmn" targetNamespace="task-auth">
              <process id="%s" isExecutable="true">
                <startEvent id="start"/>
                <userTask id="earlier" flowable:assignee="owner" app:userTaskAction="COMPLETE"/>
                %s
                <sequenceFlow id="f1" sourceRef="start" targetRef="earlier"/>
                <sequenceFlow id="f2" sourceRef="earlier" targetRef="later"/>
              </process>
            </definitions>
            """.formatted(key, later);
        engine.getRepositoryService().createDeployment().addString(key+".bpmn20.xml",xml).deploy();
        var process = engine.getRuntimeService().startProcessInstanceByKey(key, variables);
        return engine.getTaskService().createTaskQuery().processInstanceId(process.getId()).singleResult();
    }

    private void rejectsAssignmentVariable(Task earlier, String variable) throws Exception {
        mvc.perform(command(earlier,"complete","owner","","{\"variables\":{\""+variable+"\":\"replacement\"}}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ASSIGNEE_VARIABLE_PROTECTED"));
    }
    @Test void review1And9SharedOriginRequiresTestDefinitionAndDraftReference() {
        var root=mock(org.flowable.engine.history.HistoricProcessInstance.class);
        when(root.getReferenceType()).thenReturn("TEST");when(root.getProcessDefinitionKey()).thenReturn(ExecutionDefinitions.testKey(UUID.randomUUID()));
        when(root.getReferenceId()).thenReturn("draft:"+UUID.randomUUID()+":r1");assertThat(ExecutionDefinitions.origin(root)).isEqualTo("TEST");
        when(root.getReferenceId()).thenReturn("123");assertThat(ExecutionDefinitions.origin(root)).isEqualTo("UNKNOWN");
        when(root.getReferenceId()).thenReturn("draft:"+UUID.randomUUID()+":r1");when(root.getProcessDefinitionKey()).thenReturn("real_main");
        assertThat(ExecutionDefinitions.origin(root)).isEqualTo("UNKNOWN");
    }

    @Test void review12TesterApprovalReassignHintMatchesReadOnlyCommand() throws Exception {
        Task task=task("APPROVAL","TEST","test-approver");when(audit.starter(task.getProcessInstanceId())).thenReturn("tester");
        mvc.perform(get("/api/v1/tasks/"+task.getId()).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("tester","")))
            .andExpect(jsonPath("$.canApprove").value(true)).andExpect(jsonPath("$.canComplete").value(true)).andExpect(jsonPath("$.canReassign").value(false));
        mvc.perform(command(task,"assignee","tester","","{\"assignee\":\"another-test-user\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_ASSIGNEE_READ_ONLY"));
    }

    @Test void r2CreatorFailuresAreCachedPerRootAndRequest() throws Exception {
        String process=parallelCase();when(creators.creator("1","CASE-1")).thenThrow(new IllegalStateException("outage"));
        for(int request=1;request<=2;request++) {
            mvc.perform(get("/api/v1/tasks").param("processInstanceId",process).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("owner","")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].canComplete").value(false)).andExpect(jsonPath("$[1].canComplete").value(false));
            verify(creators,times(request)).creator("1","CASE-1");
        }
    }
    @Test void r2HintsReadDelegationAndIdentityLinksOncePerTask() throws Exception {
        Task task=task("REVIEW","API",null);engine.getTaskService().addCandidateUser(task.getId(),"owner");
        mvc.perform(get("/api/v1/tasks/"+task.getId()).requestAttr(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("owner","sup")))
            .andExpect(jsonPath("$.canComplete").value(true)).andExpect(jsonPath("$.canReassign").value(true));
        verify(taskQueries,times(1)).getIdentityLinksForTask(task.getId());
        long reads=mockingDetails(delegation).getInvocations().stream().filter(call->Set.of("canActTask","taskActions").contains(call.getMethod().getName())).count();
        assertThat(reads).isEqualTo(1);
    }
    @Test void r2MissingHistoryIsNotCachedAcrossEngineFlush() {
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));
        try {
            var history=mock(HistoryService.class);var query=mock(org.flowable.engine.history.HistoricProcessInstanceQuery.class,RETURNS_SELF);
            var found=mock(org.flowable.engine.history.HistoricProcessInstance.class);
            when(history.createHistoricProcessInstanceQuery()).thenReturn(query);when(query.singleResult()).thenReturn(null,found);
            var access=new WorkflowCaseAccess(engine.getTaskService(),history,mock(WorkbenchRbac.class),creators,audit);
            assertThat(access.root("new-child")).isNull();assertThat(access.root("new-child")).isSameAs(found);
            verify(query,times(2)).singleResult();
        } finally {org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();}
    }
    @ParameterizedTest @ValueSource(strings={"reserved","approved","taskAction","information"})
    void r2InvalidCompletionRecordsIncidentWithoutErrorLogging(String kind) throws Exception {
        Task task=task(kind.equals("information")?"SUBMIT_INFORMATION":"COMPLETE","API","owner");
        Map<String,Object> variables=switch(kind) {
            case "reserved" -> Map.of(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE,Map.of());
            case "approved" -> Map.of("approved",true);
            case "taskAction" -> Map.of("taskAction","APPROVAL");
            default -> Map.of();
        };
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger("org.flowable.common.engine.impl.interceptor.CommandContext");
        var capture=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();capture.start();logger.addAppender(capture);
        try {
            mvc.perform(command(task,"complete","owner","",new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("variables",variables))))
                .andExpect(status().isBadRequest());
            var incidents=(ExecutionIncidentService)ReflectionTestUtils.getField(service,"incidentService");
            verify(incidents).record(argThat(input->input.errorCode().equals("TASK_COMPLETION_FAILED")&&input.taskId().equals(task.getId())));
            assertThat(capture.list).noneMatch(event->event.getLevel()==ch.qos.logback.classic.Level.ERROR);
            assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult()).isNotNull();
        } finally {logger.detachAppender(capture);}
    }
    @Test void r2DependenciesAreConstructorInjectedAndIdentityHasNoIgnoredRolesArgument() throws Exception {
        for(String name:List.of("actionAccess","managementService")) {
            var field=WorkflowTaskService.class.getDeclaredField(name);
            assertThat(java.lang.reflect.Modifier.isFinal(field.getModifiers())).isTrue();
            assertThat(field.getAnnotation(org.springframework.beans.factory.annotation.Autowired.class)).isNull();
            assertThat(Arrays.asList(WorkflowTaskService.class.getConstructors()[0].getParameterTypes())).contains(field.getType());
        }
        assertThat(Arrays.stream(TaskActionAccess.class.getDeclaredMethods()).filter(method->method.getName().equals("identity")))
            .allMatch(method->method.getParameterCount()==1);
    }
    @Test void r2SharedEntraActorPredicatePreservesCanonicalFormat() {
        String actor="entra-11111111-1111-4111-8111-111111111111-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
        assertThat((Boolean)ReflectionTestUtils.invokeMethod(DelegationEntraTokens.class,"isActor",actor)).isTrue();
        for(String invalid:List.of("service:pif-service","local-alice",actor.toUpperCase(java.util.Locale.ROOT),"entra-short"))
            assertThat((Boolean)ReflectionTestUtils.invokeMethod(DelegationEntraTokens.class,"isActor",invalid)).isFalse();
    }

}
