package com.uobkh.workflowplatform.definitionaudit.api;

import java.util.List;

public record DefinitionAuditPageResponse(
        List<DefinitionAuditEventResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last
) {
    public DefinitionAuditPageResponse {
        items = List.copyOf(items);
    }
}
