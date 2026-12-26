package com.uobkh.workflowplatform.common;

import java.util.regex.Pattern;
import org.flowable.bpmn.model.CallActivity;

/** Canonical executable expressions shared by publication and engine guards. */
public final class PlatformBpmn {
    public static final String APP_NS = "https://uobkh.example/workflow-platform/bpmn";
    public static final String VOTING_BEGIN = "${groupVoting.begin(execution)}";
    public static final String VOTING_FINISHED = "${groupVoting.finished(execution)}";
    public static final String VOTING_ASSIGNEE = "${__groupVotingVoter == '__groupVotingBlocked' ? null : __groupVotingVoter}";
    public static final String REUSABLE_FOR_CALL = "${reusableOverrides.forCall(execution)}";
    private static final String REUSABLE_INPUT = "${reusableOverrides.inputForCall(execution, '%s', '%s', '%s')}";
    private static final String REMINDER_DATE = "${businessCalendarReminder.resolve(execution, '%s')}";
    public static final Pattern REUSABLE_INPUT_PATTERN = Pattern.compile(
            Pattern.quote(REUSABLE_INPUT).replace("%s", "\\E([^']+)\\Q"));

    private PlatformBpmn() { }
    public static boolean isReusableCall(CallActivity call) {
        return call.getAttributeValue(APP_NS, "reusableWorkflowId") != null
                && call.getAttributeValue(APP_NS, "reusableWorkflowVersion") != null
                && call.getAttributeValue(APP_NS, "inputMappings") != null;
    }
    public static String reusableInput(String element, String field, String variable) {
        return REUSABLE_INPUT.formatted(element, field, variable);
    }
    public static String reminderDate(String id) { return REMINDER_DATE.formatted(id); }
}
