package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.authoring.*;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.*;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import java.util.*;
import org.flowable.engine.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import static org.assertj.core.api.Assertions.*;
import static com.uobkh.workflowplatform.authoring.PersonalDraftService.Kind.WORKFLOW;

@SpringBootTest @ActiveProfiles("test")
class PersonalDraftTestsAcceptanceTest {
    @Autowired PersonalDraftService drafts;
    @Autowired PersonalDraftTests tests;
    @Autowired WorkflowDefinitionService workflows;
    @Autowired WorkflowExecutionService executions;
    @Autowired ExecutionContextResolver contexts;
    @Autowired ExecutionDefinitions executionDefinitions;
    @Autowired RepositoryService repository;
    @Autowired RuntimeService runtime;
    @Autowired TaskService tasks;
    @Autowired JdbcClient jdbc;
    final AuthoringAccess.Actor owner=new AuthoringAccess.Actor("test-owner",true,false);
    final AuthoringAccess.Actor publisher=new AuthoringAccess.Actor("test-publisher",false,true);
    final List<UUID> fixtureDefinitions=new ArrayList<>();
    @AfterEach void removeOnlyThisTestsNativeDeployments() {
        for(var definition:fixtureDefinitions)for(var deployment:repository.createDeploymentQuery().deploymentKey(ExecutionDefinitions.testKey(definition)).list())
            repository.deleteDeployment(deployment.getId(),true);
    }
    record Fixture(WorkflowDetailResponse workflow,PersonalDraftService.Snapshot submitted) {}
    private Fixture submitted(boolean published) {
        var w=workflows.create(new CreateWorkflowRequest("Review test",null,WorkflowType.MAIN,null),"original-author");
        var id=w.definition().id();
        fixtureDefinitions.add(id);
        if(published) {
            workflows.saveDraft(id,new SaveDraftRequest(BpmnFixtures.reusableUserTask(w.definition().key(),"Published original"),w.draft().lockVersion()),"original-author");
            workflows.publish(id,"original-publisher");
        }
        var draft=drafts.open(WORKFLOW,id,owner);
        var saved=drafts.save(WORKFLOW,id,owner,BpmnFixtures.reusableUserTask(w.definition().key(),"Review-only task"),draft.draft().revision());
        return new Fixture(w,drafts.submit(WORKFLOW,id,owner,new PersonalDraftService.Command(saved.draft().revision(),"Review the changed approval")));
    }
    @Test void runsExactSubmittedXmlWithoutPublishingAndKeepsHistoryDiagramAndFilteringUsable() throws Exception {
        var f=submitted(true);var id=f.workflow().definition().id();var draft=f.submitted().draft();
        long versions=jdbc.sql("SELECT count(*) FROM application.workflow_version WHERE workflow_definition_id=:id").param("id",id).query(Long.class).single();
        String process=tests.start(id,draft.id(),draft.revision(),f.submitted().contentSha256(),publisher,"REVIEW-TEST",Map.of("amount",1500));
        var instance=runtime.createProcessInstanceQuery().processInstanceId(process).singleResult();
        assertThat(instance.getReferenceType()).isEqualTo("TEST");
        assertThat(instance.getReferenceId()).isEqualTo("draft:"+draft.id()+":r"+draft.revision());
        try(var model=repository.getProcessModel(instance.getProcessDefinitionId())) {
            assertThat(new String(model.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).contains("Review-only task").doesNotContain("Published original");
        }
        assertThat(executionDefinitions.require(instance.getProcessDefinitionId()).xml()).isEqualTo(draft.content());
        assertThat(contexts.resolve(process).workflowVersion()).isZero();
        assertThat(executions.get(process).currentActivities()).anyMatch(a->a.activityName().equals("Review-only task"));
        assertThat(executions.diagram(process).bpmnXml()).contains("Review-only task");
        assertThat(executions.list(f.workflow().definition().key(),null,null,ExecutionOrigin.TEST,null,null,false,0,25).items())
            .anyMatch(item->process.equals(item.processInstanceId())&&item.workflowVersion()==0);
        assertThat(workflows.get(id).definition().latestPublishedVersion()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM application.workflow_version WHERE workflow_definition_id=:id").param("id",id).query(Long.class).single()).isEqualTo(versions);
        assertThat(drafts.mine(WORKFLOW,id,owner).draft().revision()).isEqualTo(draft.revision());
        assertThat(drafts.mine(WORKFLOW,id,owner).draft().state()).isEqualTo("SUBMITTED");
        tasks.complete(tasks.createTaskQuery().processInstanceId(process).singleResult().getId());
        assertThat(executions.get(process).status()).isEqualTo("COMPLETED");
        assertThat(executions.diagram(process).bpmnXml()).contains("Review-only task");
    }
    @Test void canTestTheFirstSubmissionBeforeAnyPublishedVersionExists() {
        var f=submitted(false);var draft=f.submitted().draft();
        String process=tests.start(f.workflow().definition().id(),draft.id(),draft.revision(),f.submitted().contentSha256(),publisher,null,Map.of());
        assertThat(executions.get(process).workflowVersion()).isZero();
        assertThat(workflows.get(f.workflow().definition().id()).definition().latestPublishedVersion()).isNull();
    }
    @Test void staleHashRevisionAndReservedVariablesCannotDeployOrStartAnything() {
        var f=submitted(false);var id=f.workflow().definition().id();var draft=f.submitted().draft();
        long before=repository.createDeploymentQuery().deploymentKey(ExecutionDefinitions.testKey(id)).count();
        assertThatThrownBy(()->tests.start(id,draft.id(),draft.revision(),"a".repeat(64),publisher,null,Map.of())).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->tests.start(id,draft.id(),draft.revision()-1,f.submitted().contentSha256(),publisher,null,Map.of())).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->tests.start(id,draft.id(),draft.revision(),f.submitted().contentSha256(),publisher,null,Map.of(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE,Map.of()))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->tests.start(id,draft.id(),draft.revision(),f.submitted().contentSha256(),owner,null,Map.of())).isInstanceOf(ApiException.class);
        assertThat(repository.createDeploymentQuery().deploymentKey(ExecutionDefinitions.testKey(id)).count()).isEqualTo(before);
    }
    @Test void repeatedTestsReuseOnlyTheSameImmutableDraftDeployment() {
        var f=submitted(false);var id=f.workflow().definition().id();var draft=f.submitted().draft();
        var first=tests.start(id,draft.id(),draft.revision(),f.submitted().contentSha256(),publisher,null,Map.of());
        var second=tests.start(id,draft.id(),draft.revision(),f.submitted().contentSha256(),publisher,null,Map.of());
        assertThat(first).isNotEqualTo(second);
        assertThat(repository.createDeploymentQuery().deploymentKey(ExecutionDefinitions.testKey(id)).count()).isEqualTo(1);
        assertThat(runtime.createProcessInstanceQuery().processInstanceId(first).singleResult().getProcessDefinitionId())
            .isEqualTo(runtime.createProcessInstanceQuery().processInstanceId(second).singleResult().getProcessDefinitionId());
    }
    @Test void engineStartFailureRollsBackTheIsolatedDeployment() {
        var w=workflows.create(new CreateWorkflowRequest("Failed draft test",null,WorkflowType.MAIN,null),"original-author");
        var id=w.definition().id();fixtureDefinitions.add(id);var opened=drafts.open(WORKFLOW,id,owner);
        String xml=BpmnFixtures.userTaskWithFailingGateway(w.definition().key(),"Unused")
            .replaceAll("(?s)<bpmn:userTask\\b.*?</bpmn:userTask>","")
            .replace("<bpmn:outgoing>toTask</bpmn:outgoing>","<bpmn:outgoing>toGateway</bpmn:outgoing>")
            .replaceAll("<bpmn:sequenceFlow id=\"toTask\"[^>]*/>","")
            .replace("sourceRef=\"approvalTask\"","sourceRef=\"start\"");
        var saved=drafts.save(WORKFLOW,id,owner,xml,opened.draft().revision());
        var submitted=drafts.submit(WORKFLOW,id,owner,new PersonalDraftService.Command(saved.draft().revision(),"Test failure rollback"));
        assertThatThrownBy(()->tests.start(id,submitted.draft().id(),submitted.draft().revision(),submitted.contentSha256(),publisher,null,Map.of())).isInstanceOf(RuntimeException.class);
        assertThat(repository.createDeploymentQuery().deploymentKey(ExecutionDefinitions.testKey(id)).count()).isZero();
        assertThat(drafts.mine(WORKFLOW,id,owner).draft().state()).isEqualTo("SUBMITTED");
    }
}
