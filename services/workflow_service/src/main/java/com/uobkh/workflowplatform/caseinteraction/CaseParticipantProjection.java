package com.uobkh.workflowplatform.caseinteraction;

import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.delegation.DelegationRepository;
import java.util.*;
import java.util.regex.Pattern;
import org.flowable.engine.HistoryService;
import org.flowable.engine.TaskService;
import org.flowable.identitylink.api.IdentityLinkInfo;
import org.flowable.identitylink.api.IdentityLinkType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CaseParticipantProjection {
    private static final String UUID = "[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}";
    private static final Pattern GROUP = Pattern.compile("(?:rbac-" + UUID + "|" + UUID + "|entra-group-" + UUID + "-" + UUID + ")");
    private final CaseInteractionOutbox outbox;
    private final TaskService tasks;
    private final HistoryService history;
    private final DelegationRepository delegations;

    public CaseParticipantProjection(CaseInteractionOutbox outbox, TaskService tasks, HistoryService history,
                                     DelegationRepository delegations) {
        this.outbox = outbox;
        this.tasks = tasks;
        this.history = history;
        this.delegations = delegations;
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Snapshot read(long caseId, String rootId, String taskId) {
        var capture = outbox.participantCapture(caseId,taskId);
        var participants = new LinkedHashSet<Principal>();
        var task = tasks.createTaskQuery().taskId(taskId).singleResult();
        var historic = task == null ? history.createHistoricTaskInstanceQuery().taskId(taskId).singleResult() : null;
        String assignee = task != null ? task.getAssignee() : historic == null ? capture.reassignedTo() : historic.getAssignee();
        String delegator = assignee == null ? null : delegations.transfer(taskId)
                    .filter(transfer -> (Set.of("ACTIVE","NEEDS_ATTENTION").contains(transfer.status())
                            || (task == null && "COMPLETED".equals(transfer.status())))
                            && assignee.equals(transfer.effectiveAssignee())
                            && !assignee.equals(transfer.originalAssignee()))
                    .map(transfer -> transfer.originalAssignee()).orElse(null);
        List<? extends IdentityLinkInfo> links;
        boolean candidatesHidden = capture.reassignedTo() != null;
        if (candidatesHidden) {
            links = List.of();
        } else if (task != null) {
            links = tasks.getIdentityLinksForTask(taskId);
        } else {
            links = history.getHistoricIdentityLinksForTask(taskId);
        }
        if (delegator == null) {
            user(participants,assignee,"ASSIGNEE");
        } else {
            user(participants,delegator,"DELEGATOR");
            if (task != null) user(participants,assignee,"DELEGATE");
        }
        for (var link : links) {
            if (!IdentityLinkType.CANDIDATE.equals(link.getType())) continue;
            String group = link.getGroupId();
            if (group != null && GROUP.matcher(group).matches()) {
                participants.add(new Principal("GROUP",group,"CANDIDATE_GROUP",null,null));
            }
            user(participants,link.getUserId(),"CANDIDATE");
        }
        user(participants,capture.completedActor(),"COMPLETED_BY");
        return new Snapshot(rootId,taskId,capture.generation(),task == null,historic != null,candidatesHidden,List.copyOf(participants));
    }

    private static void user(Set<Principal> participants, String actor, String role) {
        if (DelegationEntraTokens.isActor(actor)) participants.add(new Principal("USER",actor,role,null,null));
    }

    public record Principal(String principalType, String principalId, String role, String displayName, String email) {}
    public record Snapshot(String rootProcessId, String taskId, long sequence, boolean ended, boolean terminalHistory, boolean candidatesHidden,
                           List<Principal> participants) {
        @com.fasterxml.jackson.annotation.JsonProperty("bindingVersion")
        public int bindingVersion() { return 4; }
    }
}
