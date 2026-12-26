package com.uobkh.workflowplatform.workflowtask.api;

import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tasks")
public class WorkflowTaskController {

    private final WorkflowTaskService service;

    public WorkflowTaskController(WorkflowTaskService service) {
        this.service = service;
    }

    @GetMapping
    public List<TaskResponse> list(@RequestParam(required = false) String assignee,
                                   @RequestParam(required = false) String candidateGroup,
                                   @RequestParam(required = false) String processInstanceId) {
        return service.list(assignee, candidateGroup, processInstanceId);
    }

    @GetMapping("/{id}")
    public TaskResponse get(@PathVariable String id) {
        return service.get(id);
    }

    @GetMapping("/case-page")
    public List<ProcessTasksResponse> casePage(@RequestParam List<String> processInstanceIds) {
        return service.casePage(processInstanceIds);
    }

    @PostMapping("/{id}/claim")
    public TaskResponse claim(@PathVariable String id, @Valid @RequestBody ClaimTaskRequest request,
                              @RequestHeader(name = "X-Actor", defaultValue = "system") String actor,
                              HttpServletRequest servletRequest) {
        return service.claim(id, request.assignee(), actor, traceId(servletRequest), servletRequest.getHeader("X-Delegation-Key"), servletRequest.getHeader("X-User-Roles"));
    }

    @PutMapping("/{id}/assignee")
    public TaskResponse assign(@PathVariable String id, @Valid @RequestBody AssignTaskRequest request,
                               @RequestHeader(name = "X-Actor", defaultValue = "system") String actor,
                               HttpServletRequest servletRequest) {
        return service.assign(id, request.assignee(), actor, traceId(servletRequest), servletRequest.getHeader("X-Delegation-Key"), servletRequest.getHeader("X-User-Roles"));
    }

    @PostMapping("/{id}/complete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void complete(@PathVariable String id, @RequestBody CompleteTaskRequest request,
                         @RequestHeader(name = "X-Actor", defaultValue = "system") String actor,
                         HttpServletRequest servletRequest) {
        service.complete(id, request.variables(), actor, traceId(servletRequest), servletRequest.getHeader("X-Delegation-Key"), servletRequest.getHeader("X-User-Roles"));
    }

    private static String traceId(HttpServletRequest request) {
        Object traceId = request.getAttribute("traceId");
        return traceId == null ? null : traceId.toString();
    }
}

