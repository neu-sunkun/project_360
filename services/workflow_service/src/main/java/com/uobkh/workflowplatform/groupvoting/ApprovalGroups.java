package com.uobkh.workflowplatform.groupvoting;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Operator-managed test groups. Membership grants no application role. */
@Service
public class ApprovalGroups {
    public record Group(String id, String name, List<String> members) { }
    private final List<Group> groups;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.WorkbenchRbac rbac;

    public ApprovalGroups(@Value("${approval-groups.file:}") String file, ResourceLoader resources) throws Exception {
        if (file.isBlank()) { groups = List.of(); return; }
        try (var input = resources.getResource(file).getInputStream()) {
            groups = List.copyOf(new ObjectMapper().readValue(input, new TypeReference<List<Group>>() { }));
        }
        Set<String> ids = new HashSet<>();
        if (groups.size() > 100) throw new IllegalArgumentException("At most 100 approval groups are supported");
        for (Group group : groups) {
            if (group.id() == null || !group.id().matches("local-[a-z0-9-]{1,80}") || !ids.add(group.id())
                    || group.name() == null || group.name().isBlank() || group.name().length() > 120
                    || group.members() == null || group.members().isEmpty() || group.members().size() > 100
                    || new HashSet<>(group.members()).size() != group.members().size()
                    || group.members().stream().anyMatch(id -> id == null || !com.uobkh.workflowplatform.delegation.DelegationEntraTokens.isActor(id)))
                throw new IllegalArgumentException("Invalid local approval group configuration");
        }
    }
    public record Summary(String id, String name, int memberCount) { }
    public Summary summary(String id) {
        var group = require(id);
        return new Summary(group.id(), group.name(), new HashSet<>(group.members()).size());
    }
    public Object search(String search,int page,int size){
        return gateway().groups(search,page,size);
    }
    private com.uobkh.workflowplatform.access.WorkbenchRbac gateway() {
        if (rbac == null) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "RBAC_UNAVAILABLE", "Workbench RBAC is unavailable");
        return rbac;
    }
    public Group require(String id) {
        if(id!=null&&id.matches("rbac-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")){
            var group=gateway().group(id.substring(5));
            return new Group(id,group.name(),group.members().stream().map(com.uobkh.workflowplatform.access.WorkbenchRbac.Member::id).distinct().toList());
        }
        return groups.stream().filter(group -> group.id().equals(id)).findFirst().orElseThrow(() ->
                new ApiException(HttpStatus.CONFLICT, "APPROVAL_GROUP_UNAVAILABLE", "The selected approval group is not configured"));
    }
}
