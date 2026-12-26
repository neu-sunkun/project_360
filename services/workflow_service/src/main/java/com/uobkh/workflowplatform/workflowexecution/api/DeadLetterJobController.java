package com.uobkh.workflowplatform.workflowexecution.api;

import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentController;
import com.uobkh.workflowplatform.workflowexecution.application.DeadLetterJobQuery;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/dead-letter-jobs")
public class DeadLetterJobController {
    private final DeadLetterJobQuery query;
    public DeadLetterJobController(DeadLetterJobQuery query) { this.query = query; }

    @GetMapping
    public DeadLetterJobQuery.Page list(@RequestParam(defaultValue="ACTIVE") String status,
                                       @RequestParam(defaultValue="0") int page,
                                       @RequestParam(defaultValue="25") int size) {
        ExecutionIncidentController.validatePage(page, size);
        return query.list(status, page, size);
    }
}
