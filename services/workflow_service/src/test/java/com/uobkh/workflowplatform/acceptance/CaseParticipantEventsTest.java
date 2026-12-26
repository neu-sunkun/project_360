package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.caseinteraction.*;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import java.util.Map;
import java.util.List;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={
        "spring.datasource.url=jdbc:h2:mem:participant-events;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("test")
class CaseParticipantEventsTest {
    static final String ALICE="entra-11111111-1111-4111-8111-111111111111-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    static final String BOB="entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    static final String CAROL="entra-11111111-1111-4111-8111-111111111111-cccccccc-cccc-4ccc-8ccc-cccccccccccc";
    static final String GROUP="rbac-33333333-3333-4333-8333-333333333333";
    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired TaskService tasks;
    @Autowired org.flowable.engine.RuntimeService runtime;
    @Autowired org.flowable.engine.RepositoryService engineDefinitions;
    @Autowired org.flowable.engine.ManagementService management;
    @Autowired org.flowable.engine.HistoryService history;
    @Autowired com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService commands;
    @Autowired CaseParticipantProjection projection;
    @Autowired CaseInteractionOutbox outbox;
    @Autowired JdbcClient db;
    @Autowired PlatformTransactionManager transactions;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.uobkh.workflowplatform.access.WorkbenchRbac rbac;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.uobkh.workflowplatform.directory.UserDirectory directory;

    @Test void actualClaimReassignmentReleaseAndCompletionProjectCandidateVisibility() {
        String key="participant-reassignment";
        var definition=definitions.create(new CreateWorkflowRequest(key,key,WorkflowType.MAIN,null),"tester");
        var xml=BpmnFixtures.reusableUserTask(key,"Case task").replace("<bpmn:userTask ","<bpmn:userTask app:userTaskAction=\"COMPLETE\" ");
        definitions.saveDraft(definition.definition().id(),new SaveDraftRequest(xml,definition.draft().lockVersion()),"tester");
        definitions.publish(definition.definition().id(),"tester");
        when(rbac.context(BOB)).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(
                BOB,List.of(),List.of(Map.of("id",GROUP.substring(5)))));
        for (long caseId : new long[]{151,152,153}) {
            var root=executions.start(new StartProcessRequest(key,1,"REASSIGN-"+caseId,Map.of(),ExecutionOrigin.CASE,Long.toString(caseId))).processInstanceId();
            String task=tasks.createTaskQuery().processInstanceId(root).singleResult().getId();
            tasks.addCandidateGroup(task,GROUP);
            tasks.addCandidateUser(task,CAROL);
            commands.claim(task,BOB,BOB,null,null,"");
            assertThat(projection.read(caseId,root,task).participants()).contains(row(CAROL,"CANDIDATE"),group());
            if (caseId != 153) {
                commands.assign(task,ALICE,BOB,null,null,"");
                var reassigned=projection.read(caseId,root,task);
                assertThat(reassigned.participants()).contains(row(ALICE,"ASSIGNEE")).doesNotContain(row(BOB,"ASSIGNEE"),row(CAROL,"CANDIDATE"),group());
                assertThat(tasks.getIdentityLinksForTask(task)).anyMatch(link -> GROUP.equals(link.getGroupId()));
                if (caseId == 151) {
                    commands.assign(task,BOB,ALICE,null,null,"");
                    assertThat(projection.read(caseId,root,task).participants()).contains(row(BOB,"ASSIGNEE")).doesNotContain(group());
                    tasks.unclaim(task);
                    var released=projection.read(caseId,root,task);
                    assertThat(released.sequence()).isGreaterThan(reassigned.sequence());
                    assertThat(released.participants()).contains(row(CAROL,"CANDIDATE"),group()).doesNotContain(row(ALICE,"ASSIGNEE"));
                    commands.claim(task,BOB,BOB,null,null,"");
                }
            }
            commands.complete(task,Map.of(),caseId == 152 ? ALICE : BOB,null,null,"");
            var ended=projection.read(caseId,root,task);
            assertThat(ended.ended()).isTrue();
            if (caseId == 152) {
                assertThat(ended.participants()).contains(row(ALICE,"ASSIGNEE")).doesNotContain(row(CAROL,"CANDIDATE"),group());
                history.deleteHistoricTaskInstance(task);
                var purged=projection.read(caseId,root,task);
                assertThat(purged.terminalHistory()).isFalse();
                assertThat(purged.candidatesHidden()).isTrue();
                assertThat(purged.participants()).contains(row(ALICE,"ASSIGNEE")).doesNotContain(row(BOB,"ASSIGNEE"),group());
            } else assertThat(ended.participants()).contains(row(CAROL,"CANDIDATE"),group());
        }
    }

    @Test void flowableEventsKeepTheLatestProjectionAndTheVerifiedCompleter() {
        String key="participant-events";
        var definition=definitions.create(new CreateWorkflowRequest(key,key,WorkflowType.MAIN,null),"tester");
        String xml=BpmnFixtures.reusableUserTask(key,"Case approval");
        definitions.saveDraft(definition.definition().id(),new SaveDraftRequest(xml,definition.draft().lockVersion()),"tester");
        definitions.publish(definition.definition().id(),"tester");

        var process=executions.start(new StartProcessRequest(key,1,"CASE-EVENTS",Map.of(),ExecutionOrigin.CASE,"123"));
        String task=tasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult().getId();
        var baseline = projection.read(123,process.processInstanceId(),task);
        assertThat(baseline.sequence()).isPositive();

        tasks.addCandidateUser(task,BOB);
        var candidate = projection.read(123,process.processInstanceId(),task);
        assertThat(candidate.sequence()).isGreaterThan(baseline.sequence());
        assertThat(candidate.participants()).contains(row(BOB,"CANDIDATE"));
        tasks.deleteCandidateUser(task,BOB);
        var removed = projection.read(123,process.processInstanceId(),task);
        assertThat(removed.sequence()).isGreaterThan(candidate.sequence());
        assertThat(removed.participants()).doesNotContain(row(BOB,"CANDIDATE"));
        tasks.addCandidateGroup(task,GROUP);
        var group=projection.read(123,process.processInstanceId(),task);
        assertThat(group.sequence()).isGreaterThan(removed.sequence());
        assertThat(group.participants()).contains(new CaseParticipantProjection.Principal("GROUP",GROUP,"CANDIDATE_GROUP",null,null));
        tasks.deleteCandidateGroup(task,GROUP);
        var groupRemoved=projection.read(123,process.processInstanceId(),task);
        assertThat(groupRemoved.sequence()).isGreaterThan(group.sequence());
        assertThat(groupRemoved.participants()).noneMatch(principal -> principal.role().equals("CANDIDATE_GROUP"));

        tasks.setAssignee(task,ALICE);
        var assigned=projection.read(123,process.processInstanceId(),task);
        assertThat(assigned.sequence()).isGreaterThan(group.sequence());
        assertThat(assigned.participants()).contains(row(ALICE,"ASSIGNEE"));
        tasks.setAssignee(task,BOB);
        var reassigned=projection.read(123,process.processInstanceId(),task);
        assertThat(reassigned.sequence()).isGreaterThan(assigned.sequence());
        assertThat(reassigned.participants()).contains(row(BOB,"ASSIGNEE")).doesNotContain(row(ALICE,"ASSIGNEE"));

        tasks.delegateTask(task,ALICE);
        var delegated=projection.read(123,process.processInstanceId(),task);
        assertThat(delegated.sequence()).isGreaterThan(reassigned.sequence());
        assertThat(delegated.participants()).contains(row(ALICE,"ASSIGNEE"))
                .doesNotContain(row(BOB,"DELEGATOR"),row(ALICE,"DELEGATE"));
        tasks.resolveTask(task);
        var ended=projection.read(123,process.processInstanceId(),task);
        assertThat(ended.sequence()).isGreaterThan(delegated.sequence());
        assertThat(ended.participants()).doesNotContain(row(BOB,"DELEGATOR"),row(ALICE,"DELEGATE"));

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            tasks.setAssignee(task,ALICE);
            assertThat(projection.read(123,process.processInstanceId(),task).sequence()).isGreaterThan(ended.sequence());
            status.setRollbackOnly();
        });
        assertThat(projection.read(123,process.processInstanceId(),task)).isEqualTo(ended);

        tasks.addCandidateUser(task,ALICE);
        tasks.addCandidateGroup(task,GROUP);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            tasks.complete(task,CAROL);
            outbox.captureCompletion(task,CAROL);
        });
        var completed=projection.read(123,process.processInstanceId(),task);
        assertThat(completed.sequence()).isGreaterThan(ended.sequence());
        assertThat(completed.ended()).isTrue();
        assertThat(completed.participants()).containsExactlyInAnyOrder(row(CAROL,"COMPLETED_BY"),
                row(BOB,"ASSIGNEE"),row(ALICE,"CANDIDATE"),
                new CaseParticipantProjection.Principal("GROUP",GROUP,"CANDIDATE_GROUP",null,null));
        assertClosedTaskCommandsDenied(task);
        assertThat(outbox.claim(10)).isEmpty();
        db.sql("UPDATE application.case_participant_intent SET available_at=TIMESTAMP '2000-01-01 00:00:00' WHERE task_id=:task")
                .param("task",task).update();
        var claimed = outbox.claimParticipants(32).stream().filter(message -> message.taskId().equals(task)).findFirst().orElseThrow();
        assertThat(claimed.caseId()).isEqualTo(123);
        outbox.settle(claimed,"PENDING","CASE_PARTICIPANT_DELIVERY_UNAVAILABLE");
        assertThat(db.sql("SELECT status FROM application.case_participant_intent WHERE id=:id")
                .param("id",claimed.id()).query(String.class).single()).isEqualTo("PENDING");
        assertThat(projection.read(123,process.processInstanceId(),task)).isEqualTo(completed);
        db.sql("UPDATE application.case_participant_intent SET attempts=7, available_at=TIMESTAMP '2000-01-01 00:00:00' WHERE task_id=:task")
                .param("task",task).update();
        var atLimit=outbox.claimParticipants(32).stream().filter(message -> message.taskId().equals(task)).findFirst().orElseThrow();
        assertThat(outbox.deferForProtocol(atLimit)).isTrue();
        assertThat(db.sql("SELECT attempts FROM application.case_participant_intent WHERE task_id=:task")
                .param("task",task).query(Integer.class).single()).isEqualTo(7);

        assertThat(db.sql("SELECT count(*) FROM application.case_participant_intent WHERE task_id=:task")
                .param("task",task).query(Long.class).single()).isEqualTo(1);
        var deleted=executions.start(new StartProcessRequest(key,1,"CASE-DELETE",Map.of(),ExecutionOrigin.CASE,"124"));
        var deletedTask=tasks.createTaskQuery().processInstanceId(deleted.processInstanceId()).singleResult().getId();
        tasks.setAssignee(deletedTask,ALICE);
        tasks.setOwner(deletedTask,BOB);
        var beforeDelete=projection.read(124,deleted.processInstanceId(),deletedTask);
        assertThat(beforeDelete.participants()).contains(row(ALICE,"ASSIGNEE"));
        runtime.deleteProcessInstance(deleted.processInstanceId(),"fixture");
        var afterDelete=projection.read(124,deleted.processInstanceId(),deletedTask);
        assertThat(afterDelete.sequence()).isGreaterThan(beforeDelete.sequence());
        assertThat(afterDelete.ended()).isTrue();
        assertThat(afterDelete.participants()).containsExactly(row(ALICE,"ASSIGNEE"));
        assertClosedTaskCommandsDenied(deletedTask);
    }

    @Test void cancellationAndTimerTerminationKeepFinalTaskAssignees() {
        String key = "participant-end-paths";
        String xml = BpmnFixtures.definitions(key, """
                <bpmn:startEvent id="start"/>
                <bpmn:parallelGateway id="fork"/>
                <bpmn:userTask id="work" name="Assigned task"/>
                <bpmn:intermediateCatchEvent id="timer">
                  <bpmn:timerEventDefinition><bpmn:timeDuration>PT1H</bpmn:timeDuration></bpmn:timerEventDefinition>
                </bpmn:intermediateCatchEvent>
                <bpmn:endEvent id="done"/>
                <bpmn:endEvent id="terminated"><bpmn:terminateEventDefinition/></bpmn:endEvent>
                <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="fork"/>
                <bpmn:sequenceFlow id="f2" sourceRef="fork" targetRef="work"/>
                <bpmn:sequenceFlow id="f3" sourceRef="fork" targetRef="timer"/>
                <bpmn:sequenceFlow id="f4" sourceRef="work" targetRef="done"/>
                <bpmn:sequenceFlow id="f5" sourceRef="timer" targetRef="terminated"/>
                """);
        engineDefinitions.createDeployment().addString(key+".bpmn20.xml",xml).deploy();
        for (boolean timer : new boolean[]{false,true}) {
            long caseId = timer ? 126 : 125;
            String root = runtime.createProcessInstanceBuilder().processDefinitionKey(key)
                    .referenceType("CASE").referenceId(Long.toString(caseId)).start().getId();
            var task = tasks.createTaskQuery().processInstanceId(root).singleResult();
            tasks.setAssignee(task.getId(),ALICE);
            var baseline = projection.read(caseId,root,task.getId());
            if (timer) {
                var job = management.createTimerJobQuery().processInstanceId(root).singleResult();
                management.executeJob(management.moveTimerToExecutableJob(job.getId()).getId());
            } else {
                runtime.createChangeActivityStateBuilder().processInstanceId(root)
                        .moveActivityIdTo("work","done").changeState();
            }
            var terminal = projection.read(caseId,root,task.getId());
            assertThat(terminal.ended()).isTrue();
            assertThat(terminal.sequence()).isGreaterThan(baseline.sequence());
            assertThat(terminal.participants()).containsExactly(row(ALICE,"ASSIGNEE"));
            assertClosedTaskCommandsDenied(task.getId());
        }
    }

    private void assertClosedTaskCommandsDenied(String taskId) {
        for (Runnable action : java.util.List.<Runnable>of(
                () -> commands.complete(taskId,Map.of(),ALICE,null,null,""),
                () -> commands.claim(taskId,ALICE,ALICE,null,null,""),
                () -> commands.assign(taskId,BOB,ALICE,null,null,""))) {
            assertThatThrownBy(action::run).isInstanceOfSatisfying(com.uobkh.workflowplatform.common.api.ApiException.class,
                    failure -> assertThat(failure.getStatus().value()).isEqualTo(404));
        }
    }

    @Test void liveIntentsTakePriorityOverEarlierBackfillIntents() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            outbox.captureParticipants(200,"priority-root","priority-backfill",null);
            db.sql("""
                    UPDATE application.case_participant_intent
                    SET backfill=TRUE,available_at=TIMESTAMP '2000-01-01 00:00:00' WHERE task_id='priority-backfill'
                    """).update();
            outbox.captureParticipants(200,"priority-root","priority-live",null);
            db.sql("""
                    UPDATE application.case_participant_intent
                    SET available_at=TIMESTAMP '2001-01-01 00:00:00' WHERE task_id='priority-live'
                    """).update();
            assertThat(outbox.claimParticipants(32).stream().map(CaseInteractionOutbox.ParticipantMessage::taskId).toList())
                    .containsSubsequence("priority-live","priority-backfill");
            status.setRollbackOnly();
        });
    }

    private CaseParticipantProjection.Principal row(String actor,String role) {
        return new CaseParticipantProjection.Principal("USER",actor,role,null,null);
    }

    private CaseParticipantProjection.Principal group() {
        return new CaseParticipantProjection.Principal("GROUP",GROUP,"CANDIDATE_GROUP",null,null);
    }
}
