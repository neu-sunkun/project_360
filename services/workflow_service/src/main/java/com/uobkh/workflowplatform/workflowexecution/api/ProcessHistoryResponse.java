package com.uobkh.workflowplatform.workflowexecution.api;

import java.util.List;

public record ProcessHistoryResponse(String processInstanceId, List<HistoryActivityResponse> activities) {
}

