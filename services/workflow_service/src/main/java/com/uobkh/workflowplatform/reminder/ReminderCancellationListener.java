package com.uobkh.workflowplatform.reminder;

import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.ExecutionListener;
import org.springframework.stereotype.Component;

@Component("reminderCancellationListener")
public class ReminderCancellationListener implements ExecutionListener {
    private final BusinessCalendarReminderService reminderService;

    public ReminderCancellationListener(BusinessCalendarReminderService reminderService) {
        this.reminderService = reminderService;
    }

    @Override
    public void notify(DelegateExecution execution) {
        reminderService.cancelPending(execution);
    }
}
