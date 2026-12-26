package com.uobkh.workflowplatform.workflowtask.api;

import java.util.List;

/** Fresh task presentation for one requested process tree; unavailable never means an empty task list. */
public record ProcessTasksResponse(String processInstanceId, boolean available, List<TaskResponse> tasks) {}
