package com.uobkh.workflowplatform.internalactivity;

import com.uobkh.workflowplatform.notification.NotificationOutboxService;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.flowable.engine.impl.persistence.entity.ExecutionEntity;
import org.springframework.stereotype.Component;

@Component("internalActivityDelegate")
public class InternalActivityDelegate implements JavaDelegate {

    private static final String APP_NS = "https://uobkh.example/workflow-platform/bpmn";
    private final CaseStatusClient caseStatusClient;
    private final NotificationOutboxService notificationOutboxService;

    public InternalActivityDelegate(CaseStatusClient caseStatusClient,
                                    NotificationOutboxService notificationOutboxService) {
        this.caseStatusClient = caseStatusClient;
        this.notificationOutboxService = notificationOutboxService;
    }

    @Override
    public void execute(DelegateExecution execution) {
        String action = execution.getCurrentFlowElement().getAttributeValue(APP_NS, "action");
        if ("UPDATE_CASE_STATUS".equals(action)) {
            Object rawCaseId = execution.getVariable("caseId");
            if (rawCaseId == null) throw new IllegalStateException("UPDATE_CASE_STATUS requires caseId");
            long caseId = Long.parseLong(rawCaseId.toString());
            var root = execution instanceof ExecutionEntity entity ? entity.getRootProcessInstance() : null;
            if (root == null || !"CASE".equals(root.getReferenceType()) || !Long.toString(caseId).equals(root.getReferenceId())) {
                throw new IllegalStateException("UPDATE_CASE_STATUS requires an execution bound to the requested case");
            }
            String caseStatus = execution.getCurrentFlowElement().getAttributeValue(APP_NS, "caseStatus");
            if (caseStatus == null || caseStatus.isBlank()) {
                throw new IllegalStateException("UPDATE_CASE_STATUS requires a configured case status");
            }
            String currentStep = com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.attribute(execution, execution.getCurrentFlowElement(), "currentStep");
            // The case is bound to the main process; a reusable child reports with its root's id.
            caseStatusClient.update(caseId, caseStatus, currentStep, root.getId(), root.getBusinessKey());
        } else if ("SEND_NOTIFICATION".equals(action)) {
            String notificationId = notificationOutboxService.enqueue(execution, execution.getCurrentFlowElement());
            execution.setVariable("lastNotificationId", notificationId);
            execution.setVariable("lastNotificationEventId", notificationId);
        } else {
            // Publishing refuses unknown actions; an older deployed definition must not silently skip its step.
            throw new IllegalStateException("Unsupported internal action " + action + " at " + execution.getCurrentActivityId());
        }
        execution.setVariable("lastInternalAction", action);
        execution.setVariable("lastInternalActivityId", execution.getCurrentActivityId());
    }
}
