package com.uobkh.workflowplatform.executionhistory.api;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/incidents")
public class ExecutionIncidentController {

    private final ExecutionIncidentService service;

    public ExecutionIncidentController(ExecutionIncidentService service) {
        this.service = service;
    }

    @GetMapping
    public ExecutionIncidentPageResponse list(@RequestParam(required = false) String status,
                                              @RequestParam(required = false) String severity,
                                              @RequestParam(required = false) String category,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "25") int size) {
        validatePage(page, size);
        return service.global(status, severity, category, page, size);
    }

    @GetMapping("/{id}")
    public ExecutionIncidentDetailResponse detail(@PathVariable UUID id) {
        return service.detail(id);
    }

    public static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGE",
                    "page must be zero or greater and size must be between 1 and 100");
        }
    }
}
