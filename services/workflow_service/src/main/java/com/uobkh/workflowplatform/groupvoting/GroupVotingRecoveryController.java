package com.uobkh.workflowplatform.groupvoting;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/tasks")
public class GroupVotingRecoveryController {
    private final GroupVotingRecovery recovery;
    public GroupVotingRecoveryController(GroupVotingRecovery recovery) { this.recovery = recovery; }

    @PutMapping("/{taskId}/approval-group")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void change(@PathVariable String taskId, @Valid @RequestBody GroupVotingRecovery.ChangeGroup body,
            @RequestHeader(value="X-Actor", defaultValue="system") String actor, HttpServletRequest request) {
        recovery.changeGroup(taskId, body, actor, java.util.Objects.toString(request.getAttribute("traceId"), null));
    }
}
