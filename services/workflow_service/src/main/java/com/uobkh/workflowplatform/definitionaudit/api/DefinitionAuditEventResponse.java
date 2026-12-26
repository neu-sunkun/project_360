package com.uobkh.workflowplatform.definitionaudit.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record DefinitionAuditEventResponse(
        long id,
        String definitionType,
        UUID definitionId,
        String definitionKey,
        Integer version,
        String action,
        String actor,
        Instant occurredAt,
        String summary,
        Map<String, Object> details
) { }
