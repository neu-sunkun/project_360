package com.uobkh.workflowplatform.serviceoperation;

import java.util.Map;

public final class DelegatedTaskDtos {
    private DelegatedTaskDtos() { }
    public record Occurrence(String taskId, String processInstanceId, String taskDefinitionKey,
                             long revision, String caseReference, String caseNumber, String assignee) { }
    public record AuthorizationRequest(String taskId, String processInstanceId, String taskDefinitionKey,
                                       String caseReference, String caseNumber, Long expectedRevision,
                                       String commandId, String humanActor) { }
    public record AuthorizationResponse(boolean authorized, String commandId, long revision) { }
    public record CompletionRequest(String taskId, String processInstanceId, String taskDefinitionKey, String caseReference,
                                    String caseNumber, Long expectedRevision, String commandId,
                                    String humanActor, Map<String, Object> variables) {
        public AuthorizationRequest authorization() {
            return new AuthorizationRequest(taskId, processInstanceId, taskDefinitionKey, caseReference, caseNumber,
                    expectedRevision, commandId, humanActor);
        }

        public CompletionRequest {
            variables = variables == null ? Map.of() : Map.copyOf(variables);
        }
    }
    public record CompletionResponse(String outcome, String commandId, String taskId,
                                     String processInstanceId, long revision) { }
}
