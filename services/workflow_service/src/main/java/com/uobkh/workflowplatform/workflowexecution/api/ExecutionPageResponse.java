package com.uobkh.workflowplatform.workflowexecution.api;

import java.util.List;

public record ExecutionPageResponse(
        List<ExecutionSummaryResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last
) {
    public static ExecutionPageResponse empty(int page, int size) {
        return new ExecutionPageResponse(List.of(), page, size, 0, 0, page == 0, true);
    }
}
