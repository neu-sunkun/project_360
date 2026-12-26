package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.reminder.BusinessCalendarClient;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowDetailResponse;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.flowable.engine.ManagementService;
import org.flowable.engine.TaskService;
import org.flowable.job.api.Job;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = { "workflow.reminders.test-seconds-enabled=true",
        "spring.datasource.url=jdbc:h2:mem:workflow-reminder;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1" })
@ActiveProfiles("test")
class BusinessCalendarReminderAcceptanceTest {

    @Autowired private WorkflowDefinitionService definitions;
    @Autowired private WorkflowExecutionService executions;
    @Autowired private TaskService taskService;
    @Autowired private ManagementService managementService;
    @Autowired private ExecutionAuditService auditService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService workflowTasks;

    @MockitoBean
    private BusinessCalendarClient calendarClient;

    @Test
    void callerCanOverrideAnAlreadyPublishedReusableReminderWithoutChangingItsTemplate() {
        String key = "reusableSeconds";
        var child = definitions.create(new CreateWorkflowRequest("Reusable reminder", key, WorkflowType.REUSABLE, null), "test");
        String original = BpmnFixtures.reminderUserTask(key);
        definitions.saveDraft(child.definition().id(), new SaveDraftRequest(original, child.draft().lockVersion()));
        definitions.publish(child.definition().id(), "test");
        String overrides = """
                [{"elementId":"reminder","property":"name","value":"Credit reminder"},
                 {"elementId":"reminder","property":"reminderTesting","value":"true"},
                 {"elementId":"reminder","property":"reminderDelaySeconds","value":"12"},
                 {"elementId":"reminder","property":"notificationTo","value":"credit@example.test"}]
                """;
        String parentXml = BpmnFixtures.parent("reusableSecondsCaller", "call", child.definition().id(), 1)
                .replace("&quot;requestId&quot;", "&quot;caseNumber&quot;")
                .replace("<bpmn:callActivity ", "<bpmn:callActivity app:elementOverrides=\"" + overrides.replace("\"", "&quot;") + "\" ");
        String parent = start("reusableSecondsCaller", "SECONDS-CHILD", parentXml);
        String childId = executions.get(parent).childProcesses().getFirst().processInstanceId();
        assertThat(managementService.createTimerJobQuery().processInstanceId(childId).singleResult().getDuedate().toInstant())
                .isBetween(Instant.now().plusSeconds(8), Instant.now().plusSeconds(13));
        org.mockito.Mockito.verifyNoInteractions(calendarClient);
        assertThat(executions.diagram(childId).bpmnXml()).contains("Credit reminder");
        fireNext(childId);
        String payload = jdbc.queryForObject("SELECT payload FROM application.notification_outbox WHERE aggregate_id = ?", String.class, childId);
        assertThat(payload).contains("credit@example.test");
        assertThat(definitions.versionResponse(child.definition().id(), 1).bpmnXml()).isEqualTo(original);
        taskService.complete(taskService.createTaskQuery().processInstanceId(childId).singleResult().getId());
    }

    @Test
    void secondsTestingIgnoresCalendarQueuesNotificationAndCancelsOnCompletion() {
        String id = start("secondsReminder", "SECONDS-1", BpmnFixtures.reminderUserTask("secondsReminder")
                .replace("app:reminderBusinessDays=", "app:reminderTesting=\"true\" app:reminderDelaySeconds=\"30\" app:reminderBusinessDays="));
        Job timer = managementService.createTimerJobQuery().processInstanceId(id).singleResult();
        assertThat(timer.getDuedate().toInstant()).isBetween(Instant.now().plusSeconds(20), Instant.now().plusSeconds(31));
        org.mockito.Mockito.verifyNoInteractions(calendarClient);
        fireNext(id);
        assertThat(outboxCount(id)).isOne();
        assertThat(executions.get(id).variables()).containsEntry("__reminder_reminder_timingMode", "TEST_SECONDS");
        taskService.complete(taskService.createTaskQuery().processInstanceId(id).singleResult().getId());
        String cancel = start("secondsCancellation", "SECONDS-2", BpmnFixtures.reminderUserTask("secondsCancellation")
                .replace("app:reminderBusinessDays=", "app:reminderTesting=\"true\" app:reminderDelaySeconds=\"30\" app:reminderBusinessDays="));
        taskService.complete(taskService.createTaskQuery().processInstanceId(cancel).singleResult().getId());
        assertThat(managementService.createTimerJobQuery().processInstanceId(cancel).count()).isZero();
        assertThat(eventTypes(cancel)).contains("REMINDER_CANCELLED");
        assertThat(outboxCount(cancel)).isZero();
    }

    @Test
    void secondsSeriesUsesRepeatAndFinalGraceAndRejectsAfterTheFinalMessage() {
        String id = start("secondsSeries", "SECONDS-3", BpmnFixtures.reminderUserTask("secondsSeries")
                .replace("app:reminderBusinessDays=", "app:reminderTesting=\"true\" app:reminderDelaySeconds=\"5\" app:reminderRepeatSeconds=\"10\" app:reminderFinalSeconds=\"7\" app:reminderMaxCount=\"2\" app:reminderEndAction=\"FINAL_THEN_REJECT\" app:reminderBusinessDays="));
        var dates = managementService.createTimerJobQuery().processInstanceId(id).list().stream()
                .map(job -> job.getDuedate().toInstant()).sorted().toList();
        assertThat(dates).hasSize(4);
        assertThat(java.time.Duration.between(dates.get(0), dates.get(1)).toSeconds()).isEqualTo(10);
        assertThat(java.time.Duration.between(dates.get(1), dates.get(2)).toSeconds()).isEqualTo(10);
        assertThat(java.time.Duration.between(dates.get(2), dates.get(3)).toSeconds()).isEqualTo(7);
        org.mockito.Mockito.verifyNoInteractions(calendarClient);
        fireNext(id); fireNext(id); fireNext(id);
        assertThat(outboxCount(id)).isEqualTo(3);
        fireNext(id);
        assertThat(executions.get(id).variables()).containsEntry("approved", false);
        assertThat(taskService.createTaskQuery().processInstanceId(id).count()).isZero();
    }

    @Test
    void testingWithBlankSecondsFallsBackToBusinessDays() {
        mockSchedule();
        String id = start("secondsFallback", "SECONDS-4", BpmnFixtures.reminderUserTask("secondsFallback")
                .replace("app:reminderBusinessDays=", "app:reminderTesting=\"true\" app:reminderBusinessDays="));
        org.mockito.Mockito.verify(calendarClient).calculate(eq(7L), eq(3), eq(LocalTime.of(9, 0)), any(Instant.class));
        taskService.complete(taskService.createTaskQuery().processInstanceId(id).singleResult().getId());
    }

    @Test
    void completedPendingTaskCancelsNativeTimerAndRecordsCancellation() {
        mockSchedule();
        String processInstanceId = start("reminderCancellationFlow", "CASE-R-1");

        assertThat(managementService.createTimerJobQuery().processInstanceId(processInstanceId).count()).isOne();
        assertThat(eventTypes(processInstanceId)).contains("REMINDER_SCHEDULED");

        Task task = taskService.createTaskQuery().processInstanceId(processInstanceId).singleResult();
        taskService.complete(task.getId(), Map.of("approved", true));

        assertThat(managementService.createTimerJobQuery().processInstanceId(processInstanceId).count()).isZero();
        assertThat(eventTypes(processInstanceId)).contains("REMINDER_CANCELLED");
        assertThat(outboxCount(processInstanceId)).isZero();
        assertThat(executions.get(processInstanceId).status()).isEqualTo("COMPLETED");
    }

    @Test
    void dueTimerRechecksPendingTaskAndQueuesExistingNotificationContract() {
        mockSchedule();
        String processInstanceId = start("reminderTriggerFlow", "CASE-R-2");
        Job timer = managementService.createTimerJobQuery().processInstanceId(processInstanceId).singleResult();

        Job executable = managementService.moveTimerToExecutableJob(timer.getId());
        managementService.executeJob(executable.getId());

        assertThat(taskService.createTaskQuery().processInstanceId(processInstanceId).count()).isOne();
        assertThat(outboxCount(processInstanceId)).isOne();
        assertThat(eventTypes(processInstanceId)).contains("REMINDER_SCHEDULED", "REMINDER_TRIGGERED");
        assertThat(executions.get(processInstanceId).variables())
                .containsEntry("__reminder_reminder_calendarVersion", 4)
                .containsEntry("__reminder_reminder_status", "TRIGGERED");

        taskService.complete(taskService.createTaskQuery().processInstanceId(processInstanceId).singleResult().getId(),
                Map.of("approved", true));
        assertThat(eventTypes(processInstanceId)).doesNotContain("REMINDER_CANCELLED");
    }

    @Test
    void recurringRemindersSendBoundedMessagesAndRejectAtNextInterval() {
        mockSeriesSchedule();
        String id = startSeries("recurringReject", "REJECT");
        assertThat(managementService.createTimerJobQuery().processInstanceId(id).count()).isEqualTo(3);
        fireNext(id);
        assertThat(outboxCount(id)).isEqualTo(1);
        fireNext(id);
        assertThat(outboxCount(id)).isEqualTo(2);
        assertThat(taskService.createTaskQuery().processInstanceId(id).count()).isOne();
        fireNext(id);
        assertThat(taskService.createTaskQuery().processInstanceId(id).count()).isZero();
        assertThat(executions.get(id).status()).isEqualTo("COMPLETED");
        assertThat(executions.get(id).variables()).containsEntry("approved", false);
        assertThat(eventTypes(id)).contains("REMINDER_EXHAUSTED", "TASK_REJECTED");
        assertThat(outboxCount(id)).isEqualTo(2);
    }

    @Test
    void finalReminderAllowsGraceBeforeNativeWorkflowTermination() {
        mockSeriesSchedule();
        String id = startSeries("finalReminderReject", "FINAL_THEN_REJECT");
        fireNext(id); fireNext(id); fireNext(id);
        assertThat(outboxCount(id)).isEqualTo(3);
        assertThat(taskService.createTaskQuery().processInstanceId(id).count()).isOne();
        assertThat(eventTypes(id)).contains("REMINDER_FINAL_TRIGGERED");
        fireNext(id);
        assertThat(executions.get(id).variables()).containsEntry("approved", false);
        assertThat(managementService.createTimerJobQuery().processInstanceId(id).count()).isZero();
    }

    @Test
    void completionDuringFinalGraceCancelsDeadlineAndKeepsApproval() {
        mockSeriesSchedule();
        String id = startSeries("completeFinalGrace", "FINAL_THEN_REJECT");
        fireNext(id); fireNext(id); fireNext(id);
        taskService.complete(taskService.createTaskQuery().processInstanceId(id).singleResult().getId(), Map.of("approved", true));
        assertThat(managementService.createTimerJobQuery().processInstanceId(id).count()).isZero();
        assertThat(executions.get(id).variables()).containsEntry("approved", true);
        assertThat(eventTypes(id)).doesNotContain("REMINDER_EXHAUSTED");
    }

    @Test
    void completingImmediatelyCancelsWholeSeriesWithoutSending() {
        mockSeriesSchedule();
        String id = startSeries("completeSeriesEarly", "REJECT");
        taskService.complete(taskService.createTaskQuery().processInstanceId(id).singleResult().getId());
        assertThat(managementService.createTimerJobQuery().processInstanceId(id).count()).isZero();
        assertThat(outboxCount(id)).isZero();
    }

    @Test
    void generalActionsCompleteWithoutApprovalAndRejectApprovalPayloads() {
        mockSchedule();
        for (String action : List.of("COMPLETE", "SUBMIT_INFORMATION", "REVIEW", "ACKNOWLEDGE")) {
            String key = "general" + action.replace("_", "");
            String id = start(key, key, BpmnFixtures.reminderUserTask(key).replace("<bpmn:userTask id=", "<bpmn:userTask app:userTaskAction=\"" + action + "\" app:assignee=\"worker\" id="));
            var engineTask = taskService.createTaskQuery().processInstanceId(id).singleResult();
            var task = workflowTasks.get(engineTask.getId());
            assertThat(task.completionAction()).isEqualTo(action);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> workflowTasks.complete(task.id(), Map.of("approved", true)))
                    .hasMessageContaining("cannot record an approval");
            workflowTasks.complete(task.id(), "SUBMIT_INFORMATION".equals(action)
                    ? Map.of("taskAction", action, "submittedInformation", "Updated details") : Map.of("taskAction", action));
            assertThat(eventTypes(id)).contains("TASK_COMPLETED").doesNotContain("TASK_APPROVED");
            assertThat(executions.get(id).variables()).doesNotContainKey("approved");
        }
    }

    @Test
    void reminderDeadlineInReusableChildTerminatesTheWholeRootWorkflow() {
        mockSeriesSchedule();
        String childKey = "deadlineChild";
        var child = definitions.create(new CreateWorkflowRequest("Deadline child", childKey, WorkflowType.REUSABLE, null), "test");
        String childXml = BpmnFixtures.reminderUserTask(childKey)
                .replace("app:reminderBusinessDays=", "app:reminderMaxCount=\"1\" app:reminderRepeatDays=\"2\" app:reminderEndAction=\"REJECT\" app:reminderBusinessDays=");
        definitions.saveDraft(child.definition().id(), new SaveDraftRequest(childXml, child.draft().lockVersion()));
        definitions.publish(child.definition().id(), "test");
        var parent = definitions.create(new CreateWorkflowRequest("Deadline parent", "deadlineParent", WorkflowType.MAIN, null), "test");
        definitions.saveDraft(parent.definition().id(), new SaveDraftRequest(BpmnFixtures.parent("deadlineParent", "child", child.definition().id(), 1), parent.draft().lockVersion()));
        definitions.publish(parent.definition().id(), "test");
        String root = executions.start(new StartProcessRequest("deadlineParent", 1, "CASE-CHILD", Map.of("requestId", "1"))).processInstanceId();
        String childId = executions.get(root).childProcesses().getFirst().processInstanceId();
        Job deadline = managementService.createTimerJobQuery().processInstanceId(childId).list().stream()
                .max(java.util.Comparator.comparing(Job::getDuedate)).orElseThrow();
        managementService.executeJob(managementService.moveTimerToExecutableJob(deadline.getId()).getId());
        assertThat(executions.get(root).status()).isEqualTo("COMPLETED");
        assertThat(executions.get(root).variables()).containsEntry("approved", false);
        assertThat(taskService.createTaskQuery().processInstanceId(childId).count()).isZero();
    }

    @Test
    void reenteringTheSameUserTaskStartsAFreshPinnedReminderSeries() {
        mockSeriesSchedule();
        String key = "loopReminder";
        String xml = BpmnFixtures.reminderUserTask(key)
                .replace("app:reminderBusinessDays=", "app:reminderMaxCount=\"2\" app:reminderRepeatDays=\"2\" app:reminderEndAction=\"REJECT\" app:reminderBusinessDays=")
                .replace("sourceRef=\"approval\" targetRef=\"end\"", "sourceRef=\"approval\" targetRef=\"again\"")
                .replace("</bpmn:process>", "<bpmn:exclusiveGateway id=\"again\" default=\"finish\"><bpmn:incoming>toEnd</bpmn:incoming><bpmn:outgoing>repeat</bpmn:outgoing><bpmn:outgoing>finish</bpmn:outgoing></bpmn:exclusiveGateway><bpmn:sequenceFlow id=\"repeat\" sourceRef=\"again\" targetRef=\"approval\"><bpmn:conditionExpression xsi:type=\"bpmn:tFormalExpression\">${repeat == true}</bpmn:conditionExpression></bpmn:sequenceFlow><bpmn:sequenceFlow id=\"finish\" sourceRef=\"again\" targetRef=\"end\"/></bpmn:process>");
        String id = start(key, key, xml);
        taskService.complete(taskService.createTaskQuery().processInstanceId(id).singleResult().getId(), Map.of("repeat", true));
        assertThat(managementService.createTimerJobQuery().processInstanceId(id).count()).isEqualTo(3);
        org.mockito.Mockito.verify(calendarClient, org.mockito.Mockito.times(2)).calculate(eq(7L), eq(3), eq(LocalTime.of(9, 0)), any(Instant.class));
        taskService.complete(taskService.createTaskQuery().processInstanceId(id).singleResult().getId(), Map.of("repeat", false));
        assertThat(managementService.createTimerJobQuery().processInstanceId(id).count()).isZero();
    }

    private void fireNext(String id) {
        Job timer = managementService.createTimerJobQuery().processInstanceId(id).list().stream()
                .min(java.util.Comparator.comparing(Job::getDuedate)).orElseThrow();
        managementService.executeJob(managementService.moveTimerToExecutableJob(timer.getId()).getId());
    }

    private String startSeries(String key, String endAction) {
        return start(key, key, BpmnFixtures.reminderUserTask(key).replace("app:reminderBusinessDays=",
                "app:reminderMaxCount=\"2\" app:reminderRepeatDays=\"2\" app:reminderFinalDays=\"3\" app:reminderEndAction=\"" + endAction + "\" app:reminderBusinessDays="));
    }

    private void mockSeriesSchedule() {
        when(calendarClient.calculate(eq(7L), any(Integer.class), eq(LocalTime.of(9, 0)), any(Instant.class)))
                .thenAnswer(call -> schedule(call.getArgument(1)));
        when(calendarClient.calculate(eq(7L), any(Integer.class), eq(LocalTime.of(9, 0)), any(Instant.class), eq(4)))
                .thenAnswer(call -> schedule(call.getArgument(1)));
    }

    private BusinessCalendarClient.ReminderSchedule schedule(int days) {
        return new BusinessCalendarClient.ReminderSchedule(7, "CAL-000007", 4, LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 10, 1), days, LocalDate.of(2026, 10, 1).plusDays(days),
                "Asia/Singapore", LocalTime.of(9, 0), Instant.now().plusSeconds(days * 86400L));
    }

    private String start(String key, String businessKey) {
        return start(key, businessKey, BpmnFixtures.reminderUserTask(key));
    }

    private String start(String key, String businessKey, String xml) {
        WorkflowDetailResponse workflow = definitions.create(
                new CreateWorkflowRequest("Reminder " + key, key, WorkflowType.MAIN, null), "test");
        definitions.saveDraft(workflow.definition().id(), new SaveDraftRequest(
                xml, workflow.draft().lockVersion()));
        definitions.publish(workflow.definition().id(), "test");
        return executions.start(new StartProcessRequest(key, 1, businessKey,
                Map.of("caseNumber", businessKey, "approverEmail", "approver@example.test")))
                .processInstanceId();
    }

    private void mockSchedule() {
        Instant dueAt = Instant.now().plusSeconds(86_400);
        when(calendarClient.calculate(eq(7L), eq(3), eq(LocalTime.of(9, 0)), any(Instant.class)))
                .thenReturn(new BusinessCalendarClient.ReminderSchedule(
                        7, "CAL-000007", 4, LocalDate.of(2026, 9, 1),
                        LocalDate.of(2026, 9, 24), 3, LocalDate.of(2026, 9, 29),
                        "Asia/Singapore", LocalTime.of(9, 0), dueAt));
    }

    private List<String> eventTypes(String processInstanceId) {
        return auditService.timeline(List.of(processInstanceId), 20).stream()
                .map(event -> event.eventType()).toList();
    }

    private long outboxCount(String processInstanceId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM application.notification_outbox WHERE aggregate_id = ?",
                Long.class, processInstanceId);
        return count == null ? 0 : count;
    }
}
