package com.uobkh.workflowplatform.workflowexecution.api;

import com.uobkh.workflowplatform.access.WorkflowCaseAccess;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class CaseWorkflowVersionController {
    private final WorkflowCaseAccess caseAccess;
    private final WorkflowDefinitionService workflows;

    public CaseWorkflowVersionController(WorkflowCaseAccess caseAccess, WorkflowDefinitionService workflows) {
        this.caseAccess = caseAccess;
        this.workflows = workflows;
    }

    @GetMapping("/api/v1/process-instances/{processInstanceId}/workflow-versions/{definitionId}/{version}")
    public CaseWorkflowVersionResponse version(@PathVariable String processInstanceId, @PathVariable String definitionId,
                                               @PathVariable String version, HttpServletRequest request) {
        var root = caseAccess.requireVisibleCase(processInstanceId, request);
        UUID workflowId;
        int versionNumber;
        try {
            workflowId = UUID.fromString(definitionId);
            if (!workflowId.toString().equalsIgnoreCase(definitionId) || !version.matches("[1-9][0-9]*")) {
                throw new IllegalArgumentException();
            }
            versionNumber = Integer.parseInt(version);
        } catch (IllegalArgumentException invalid) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "A workflow definition UUID and positive version number are required");
        }
        return workflows.caseVersion(root.getProcessDefinitionId(), workflowId, versionNumber);
    }
}
