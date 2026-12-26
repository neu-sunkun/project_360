package com.uobkh.workflowplatform.reminder;

import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.ExecutionListener;
import org.springframework.stereotype.Component;

@Component("reminderStartListener")
public class ReminderStartListener implements ExecutionListener {
    private final BusinessCalendarReminderService reminders;
    public ReminderStartListener(BusinessCalendarReminderService reminders) { this.reminders = reminders; }
    @Override public void notify(DelegateExecution execution) { reminders.reset(execution); }
}
