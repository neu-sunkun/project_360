package com.uobkh.pif.workflow;

import com.uobkh.pif.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

public final class WorkflowRefusals {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String GENERIC_MESSAGE = "This action could not be completed.";

    private WorkflowRefusals() { }

    /** The portal reserves HTTP 401 for Gateway session expiry. */
    public static ApiException unauthorized(HttpClientErrorException refused, String unavailableMessage,
                                            String... details) {
        if (refused.getStatusCode().value() != 401) return null;
        String code = code(refused);
        if ("USER_PROOF_EXPIRED".equals(code) || "USER_PROOF_REPLAYED".equals(code)) {
            return new ApiException(HttpStatus.CONFLICT, code, message(code), List.of(details));
        }
        return new ApiException(HttpStatus.BAD_GATEWAY, "WORKFLOW_UNAVAILABLE", unavailableMessage);
    }

    public static String message(String code) {
        if (code == null) return GENERIC_MESSAGE;
        return switch (code) {
            case "USER_PROOF_REQUIRED" -> "Please sign in again and retry.";
            case "USER_PROOF_EXPIRED" -> "This took too long. Please submit again.";
            case "USER_PROOF_REPLAYED" -> "Please submit again.";
            case "USER_PROOF_MISMATCH" -> "You can't act for another user.";
            case "SERVICE_NOT_ALLOWED" -> "This action isn't available here.";
            case "TASK_ROLE_REQUIRED" -> "You don't have the role for this step.";
            case "TASK_ROLE_UNAVAILABLE" -> "This step's role is not available; contact an admin.";
            case "TASK_NOT_ASSIGNEE", "TASK_NOT_CANDIDATE" -> "This task is assigned to someone else.";
            case "TASK_SELF_APPROVAL_FORBIDDEN" -> "You can't approve your own case.";
            case "TASK_REVISION_CONFLICT", "TASK_NOT_WAITING", "TASK_OCCURRENCE_CONFLICT", "TASK_OCCURRENCE_AMBIGUOUS",
                    "TASK_CASE_MISMATCH", "COMMAND_REPLAY_CONFLICT" -> "This case changed. Refresh and try again.";
            default -> GENERIC_MESSAGE;
        };
    }

    public static String code(HttpClientErrorException refused) {
        try {
            String code = JSON.readTree(refused.getResponseBodyAsByteArray()).path("code").asString("");
            return code.matches("[A-Z][A-Z0-9_]{0,79}") ? code : null;
        } catch (RuntimeException invalidResponse) {
            return null;
        }
    }
}
