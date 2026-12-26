package com.uobkh.workflowplatform.executionhistory.api;

import java.util.List;

public record ExecutionTimelinePageResponse(
        List<ExecutionTimelineEventResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last
) {
}
