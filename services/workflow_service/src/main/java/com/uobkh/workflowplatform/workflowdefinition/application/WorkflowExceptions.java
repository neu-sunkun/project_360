package com.uobkh.workflowplatform.workflowdefinition.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

final class WorkflowExceptions {

    private WorkflowExceptions() {
    }

    static ApiException notFound(UUID id) {
        return new ApiException(HttpStatus.NOT_FOUND, "WORKFLOW_NOT_FOUND", "Workflow " + id + " was not found");
    }

    static ApiException versionNotFound(UUID id, int version) {
        return new ApiException(HttpStatus.NOT_FOUND, "WORKFLOW_VERSION_NOT_FOUND",
                "Workflow " + id + " version " + version + " was not found");
    }

    static ApiException noDraft(UUID id) {
        return new ApiException(HttpStatus.NOT_FOUND, "WORKFLOW_DRAFT_NOT_FOUND",
                "Workflow " + id + " has no editable draft");
    }

    static ApiException invalidState(String message) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_WORKFLOW_STATE", message);
    }

    static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "WORKFLOW_VALIDATION_FAILED", message);
    }

    static ApiException cycle(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "REUSABLE_WORKFLOW_CYCLE", message);
    }
}

