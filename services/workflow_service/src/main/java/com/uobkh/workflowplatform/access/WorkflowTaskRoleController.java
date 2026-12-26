package com.uobkh.workflowplatform.access;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WorkflowTaskRoleController {
    private final WorkbenchRbac rbac;

    public WorkflowTaskRoleController(WorkbenchRbac rbac) {
        this.rbac = rbac;
    }

    @GetMapping("/api/v1/workflow-task-roles")
    public List<WorkbenchRbac.TaskRole> roles() {
        return rbac.taskRoles();
    }
}
