package com.uobkh.workflowplatform.common.api;

import java.time.Instant;
import java.util.List;

public record ApiError(
        Instant timestamp,
        int status,
        String code,
        String message,
        String traceId,
        List<String> details
) {
}

