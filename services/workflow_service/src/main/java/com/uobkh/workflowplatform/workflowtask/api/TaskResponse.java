package com.uobkh.workflowplatform.workflowtask.api;

import java.time.Instant;
import java.util.List;

public record TaskResponse(
        String id,
        String name,
        String taskDefinitionKey,
        String processInstanceId,
        String processDefinitionId,
        String assignee,
        List<String> candidateGroups,
        Instant createdAt,
        Integer priority,
        String formKey,
        String completionAction,
        com.uobkh.workflowplatform.groupvoting.GroupVotingService.TaskVoting groupVoting,
        boolean canApprove,
        boolean canComplete,
        boolean canReassign,
        String externalApplication
) {
}
