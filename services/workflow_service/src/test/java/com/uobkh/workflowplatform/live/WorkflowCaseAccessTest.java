package com.uobkh.workflowplatform.live;
import com.uobkh.workflowplatform.access.*;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentController;
import com.uobkh.workflowplatform.groupvoting.CaseCreatorClient;
import com.uobkh.workflowplatform.workflowexecution.api.DeadLetterJobController;
import com.uobkh.workflowplatform.workflowexecution.api.WorkflowExecutionController;
import com.uobkh.workflowplatform.workflowexecution.application.DeadLetterJobQuery;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import org.flowable.engine.*;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkflowCaseAccessTest{
    @Test void operationsReadsRequireCurrentVerifiedAdministratorRoles() throws Exception {
        var rbac = mock(WorkbenchRbac.class);
        var executions = mock(WorkflowExecutionService.class);
        var incidents = mock(ExecutionIncidentService.class);
        var deadLetters = mock(DeadLetterJobQuery.class);
        var filter = new WorkflowCaseAccessFilter(rbac, null, null, null);
        var mvc = MockMvcBuilders.standaloneSetup(new WorkflowExecutionController(executions, null, null, null, null),
                new ExecutionIncidentController(incidents), new DeadLetterJobController(deadLetters))
                .addFilters(filter).build();
        for (String role : List.of("user", "admin", "superadmin")) {
            when(rbac.identity("Bearer " + role)).thenReturn(new WorkbenchRbac.Context(role, List.of(role), List.of()));
            when(rbac.caseSession(role, "active")).thenReturn(new WorkbenchRbac.CaseSession("active", true, 0));
        }
        var paths = List.of("/api/v1/process-instances", "/api/v1/incidents",
                "/api/v1/incidents/00000000-0000-0000-0000-000000000000", "/api/v1/dead-letter-jobs");
        for (String path : paths) {
            mvc.perform(get(path).header("X-User-Roles", "superadmin")).andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization", "Bearer user").header("X-User-Roles", "superadmin").header("X-Session-Id", "active"))
                    .andExpect(status().isForbidden());
            mvc.perform(head(path).header("Authorization", "Bearer user").header("X-Session-Id", "active"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(executions, incidents, deadLetters);

        for (String path : paths) {
            for (String role : List.of("admin", "superadmin")) {
                mvc.perform(get(path).header("Authorization", "Bearer " + role).header("X-Session-Id", "active")).andExpect(status().isOk());
                mvc.perform(head(path).header("Authorization", "Bearer " + role).header("X-Session-Id", "active")).andExpect(status().isOk());
            }
        }
        var pathVariants = new java.util.ArrayList<>(paths);
        pathVariants.addAll(List.of("/api/v1/process-instances/", "/api/v1/%69ncidents"));
        for (String path : pathVariants) {
            var denied = new MockHttpServletResponse();
            var deniedChain = new MockFilterChain();
            filter.doFilter(new MockHttpServletRequest("GET", path), denied, deniedChain);
            assertThat(denied.getStatus()).isEqualTo(403);
            assertThat(deniedChain.getRequest()).isNull();
            var preflight = new MockHttpServletRequest("OPTIONS", path);
            var optionsChain = new MockFilterChain();
            filter.doFilter(preflight, new MockHttpServletResponse(), optionsChain);
            assertThat(optionsChain.getRequest()).isSameAs(preflight);
        }
        for (String bearer : List.of("Basic fixture", "Bearer ", "Bearer " + "a".repeat(32768))) {
            mvc.perform(get(paths.getFirst()).header("Authorization", bearer)).andExpect(status().isForbidden());
            verify(rbac, never()).identity(bearer);
        }
        when(rbac.caseSession("admin", "revoked")).thenReturn(new WorkbenchRbac.CaseSession("revoked", false, 0));
        for (String path : paths) {
            mvc.perform(get(path).header("Authorization", "Bearer admin")).andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization", "Bearer admin").header("X-Session-Id", " "))
                    .andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization", "Bearer admin").header("X-Session-Id", "revoked"))
                    .andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization", "Bearer admin").header("X-Session-Id", "active"))
                    .andExpect(status().isOk());
        }
    }

    @Test void adminsCanReadOnlyTheAllowedNonCaseRunRoutes() throws Exception {
        var rbac = mock(WorkbenchRbac.class);
        var tasks = mock(TaskService.class);
        var history = mock(HistoryService.class);
        var audit = mock(ExecutionAuditService.class);
        var root = mock(HistoricProcessInstance.class);
        var task = mock(Task.class);
        var taskQuery = mock(TaskQuery.class, RETURNS_SELF);
        when(tasks.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        when(task.getProcessInstanceId()).thenReturn("root");
        var query = mock(HistoricProcessInstanceQuery.class, RETURNS_SELF);
        when(history.createHistoricProcessInstanceQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(root);
        when(root.getId()).thenReturn("root");
        for (String role : List.of("user", "starter", "admin", "superadmin")) {
            when(rbac.context(role)).thenReturn(new WorkbenchRbac.Context(role, List.of(role), List.of()));
        }
        when(audit.startedByVerifiedPublisher("root", "starter")).thenReturn(true);
        var cases = mock(CaseCreatorClient.class);
        var access = new WorkflowCaseAccess(tasks, history, rbac, cases, audit);
        var filter = new WorkflowCaseAccessFilter(rbac, access, tasks, history);
        var mvc = MockMvcBuilders.standaloneSetup(
                        new WorkflowExecutionController(mock(WorkflowExecutionService.class),
                                mock(com.uobkh.workflowplatform.executionhistory.ExecutionHistoryQueryService.class), null, null, null),
                        new WorkflowTaskController(mock(WorkflowTaskService.class)))
                .addFilters(filter).build();
        var paths = List.of("/api/v1/process-instances/root", "/api/v1/process-instances/root/history",
                "/api/v1/process-instances/root/timeline", "/api/v1/process-instances/root/diagram",
                "/api/v1/process-instances/root/incidents", "/api/v1/tasks?processInstanceId=root", "/api/v1/tasks/task");
        var admin = new DelegationEntraTokens.Identity("admin", "");
        String identityAttribute = DelegationEntraTokens.Identity.class.getName();
        for (String origin : List.of("TEST", "API")) {
            when(root.getReferenceType()).thenReturn(origin);
            for (String path : paths) {
                for (String actor : List.of("user", "starter", "admin", "superadmin")) {
                    boolean allowed = actor.equals("superadmin") || origin.equals("TEST") && actor.equals("starter")
                            || actor.equals("admin") && !path.equals("/api/v1/tasks/task");
                    mvc.perform(get(path).header("X-Actor", "starter").header("X-User-Roles", "superadmin")
                                    .requestAttr(DelegationEntraTokens.Identity.class.getName(),
                                            new DelegationEntraTokens.Identity(actor, "")))
                            .andExpect(status().is(allowed ? 200 : 404));
                }
            }
            mvc.perform(head("/api/v1/process-instances/root/history").requestAttr(identityAttribute, admin))
                    .andExpect(status().isOk());
            mvc.perform(post("/api/v1/tasks/task/complete").requestAttr(identityAttribute, admin)
                    .contentType("application/json").content("{\"variables\":{}}")).andExpect(status().isNotFound());
            try {
                var request = new MockHttpServletRequest("GET", "/api/v1/tasks");
                RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
                request.setAttribute(DelegationEntraTokens.Identity.class.getName(), new DelegationEntraTokens.Identity("user", ""));
                assertThat(access.visibleTask(task)).isFalse();
                request.setAttribute(DelegationEntraTokens.Identity.class.getName(), new DelegationEntraTokens.Identity("starter", ""));
                assertThat(access.visibleTask(task)).isEqualTo(origin.equals("TEST"));
                request.setAttribute(identityAttribute, admin);
                assertThat(access.visibleTask(task)).isFalse();
                request.setParameter("processInstanceId", "root");
                var response = new MockHttpServletResponse();
                filter.doFilter(request, response,
                        (incoming, outgoing) -> assertThat(access.visibleTask(task)).isTrue());
                assertThat(response.getStatus()).isEqualTo(200);
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }
        }
        when(root.getReferenceType()).thenReturn("CASE");
        when(root.getReferenceId()).thenReturn("42");
        when(cases.owner("42", null, "admin", "root")).thenReturn(new CaseCreatorClient.Owner(null, "someone", false, true, true));
        when(cases.owner("42", null, null, "root")).thenReturn(new CaseCreatorClient.Owner(null, "someone", false, true, true));
        for (String path : paths) {
            mvc.perform(get(path).requestAttr(identityAttribute, admin)).andExpect(status().isNotFound());
        }
        when(root.getReferenceType()).thenReturn("TEST");
        when(root.getReferenceId()).thenReturn("draft:5d9aa733-52a5-4cc4-abe7-f67d81f9404e:r1");
        when(root.getProcessDefinitionKey()).thenReturn("authoring_test_8eebd0aa2c19423289977c19a23bdf52");
        when(audit.startedBy("root", "draft-starter")).thenReturn(true);
        when(rbac.context("draft-starter")).thenReturn(new WorkbenchRbac.Context("draft-starter", List.of(), List.of()));
        assertThat(access.canView("root", "draft-starter")).isTrue();
        assertThat(access.canView("root", "starter")).isFalse();

        for (String path : paths) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test void testCandidatesUseVerifiedUserAndGroupAssignments() {
        var rbac = mock(WorkbenchRbac.class);
        when(rbac.context("user-candidate")).thenReturn(new WorkbenchRbac.Context("user-candidate", List.of(), List.of()));
        when(rbac.context("group-member")).thenReturn(new WorkbenchRbac.Context("group-member", List.of("admin"),
                List.of(java.util.Map.of("id", "7"))));
        when(rbac.context("outsider")).thenReturn(new WorkbenchRbac.Context("outsider", List.of(), List.of()));
        var tasks = mock(TaskService.class);
        var task = mock(Task.class);
        when(task.getId()).thenReturn("candidate-task");
        when(task.getProcessInstanceId()).thenReturn("root");
        var taskQuery = mock(TaskQuery.class, RETURNS_SELF);
        var candidateQuery = mock(TaskQuery.class, RETURNS_SELF);
        when(tasks.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskCandidateUser("user-candidate")).thenReturn(candidateQuery);
        when(taskQuery.taskCandidateGroupIn(List.of("rbac-7"))).thenReturn(candidateQuery);
        when(candidateQuery.listPage(0, 200)).thenReturn(List.of(task));
        var history = mock(HistoryService.class);
        var historyQuery = mock(HistoricProcessInstanceQuery.class, RETURNS_SELF);
        var root = mock(HistoricProcessInstance.class);
        when(history.createHistoricProcessInstanceQuery()).thenReturn(historyQuery);
        when(historyQuery.singleResult()).thenReturn(root);
        when(root.getId()).thenReturn("root");
        when(root.getReferenceType()).thenReturn("TEST");
        var access = new WorkflowCaseAccess(tasks, history, rbac, mock(CaseCreatorClient.class), mock(ExecutionAuditService.class));
        for (String actor : List.of("user-candidate", "group-member")) {
            assertThat(access.canView("root", actor)).isTrue();
            assertThat(access.canAct("root", actor)).isTrue();
        }
        assertThat(access.canView("root", "outsider")).isFalse();
        assertThat(access.canAct("root", "outsider")).isFalse();
    }

    @Test void taskWritesFailClosedWithoutCurrentAccess() throws Exception {
        var rbac = mock(WorkbenchRbac.class);
        when(rbac.context("user")).thenReturn(new WorkbenchRbac.Context("user", List.of(), List.of()));
        var tasks = mock(TaskService.class);
        var taskQuery = mock(TaskQuery.class, RETURNS_SELF);
        var task = mock(Task.class);
        when(tasks.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        when(task.getProcessInstanceId()).thenReturn("root");
        var history = mock(HistoryService.class);
        var processQuery = mock(HistoricProcessInstanceQuery.class, RETURNS_SELF);
        var root = mock(HistoricProcessInstance.class);
        when(history.createHistoricProcessInstanceQuery()).thenReturn(processQuery);
        when(processQuery.singleResult()).thenReturn(root);
        when(root.getId()).thenReturn("root");
        var access = new WorkflowCaseAccess(tasks, history, rbac, mock(CaseCreatorClient.class), mock(ExecutionAuditService.class));
        var filter = new WorkflowCaseAccessFilter(rbac, access, tasks, history);
        for (String origin : List.of("API", "TEST", "CASE")) {
            when(root.getReferenceType()).thenReturn(origin);
            assertTaskWriteFilters(filter, false);
        }
    }

    private static void assertTaskWriteFilters(WorkflowCaseAccessFilter filter, boolean allowed) throws Exception {
        for (var builder : List.of(post("/api/v1/tasks/task/claim"), post("/api/v1/tasks/task/complete"),
                put("/api/v1/tasks/task/assignee"), put("/api/v1/tasks/task/approval-group"))) {
            var request = builder.requestAttr(DelegationEntraTokens.Identity.class.getName(),
                    new DelegationEntraTokens.Identity("user", "")).buildRequest(new org.springframework.mock.web.MockServletContext());
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertThat(response.getStatus()).isEqualTo(allowed ? 200 : 404);
            assertThat(chain.getRequest()).isEqualTo(allowed ? request : null);
        }
    }

    @Test void failurePathsAreProtectedExceptPostRestarts() throws Exception {
        var rbac = mock(WorkbenchRbac.class);
        var access = mock(WorkflowCaseAccess.class);
        var filter = new WorkflowCaseAccessFilter(rbac, access, null, null);
        for (String path : List.of("/api/v1/process-instances/failures", "/api/v1/process-instances/failures/group-voting",
                "/api/v1/process-instances/failures/job/restart")) {
            var request = new MockHttpServletRequest("GET", path);
            request.setAttribute(DelegationEntraTokens.Identity.class.getName(), new DelegationEntraTokens.Identity("user", ""));
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertThat(response.getStatus()).isEqualTo(404);
            assertThat(chain.getRequest()).isNull();
        }
        verify(access).canViewRun("failures", "user");
        verify(access, times(2)).canView("failures", "user");
        for (String path : List.of("/api/v1/process-instances", "/api/v1/process-instances/failures/job/restart",
                "/api/v1/process-instances/failures/job/restart/")) {
            var request = new MockHttpServletRequest("POST", path);
            var chain = new MockFilterChain();
            filter.doFilter(request, new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).isSameAs(request);
        }
        var obsolete = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/process-instances/failures/job/restart-case"),
                obsolete, new MockFilterChain());
        assertThat(obsolete.getStatus()).isEqualTo(401);
    }

    @Test void authorizationReuseEndsWithTheRequestAndNeverTrustsCallerHeaders(){
        String actor="verified-actor";
        var rbac=mock(WorkbenchRbac.class);
        when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor,List.of("superadmin"),List.of()));
        var access=new WorkflowCaseAccess(mock(TaskService.class),mock(HistoryService.class),rbac,mock(CaseCreatorClient.class),mock(ExecutionAuditService.class));
        try {
            var request=new org.springframework.mock.web.MockHttpServletRequest();
            request.addHeader("X-Actor",actor);request.addHeader("X-User-Roles","superadmin");
            org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));
            assertThat(access.visibleProcess("root")).isFalse();
            request.setAttribute(com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity.class.getName(),new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity(actor,""));
            assertThat(access.visibleProcess("root-a")).isTrue();assertThat(access.visibleProcess("root-b")).isTrue();
            verify(rbac,times(1)).context(actor);
            var next=new org.springframework.mock.web.MockHttpServletRequest();
            next.setAttribute(com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity.class.getName(),new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity(actor,""));
            org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(next));
            when(rbac.context(actor)).thenThrow(new IllegalStateException("fixture revocation"));
            assertThat(access.visibleProcess("root-a")).isFalse();
            assertThat(access.visibleProcess("root-a")).isFalse();
            verify(rbac,times(2)).context(actor);
        } finally {org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();}
    }
    @Test void contextPathStillChecksCaseVisibility() throws Exception {
        var rbac=mock(WorkbenchRbac.class);
        var access=mock(WorkflowCaseAccess.class);
        var filter=new WorkflowCaseAccessFilter(rbac,access,mock(TaskService.class),mock(HistoryService.class));
        var request=new org.springframework.mock.web.MockHttpServletRequest("GET","/workbench/api/v1/process-instances/root");
        request.setContextPath("/workbench");
        request.setAttribute(com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity.class.getName(),
                new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity("outsider",""));
        var response=new org.springframework.mock.web.MockHttpServletResponse();
        var chain=new org.springframework.mock.web.MockFilterChain();
        filter.doFilter(request,response,chain);
        assertThat(response.getStatus()).isEqualTo(404);
        verify(access).canViewRun("root","outsider");
    }
    @Test void currentActionAllowsCaseReadsWithoutDependingOnLegacyCreatorFormat(){
        String actor="entra-11111111-1111-4111-8111-111111111111-22222222-2222-4222-8222-222222222222";
        var tasks=mock(TaskService.class);var history=mock(HistoryService.class);
        var query=mock(org.flowable.task.api.TaskQuery.class,RETURNS_SELF);when(tasks.createTaskQuery()).thenReturn(query);
        var historyQuery=mock(org.flowable.engine.history.HistoricProcessInstanceQuery.class,RETURNS_SELF);when(history.createHistoricProcessInstanceQuery()).thenReturn(historyQuery);
        var rbac=mock(WorkbenchRbac.class);when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor,List.of("reviewer"),List.of()));
        var creator=mock(CaseCreatorClient.class);var task=mock(Task.class);when(task.getId()).thenReturn("task");when(task.getProcessInstanceId()).thenReturn("root");
        var root=mock(HistoricProcessInstance.class);when(root.getId()).thenReturn("root");when(root.getReferenceType()).thenReturn("CASE");when(root.getReferenceId()).thenReturn("42");
        when(historyQuery.singleResult()).thenReturn(root);
        when(query.listPage(0,200)).thenReturn(List.of(task));
        var access=new WorkflowCaseAccess(tasks,history,rbac,creator,mock(ExecutionAuditService.class));
        when(creator.owner("42",null,null,"root")).thenReturn(new CaseCreatorClient.Owner(null,"another-user",false,true,true));
        assertThat(access.canView("root",actor)).isTrue();
        assertThat(access.canAct("root",actor)).isTrue();
        when(creator.owner("42",null,null,"root")).thenReturn(new CaseCreatorClient.Owner(null,"another-user",false,true,false));
        when(creator.owner("42",null,actor,"root")).thenReturn(new CaseCreatorClient.Owner(null,"another-user",false,true,false));
        assertThat(access.canView("root",actor)).isFalse();
        assertThat(access.canAct("root",actor)).isFalse();
        when(creator.owner("42",null,actor,"root")).thenReturn(new CaseCreatorClient.Owner(null,"another-user",true,true,false));
        assertThat(access.canView("root",actor)).isTrue();
        assertThat(access.canAct("root",actor)).isFalse();
        when(creator.owner("42",null,actor,"root")).thenThrow(new IllegalStateException("case lookup unavailable"));
        assertThat(access.canViewWithContext("root",actor,new WorkbenchRbac.Context(actor,List.of("reviewer"),List.of())))
                .isFalse();
    }
}
