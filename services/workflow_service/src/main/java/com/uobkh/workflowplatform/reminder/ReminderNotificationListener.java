package com.uobkh.workflowplatform.reminder;

import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.ExecutionListener;
import org.springframework.stereotype.Component;

@Component("reminderNotificationListener")
public class ReminderNotificationListener implements ExecutionListener {
    private final BusinessCalendarReminderService reminderService;

    public ReminderNotificationListener(BusinessCalendarReminderService reminderService) {
        this.reminderService = reminderService;
    }

    @Override
    public void notify(DelegateExecution execution) {
        reminderService.trigger(execution);
    }
}
