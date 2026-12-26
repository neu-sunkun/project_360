package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.access.WorkflowCaseAccess;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.groupvoting.GroupVotingService;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import java.util.List;
import org.flowable.engine.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CasePageTasksTest {
    private static com.uobkh.workflowplatform.serviceoperation.CaseOrigin internalCaseOrigin() {
        var origin = mock(com.uobkh.workflowplatform.serviceoperation.CaseOrigin.class);
        when(origin.of(org.mockito.ArgumentMatchers.nullable(String.class))).thenReturn(
                new com.uobkh.workflowplatform.serviceoperation.CaseOrigin.Origin(null, null));
        when(origin.ofRoot(org.mockito.ArgumentMatchers.nullable(String.class))).thenReturn(
                new com.uobkh.workflowplatform.serviceoperation.CaseOrigin.Origin(null, null));
        return origin;
    }

    static final String OWNER = "entra-11111111-1111-4111-8111-111111111111-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    static ProcessEngine engine;
    WorkflowTaskService service;
    WorkflowCaseAccess access;
    @BeforeAll static void engine() {
        engine = ProcessEngineConfiguration.createStandaloneInMemProcessEngineConfiguration()
                .setJdbcUrl("jdbc:h2:mem:case_page_tasks;DB_CLOSE_DELAY=-1")
                .setDatabaseSchemaUpdate("true").setAsyncExecutorActivate(false).buildProcessEngine();
        String xml = """
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" targetNamespace="case-page-fixture">
              <process id="pageParent" isExecutable="true">
                <startEvent id="start"/><sequenceFlow id="a" sourceRef="start" targetRef="fork"/>
                <parallelGateway id="fork"/><sequenceFlow id="b" sourceRef="fork" targetRef="parentTask"/>
                <userTask id="parentTask" name="Parent approval" flowable:assignee="%s" xmlns:flowable="http://flowable.org/bpmn"/>
                <sequenceFlow id="c" sourceRef="fork" targetRef="call"/>
                <callActivity id="call" calledElement="pageChild"/>
              </process>
              <process id="pageChild" isExecutable="true">
                <startEvent id="childStart"/><sequenceFlow id="childFlow" sourceRef="childStart" targetRef="childCall"/>
                <callActivity id="childCall" calledElement="pageGrandchild"/>
              </process>
              <process id="pageGrandchild" isExecutable="true">
                <startEvent id="grandchildStart"/><sequenceFlow id="grandchildFlow" sourceRef="grandchildStart" targetRef="childTask"/>
                <userTask id="childTask" name="Child approval" flowable:assignee="%s" xmlns:flowable="http://flowable.org/bpmn"/>
              </process>
            </definitions>
            """.formatted(OWNER, OWNER);
        engine.getRepositoryService().createDeployment().addString("case-page.bpmn20.xml", xml).deploy();
    }
    @AfterAll static void close() { if (engine != null) engine.close(); }
    @BeforeEach void setup() {
        access = mock(WorkflowCaseAccess.class);
        service = new WorkflowTaskService(engine.getTaskService(), engine.getHistoryService(), null, null, null,
                engine.getRepositoryService(), null, null, mock(GroupVotingService.class),
                new com.uobkh.workflowplatform.workflowtask.application.TaskActionAccess(access,engine.getTaskService(),null,null),engine.getManagementService(), internalCaseOrigin());
        ReflectionTestUtils.setField(service, "caseAccess", access);
        when(access.root(anyString())).thenAnswer(invocation -> engine.getHistoryService().createHistoricProcessInstanceQuery().processInstanceId(invocation.getArgument(0)).singleResult());
        ReflectionTestUtils.setField(service, "actionAccess", new com.uobkh.workflowplatform.workflowtask.application.TaskActionAccess(access, engine.getTaskService(), null, null));
        var hintDelegation=mock(com.uobkh.workflowplatform.delegation.DelegationService.class);
        when(hintDelegation.taskActions(anyString(),anyString(),anyString())).thenReturn(new com.uobkh.workflowplatform.delegation.DelegationService.TaskActions(true,true));
        ReflectionTestUtils.setField(service,"delegation",hintDelegation);
        viewer(OWNER);
    }
    @AfterEach void cleanup() { RequestContextHolder.resetRequestAttributes(); }
    void viewer(String actor) {
        var request = new MockHttpServletRequest();
        request.setAttribute(DelegationEntraTokens.Identity.class.getName(), new DelegationEntraTokens.Identity(actor, ""));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
    @Test void nativeQueryIncludesNestedReusableTasksWithoutLoadingDiagrams() {
        String root = engine.getRuntimeService().startProcessInstanceByKey("pageParent").getId();
        when(access.visibleProcess(root)).thenReturn(true);
        var result = service.casePage(List.of(root, root));
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().available()).isTrue();
        assertThat(result.getFirst().tasks()).extracting(task -> task.name()).containsExactlyInAnyOrder("Parent approval", "Child approval");
        assertThat(result.getFirst().tasks()).allMatch(task -> task.canApprove());
        viewer("another-verified-user");
        assertThat(service.casePage(List.of(root)).getFirst().tasks()).noneMatch(task -> task.canApprove());
    }
    @Test void collectionsLoadOriginOnceAcrossTasksOfTheSameRoot() {
        String root = engine.getRuntimeService().startProcessInstanceByKey("pageParent").getId();
        when(access.visibleProcess(root)).thenReturn(true);
        when(access.visibleTask(any())).thenReturn(true);
        var origin = internalCaseOrigin();
        when(origin.rootProcessId(anyString())).thenReturn(root);
        when(origin.ofRoot(root)).thenReturn(new com.uobkh.workflowplatform.serviceoperation.CaseOrigin.Origin("pif-service", "PIF"));
        ReflectionTestUtils.setField(service, "caseOrigin", origin);
        assertThat(service.casePage(List.of(root)).getFirst().tasks()).hasSize(2)
                .allMatch(task -> "PIF".equals(task.externalApplication()));
        verify(origin).ofRoot(root);
        assertThat(service.list(null, null, null).stream().filter(task -> "PIF".equals(task.externalApplication()))).hasSizeGreaterThanOrEqualTo(2);
        verify(origin, times(2)).ofRoot(root);
        verify(origin, never()).of(anyString());
    }

    @Test void deniedRootDoesNotExposeTasksOrPreventAnUnrelatedFreshRoot() {
        String root = engine.getRuntimeService().startProcessInstanceByKey("pageParent").getId();
        when(access.visibleProcess(root)).thenReturn(true);
        var result = service.casePage(List.of("denied", root));
        assertThat(result.getFirst().available()).isFalse();
        assertThat(result.getFirst().tasks()).isEmpty();
        assertThat(result.get(1).available()).isTrue();
        assertThat(result.get(1).tasks()).hasSize(2);
    }
    @Test void accessFailureRemainsUnavailableInsteadOfAnAuthoritativeEmptyList() {
        when(access.visibleProcess("unavailable")).thenThrow(new IllegalStateException("fixture lookup unavailable"));
        var result = service.casePage(List.of("unavailable"));
        assertThat(result.getFirst().available()).isFalse();
        assertThat(result.getFirst().tasks()).isEmpty();
    }
    @Test void rejectsEmptyBlankAndOversizedRequestsBeforeAnyPermissionLookup() {
        assertThatThrownBy(() -> service.casePage(List.of())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.casePage(List.of(""))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.casePage(java.util.Collections.nCopies(101, "root"))).isInstanceOf(ApiException.class);
        verifyNoInteractions(access);
    }
    @Test void oversizedTaskTreeNeverReturnsPartialAuthority() {
        var tasks = mock(TaskService.class);
        var query = mock(org.flowable.task.api.TaskQuery.class, RETURNS_SELF);
        when(tasks.createTaskQuery()).thenReturn(query);
        when(query.listPage(0, 501)).thenReturn(java.util.Collections.nCopies(501, mock(org.flowable.task.api.Task.class)));
        var bounded = new WorkflowTaskService(tasks, engine.getHistoryService(), null, null, null,
                engine.getRepositoryService(), null, null, mock(GroupVotingService.class),
                new com.uobkh.workflowplatform.workflowtask.application.TaskActionAccess(access,engine.getTaskService(),null,null),engine.getManagementService(), internalCaseOrigin());
        ReflectionTestUtils.setField(bounded, "caseAccess", access);
        when(access.visibleProcess("bounded-root")).thenReturn(true);
        var result = bounded.casePage(List.of("bounded-root"));
        assertThat(result.getFirst().available()).isFalse();
        assertThat(result.getFirst().tasks()).isEmpty();
    }
}
