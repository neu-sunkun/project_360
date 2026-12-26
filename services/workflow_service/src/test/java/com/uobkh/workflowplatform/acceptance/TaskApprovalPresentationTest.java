package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.groupvoting.GroupVotingService;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import java.util.Date;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.UserTask;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskApprovalPresentationTest {
    private static com.uobkh.workflowplatform.serviceoperation.CaseOrigin internalCaseOrigin() {
        var origin = mock(com.uobkh.workflowplatform.serviceoperation.CaseOrigin.class);
        when(origin.of(org.mockito.ArgumentMatchers.nullable(String.class))).thenReturn(
                new com.uobkh.workflowplatform.serviceoperation.CaseOrigin.Origin(null, null));
        return origin;
    }

    static final String OWNER="entra-11111111-1111-4111-8111-111111111111-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    Task task;
    UserTask element;
    GroupVotingService voting;
    WorkflowTaskService service;
    @BeforeEach void setup() {
        var tasks=mock(TaskService.class); var query=mock(TaskQuery.class); task=mock(Task.class);
        when(tasks.createTaskQuery()).thenReturn(query); when(query.taskId("task")).thenReturn(query);
        when(query.singleResult()).thenReturn(task); when(task.getId()).thenReturn("task");
        when(task.getAssignee()).thenReturn(OWNER); when(task.getCreateTime()).thenReturn(new Date());
        when(task.getProcessDefinitionId()).thenReturn("definition"); when(task.getTaskDefinitionKey()).thenReturn("approval");
        when(tasks.getIdentityLinksForTask("task")).thenReturn(java.util.List.of());
        var repository=mock(RepositoryService.class);var model=mock(BpmnModel.class);element=new UserTask();
        when(repository.getBpmnModel("definition")).thenReturn(model);when(model.getFlowElement("approval")).thenReturn(element);
        voting=mock(GroupVotingService.class);
        var access=mock(com.uobkh.workflowplatform.access.WorkflowCaseAccess.class);
        var root=mock(org.flowable.engine.history.HistoricProcessInstance.class);
        when(task.getProcessInstanceId()).thenReturn("process");when(root.getReferenceType()).thenReturn("API");
        when(access.root("process")).thenReturn(root);
        var hintDelegation=mock(com.uobkh.workflowplatform.delegation.DelegationService.class);
        when(hintDelegation.taskActions(anyString(),anyString(),anyString())).thenReturn(new com.uobkh.workflowplatform.delegation.DelegationService.TaskActions(true,true));
        service=new WorkflowTaskService(tasks,null,null,null,null,repository,null,hintDelegation,voting,
            new com.uobkh.workflowplatform.workflowtask.application.TaskActionAccess(access,tasks,null,null),null, internalCaseOrigin());

    }
    @AfterEach void reset(){RequestContextHolder.resetRequestAttributes();}
    void viewer(String actor) {
        var request=new MockHttpServletRequest();
        request.setAttribute(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity(actor,"sup"));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
    @Test void onlyTheValidatedAssignedApproverGetsTheHint() {
        assertThat(service.get("task").canApprove()).isFalse();
        viewer(OWNER); assertThat(service.get("task").canApprove()).isTrue();
        viewer("another-user"); assertThat(service.get("task").canApprove()).isFalse();
    }
    @Test void suppliedActorHeadersCannotProduceAnApprovalHint() {
        var request=new MockHttpServletRequest();request.addHeader("X-Actor",OWNER);request.addHeader("X-User-Roles","sup");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        assertThat(service.get("task").canApprove()).isFalse();
    }
    @Test void unassignedAndSuspendedTasksDoNotOfferApproval() {
        viewer(OWNER);when(task.getAssignee()).thenReturn(null);assertThat(service.get("task").canApprove()).isFalse();
        when(task.getAssignee()).thenReturn(OWNER);when(task.isSuspended()).thenReturn(true);
        assertThat(service.get("task").canApprove()).isFalse();
    }
    @Test void nonApprovalTasksDoNotOfferApproval() {
        viewer(OWNER);
        var attribute=new org.flowable.bpmn.model.ExtensionAttribute();attribute.setName("userTaskAction");
        attribute.setNamespace(GroupVotingService.NS);attribute.setValue("REVIEW");element.addAttribute(attribute);
        assertThat(service.get("task").canApprove()).isFalse();
    }
    @Test void groupApprovalsUseTheExistingVoterAuthorizationHint() {
        viewer(OWNER);var group=mock(GroupVotingService.TaskVoting.class);when(voting.taskVoting(eq(task), any())).thenReturn(group);
        assertThat(service.get("task").canApprove()).isFalse();
        when(group.canVote()).thenReturn(true);assertThat(service.get("task").canApprove()).isTrue();
    }
}
