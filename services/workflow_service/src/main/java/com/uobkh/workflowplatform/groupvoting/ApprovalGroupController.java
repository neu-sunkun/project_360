package com.uobkh.workflowplatform.groupvoting;

import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ApprovalGroupController {
    private final ApprovalGroups groups;
    private final GroupVotingService voting;
    public ApprovalGroupController(ApprovalGroups groups, GroupVotingService voting) { this.groups=groups; this.voting=voting; }
    @GetMapping("/approval-groups") public Object groups(@RequestParam(defaultValue="")String search,
            @RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size) { return groups.search(search,page,size); }
    @GetMapping("/approval-groups/{id}") public ApprovalGroups.Summary summary(@PathVariable String id) { return groups.summary(id); }
    @GetMapping("/process-instances/{id}/group-voting") public List<Map<String,Object>> stages(@PathVariable String id) { return voting.stages(id); }
}
