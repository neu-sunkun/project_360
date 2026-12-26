package com.uobkh.workflowplatform.serviceoperation;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/internal/task-operations")
public class ServiceOperationController {
    private final ServiceOperationTrust trust;
    private final DelegatedTaskService tasks;
    public ServiceOperationController(ServiceOperationTrust trust, DelegatedTaskService tasks) { this.trust = trust; this.tasks = tasks; }

    @GetMapping("/occurrence")
    public DelegatedTaskDtos.Occurrence occurrence(@RequestParam String processInstanceId,
                                                   @RequestParam String taskDefinitionKey,
                                                   @RequestParam String caseReference,
                                                   @RequestParam(required = false) String caseNumber,
                                                   @RequestParam(required = false) String taskId,
                                                   HttpServletRequest request) {
        String caller = trust.require(request);
        return tasks.occurrence(processInstanceId, taskDefinitionKey, caseReference, caseNumber, taskId, caller, trust);
    }

    @PostMapping("/authorize")
    public DelegatedTaskDtos.AuthorizationResponse authorize(@RequestBody DelegatedTaskDtos.AuthorizationRequest body,
                                                             HttpServletRequest request) {
        String caller = trust.require(request);
        var proofs = java.util.Collections.list(request.getHeaders(UserProofVerifier.HEADER));
        return tasks.authorize(body, caller, trust, proofs.size() == 1 ? proofs.getFirst() : null);
    }

    @PostMapping("/complete")
    public DelegatedTaskDtos.CompletionResponse complete(@RequestBody DelegatedTaskDtos.CompletionRequest body,
                                                         HttpServletRequest request) {
        String caller = trust.require(request);
        Object trace = request.getAttribute("traceId");
        return tasks.complete(body, caller, trust, Objects.toString(trace, null));
    }

    @GetMapping("/commands/{commandId}")
    public DelegatedTaskDtos.CompletionResponse command(@PathVariable String commandId,
                                                        HttpServletRequest request) {
        String caller = trust.require(request);
        return tasks.command(commandId, caller, trust);
    }
}
