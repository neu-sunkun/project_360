package com.uobkh.workflowplatform.authoring;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.common.PlatformBpmn;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowValidationService;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.UserTask;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class RequiredRoleSubmissionCheck {
    private final WorkbenchRbac rbac;

    public RequiredRoleSubmissionCheck(WorkbenchRbac rbac) {
        this.rbac = rbac;
    }

    public void validate(String bpmnXml) {
        BpmnModel model;
        try {
            model = WorkflowValidationService.parse(bpmnXml);
        } catch (Exception invalid) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BPMN", "The workflow BPMN could not be read");
        }
        List<UserTask> checked = model.getProcesses().stream()
                .flatMap(process -> process.findFlowElementsOfType(UserTask.class, true).stream())
                .filter(task -> "true".equals(task.getAttributeValue(PlatformBpmn.APP_NS, "checkRequiredRole")))
                .toList();
        if (checked.isEmpty()) return;
        for (UserTask task : checked) {
            String role = role(task);
            if (role == null || role.isBlank()) {
                throw invalidRole(task, "REQUIRED_ROLE_MISSING", "Select a required role for");
            }
        }
        Set<String> roles = rbac.taskRoles().stream().map(WorkbenchRbac.TaskRole::code).collect(Collectors.toSet());
        for (UserTask task : checked) {
            String role = role(task);
            if ("admin".equals(role) || "superadmin".equals(role) || !roles.contains(role)) {
                throw invalidRole(task, "REQUIRED_ROLE_UNAVAILABLE", "Select an available workflow task role for");
            }
        }
    }

    private static String role(UserTask task) {
        return task.getAttributeValue(PlatformBpmn.APP_NS, "requiredRole");
    }

    private static ApiException invalidRole(UserTask task, String code, String message) {
        String name = task.getName() == null || task.getName().isBlank() ? task.getId() : task.getName();
        return new ApiException(HttpStatus.BAD_REQUEST, code, message + " " + name + ".");
    }
}
