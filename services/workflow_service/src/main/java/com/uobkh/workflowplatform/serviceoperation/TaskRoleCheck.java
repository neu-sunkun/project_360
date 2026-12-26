package com.uobkh.workflowplatform.serviceoperation;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import org.flowable.bpmn.model.FlowElement;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class TaskRoleCheck {
    private final WorkbenchRbac rbac;

    public TaskRoleCheck(WorkbenchRbac rbac) {
        this.rbac = rbac;
    }

    public void require(FlowElement element, String actor) {
        require(element, actor, false);
    }

    void require(FlowElement element, String actor, boolean portal) {
        if (element == null || !"true".equals(element.getAttributeValue(WorkflowBpmnService.APP_NS, "checkRequiredRole"))) {
            return;
        }
        String role = element.getAttributeValue(WorkflowBpmnService.APP_NS, "requiredRole");
        if (role == null || role.isBlank() || "admin".equals(role) || "superadmin".equals(role)
                || rbac.taskRoles().stream().noneMatch(item -> role.equals(item.code()))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "TASK_ROLE_UNAVAILABLE",
                    "The task's required role is unavailable");
        }
        if (!portal) {
            try {
                var context = rbac.context(actor);
                if (context != null && context.roles() != null && context.roles().contains(role)) return;
            } catch (ApiException unavailable) {
                if (unavailable.getStatus().is5xxServerError()) throw unavailable;
                // Actors outside Workbench have no RBAC context.
            }
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "TASK_ROLE_REQUIRED", "You don't have the role for this step");
    }
}
