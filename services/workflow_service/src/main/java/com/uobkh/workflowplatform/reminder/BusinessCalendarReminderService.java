package com.uobkh.workflowplatform.reminder;

import com.uobkh.workflowplatform.common.PlatformBpmn;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionContext;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.notification.NotificationOutboxService;
import org.flowable.bpmn.model.BoundaryEvent;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.UserTask;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.delegate.DelegateExecution;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

@Component("businessCalendarReminder")
public class BusinessCalendarReminderService {

    static final String APP_NS = PlatformBpmn.APP_NS;
    private static final String STATUS_SUFFIX = "status";

    private final BusinessCalendarClient calendarClient;
    private final NotificationOutboxService outboxService;
    private final RepositoryService repositoryService;
    private final TaskService taskService;
    private final ExecutionContextResolver contextResolver;
    private final ExecutionAuditService auditService;
    private final Clock clock;
    private final RuntimeService runtimeService;
    @org.springframework.beans.factory.annotation.Value("${workflow.reminders.test-seconds-enabled:false}")
    private boolean testSecondsEnabled;

    public BusinessCalendarReminderService(BusinessCalendarClient calendarClient,
                                           NotificationOutboxService outboxService,
                                           RepositoryService repositoryService,
                                           TaskService taskService,
                                           ExecutionContextResolver contextResolver,
                                           ExecutionAuditService auditService,
                                           Clock clock, RuntimeService runtimeService) {
        this.calendarClient = calendarClient;
        this.outboxService = outboxService;
        this.repositoryService = repositoryService;
        this.taskService = taskService;
        this.contextResolver = contextResolver;
        this.auditService = auditService;
        this.clock = clock;
        this.runtimeService = runtimeService;
    }

    /** Called once by Flowable when it creates the native boundary timer job. */
    public String resolve(DelegateExecution execution, String reminderId) {
        if (!(execution.getCurrentFlowElement() instanceof BoundaryEvent boundary)
                || !boundary.getId().equals(reminderId) || !"SEND_REMINDER".equals(attribute(boundary, "action"))
                || boundary.getEventDefinitions().stream().noneMatch(org.flowable.bpmn.model.TimerEventDefinition.class::isInstance))
            throw com.uobkh.workflowplatform.expressionsandbox.SandboxRefusal.platform(execution, "businessCalendarReminder.position");
        BoundaryEvent reminder = boundary;
        String seriesId = attribute(reminder, "reminderSeriesId");
        if (seriesId == null || seriesId.isBlank()) seriesId = reminderId;
        BoundaryEvent original = reminderId.equals(seriesId) ? reminder : reminder(execution, seriesId);
        String testing = effective(execution, original, "reminderTesting");
        String secondsValue = effective(execution, original, "reminderDelaySeconds");
        boolean seconds = "true".equals(testing) && secondsValue != null && !secondsValue.isBlank();
        if (seconds && !testSecondsEnabled)
            throw new com.uobkh.workflowplatform.common.api.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "REMINDER_TESTING_DISABLED", "Reminder seconds testing is disabled on this server");
        String count = attribute(reminder, "reminderMaxCount");
        boolean recurring = count != null && !count.isBlank();
        String startedAt = recurring ? value(execution, seriesId, "seriesStartedAt") : null;
        Instant scheduledAt = startedAt == null ? clock.instant() : Instant.parse(startedAt);
        if (recurring) set(execution, seriesId, "seriesStartedAt", scheduledAt.toString());
        int delay = delay(execution, original, reminderId, seriesId, seconds);
        if (seconds) {
            Instant dueAt = scheduledAt.plusSeconds(delay);
            set(execution, reminderId, "timingMode", "TEST_SECONDS");
            set(execution, reminderId, "seconds", delay);
            set(execution, reminderId, "dueAt", dueAt.toString());
            set(execution, reminderId, STATUS_SUFFIX, "SCHEDULED");
            auditService.record(context(execution), "REMINDER_SCHEDULED", reminderId, null,
                    "workflow-service", "FLOWABLE_TIMER", "SCHEDULED", null,
                    "Testing reminder scheduled", Map.of("taskDefinitionKey", reminder.getAttachedToRefId(),
                            "timingMode", "TEST_SECONDS", "seconds", delay, "dueAt", dueAt.toString()));
            return dueAt.toString();
        }
        long calendarId = positiveLong(effective(execution, original, "reminderCalendarId"), "calendar selection");
        int businessDays = delay;
        LocalTime reminderTime = localTime(effective(execution, original, "reminderLocalTime"));
        Object pinned = recurring ? execution.getVariable(variable(seriesId, "calendarVersion")) : null;
        BusinessCalendarClient.ReminderSchedule schedule = pinned == null
                ? calendarClient.calculate(calendarId, businessDays, reminderTime, scheduledAt)
                : calendarClient.calculate(calendarId, businessDays, reminderTime, scheduledAt, ((Number) pinned).intValue());
        set(execution, seriesId, "calendarVersion", schedule.resolvedVersion());

        set(execution, reminderId, "calendarId", schedule.calendarId());
        set(execution, reminderId, "calendarCode", schedule.calendarCode());
        set(execution, reminderId, "calendarVersion", schedule.resolvedVersion());
        set(execution, reminderId, "startDate", schedule.startDate().toString());
        set(execution, reminderId, "businessDays", schedule.businessDays());
        set(execution, reminderId, "reminderDate", schedule.reminderDate().toString());
        set(execution, reminderId, "dueAt", schedule.dueAt().toString());
        set(execution, reminderId, "timeZone", schedule.timeZone());
        set(execution, reminderId, STATUS_SUFFIX, "SCHEDULED");

        Map<String, Object> details = scheduleDetails(schedule, reminder.getAttachedToRefId());
        auditService.record(context(execution), "REMINDER_SCHEDULED", reminderId, null,
                "workflow-service", "FLOWABLE_TIMER", "SCHEDULED", null,
                "Business-day reminder scheduled", details);
        return schedule.dueAt().toString();
    }

    private String effective(DelegateExecution execution, FlowElement element, String field) {
        return com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.attribute(execution, element, field);
    }

    private int delay(DelegateExecution execution, BoundaryEvent original, String id, String seriesId, boolean seconds) {
        int maximum = seconds ? 86400 : 10000;
        int first = bounded(effective(execution, original, seconds ? "reminderDelaySeconds" : "reminderBusinessDays"), maximum);
        if (id.equals(seriesId)) return first;
        int interval = bounded(effective(execution, original, seconds ? "reminderRepeatSeconds" : "reminderRepeatDays"), maximum);
        int count = bounded(attribute(original, "reminderMaxCount"), 100);
        long delay;
        String suffix = id.substring(seriesId.length());
        if (suffix.startsWith("__repeat_")) delay = (long) first + (Long.parseLong(suffix.substring(9)) - 1) * interval;
        else {
            delay = (long) first + (long) count * interval;
            if ("__deadline".equals(suffix) && "FINAL_THEN_REJECT".equals(attribute(original, "reminderEndAction")))
                delay += bounded(effective(execution, original, seconds ? "reminderFinalSeconds" : "reminderFinalDays"), maximum);
        }
        if (delay > maximum) throw new IllegalStateException("Total reminder delay exceeds " + maximum);
        return (int) delay;
    }

    private int bounded(String value, int maximum) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1 || parsed > maximum) throw new NumberFormatException();
            return parsed;
        } catch (RuntimeException exception) {
            throw new com.uobkh.workflowplatform.common.api.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "REMINDER_DELAY_INVALID", "Reminder delay must be between 1 and " + maximum);
        }
    }

    public void trigger(DelegateExecution execution) {
        if (!(execution.getCurrentFlowElement() instanceof BoundaryEvent reminder)) {
            throw new IllegalStateException("Reminder trigger did not execute on a boundary event");
        }
        String reminderId = reminder.getId();
        String taskDefinitionKey = reminder.getAttachedToRefId();
        String phase = attribute(reminder, "reminderPhase");
        if ("REJECT".equals(phase)) {
            ExecutionContext context = context(execution);
            execution.setVariable("approved", false);
            runtimeService.setVariable(execution.getRootProcessInstanceId(), "approved", false);
            set(execution, reminderId, STATUS_SUFFIX, "REJECTED");
            auditService.record(context, "REMINDER_EXHAUSTED", taskDefinitionKey, null,
                    "workflow-service", "FLOWABLE_TIMER", "REJECTED", null,
                    "Pending work rejected after the reminder deadline", auditDetails(execution, reminderId, taskDefinitionKey));
            FlowElement taskElement = repositoryService.getBpmnModel(execution.getProcessDefinitionId()).getFlowElement(taskDefinitionKey);
            String taskAction = attribute(taskElement, "userTaskAction");
            boolean approval = taskAction == null || taskAction.isBlank() || "APPROVAL".equals(taskAction);
            auditService.record(context, approval ? "TASK_REJECTED" : "TASK_EXPIRED", taskDefinitionKey, null,
                    "workflow-service", "FLOWABLE_TIMER", "REJECTED", null,
                    "Task rejected automatically after reminders expired", Map.of("automatic", true));
            return;
        }
        long activeTasks = taskService.createTaskQuery()
                .processInstanceId(execution.getProcessInstanceId())
                .taskDefinitionKey(taskDefinitionKey)
                .active()
                .count();
        if (activeTasks == 0) {
            set(execution, reminderId, STATUS_SUFFIX, "SKIPPED");
            set(execution, reminderId, "skippedAt", clock.instant().toString());
            auditService.record(context(execution), "REMINDER_SKIPPED", reminderId, null,
                    "workflow-service", "FLOWABLE_TIMER", "SKIPPED", null,
                    "Reminder skipped because the pending task was no longer active",
                    auditDetails(execution, reminderId, taskDefinitionKey));
            return;
        }

        String eventId = outboxService.enqueue(execution, reminder);
        Instant triggeredAt = clock.instant();
        set(execution, reminderId, STATUS_SUFFIX, "TRIGGERED");
        set(execution, reminderId, "triggeredAt", triggeredAt.toString());
        set(execution, reminderId, "notificationEventId", eventId);
        execution.setVariable("lastReminderNotificationEventId", eventId);
        execution.setVariable("lastNotificationEventId", eventId);

        Map<String, Object> details = auditDetails(execution, reminderId, taskDefinitionKey);
        details.put("notificationEventId", eventId);
        auditService.record(context(execution), "FINAL".equals(phase) ? "REMINDER_FINAL_TRIGGERED" : "REMINDER_TRIGGERED", reminderId, null,
                "workflow-service", "FLOWABLE_TIMER", "QUEUED", null,
                "Pending-task reminder queued for delivery", details);
    }

    public void reset(DelegateExecution execution) {
        if (!(execution.getCurrentFlowElement() instanceof UserTask task)) return;
        String ids = attribute(task, "reminderBoundaryIds");
        if (ids == null) return;
        for (String id : ids.split(",")) {
            execution.removeVariable(variable(id.trim(), "seriesStartedAt"));
            execution.removeVariable(variable(id.trim(), "calendarVersion"));
            execution.removeVariable(variable(id.trim(), STATUS_SUFFIX));
        }
    }

    public void cancelPending(DelegateExecution execution) {
        if (!(execution.getCurrentFlowElement() instanceof UserTask task)) {
            throw new IllegalStateException("Reminder cancellation did not execute on a User Task");
        }
        String reminderIds = attribute(task, "reminderBoundaryIds");
        if (reminderIds == null || reminderIds.isBlank()) return;

        for (String reminderId : reminderIds.split(",")) {
            String trimmedId = reminderId.trim();
            if (trimmedId.isEmpty()
                    || !"SCHEDULED".equals(value(execution, trimmedId, STATUS_SUFFIX))) continue;
            set(execution, trimmedId, STATUS_SUFFIX, "CANCELLED");
            set(execution, trimmedId, "cancelledAt", clock.instant().toString());
            auditService.record(context(execution), "REMINDER_CANCELLED", trimmedId, null,
                    "workflow-service", "USER_TASK", "CANCELLED", null,
                    "Reminder cancelled because the pending task completed",
                    auditDetails(execution, trimmedId, task.getId()));
        }
    }

    private BoundaryEvent reminder(DelegateExecution execution, String reminderId) {
        FlowElement element = repositoryService.getBpmnModel(execution.getProcessDefinitionId())
                .getFlowElement(reminderId);
        if (!(element instanceof BoundaryEvent reminder)
                || !"SEND_REMINDER".equals(attribute(reminder, "action"))) {
            throw new IllegalStateException("Reminder " + reminderId + " is not configured correctly");
        }
        return reminder;
    }

    private ExecutionContext context(DelegateExecution execution) {
        String rootId = execution.getRootProcessInstanceId();
        if (rootId == null || rootId.isBlank()) rootId = execution.getProcessInstanceId();
        return contextResolver.fromProcessDefinition(rootId, execution.getProcessInstanceId(),
                execution.getProcessDefinitionId(), execution.getProcessInstanceBusinessKey());
    }

    private Map<String, Object> scheduleDetails(BusinessCalendarClient.ReminderSchedule schedule,
                                                String taskDefinitionKey) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("taskDefinitionKey", taskDefinitionKey);
        details.put("calendarId", schedule.calendarId());
        details.put("calendarCode", schedule.calendarCode());
        details.put("calendarVersion", schedule.resolvedVersion());
        details.put("effectiveFrom", schedule.effectiveFrom().toString());
        details.put("startDate", schedule.startDate().toString());
        details.put("businessDays", schedule.businessDays());
        details.put("reminderDate", schedule.reminderDate().toString());
        details.put("dueAt", schedule.dueAt().toString());
        details.put("timeZone", schedule.timeZone());
        details.put("reminderLocalTime", schedule.reminderTime().toString());
        return details;
    }

    private Map<String, Object> auditDetails(DelegateExecution execution, String reminderId,
                                             String taskDefinitionKey) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("taskDefinitionKey", taskDefinitionKey);
        copy(execution, reminderId, "calendarId", details);
        copy(execution, reminderId, "calendarCode", details);
        copy(execution, reminderId, "calendarVersion", details);
        copy(execution, reminderId, "businessDays", details);
        copy(execution, reminderId, "reminderDate", details);
        copy(execution, reminderId, "dueAt", details);
        copy(execution, reminderId, "timeZone", details);
        copy(execution, reminderId, "timingMode", details);
        copy(execution, reminderId, "seconds", details);
        return details;
    }

    private void copy(DelegateExecution execution, String reminderId, String name,
                      Map<String, Object> target) {
        Object value = execution.getVariable(variable(reminderId, name));
        if (value != null) target.put(name, value);
    }

    private String attribute(FlowElement element, String name) {
        return element.getAttributeValue(APP_NS, name);
    }

    private String value(DelegateExecution execution, String reminderId, String name) {
        Object value = execution.getVariable(variable(reminderId, name));
        return value == null ? null : value.toString();
    }

    private void set(DelegateExecution execution, String reminderId, String name, Object value) {
        execution.setVariable(variable(reminderId, name), value);
    }

    private String variable(String reminderId, String name) {
        return "__reminder_" + reminderId + "_" + name;
    }

    private long positiveLong(String value, String field) {
        try {
            long parsed = Long.parseLong(value);
            if (parsed < 1) throw new NumberFormatException();
            return parsed;
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Reminder has an invalid " + field);
        }
    }

    private int positiveInt(String value, String field) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1 || parsed > 10_000) throw new NumberFormatException();
            return parsed;
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Reminder has an invalid " + field);
        }
    }

    private LocalTime localTime(String value) {
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException | NullPointerException exception) {
            throw new IllegalStateException("Reminder has an invalid local send time");
        }
    }

    private String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Reminder has no configured " + field);
        }
        return value;
    }
}
