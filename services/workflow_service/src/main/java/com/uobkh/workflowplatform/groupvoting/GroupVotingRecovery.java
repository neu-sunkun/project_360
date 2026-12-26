package com.uobkh.workflowplatform.groupvoting;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.serviceoperation.CaseOrigin;
import com.uobkh.workflowplatform.delegation.DelegationAuthorization;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import java.util.Map;
import java.util.Objects;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;

/** Explicit recovery of a paused, vote-free stage; active voter assignments remain immutable. */
@Service
public class GroupVotingRecovery {
    private final JdbcTemplate db;
    private final CaseOrigin caseOrigin;
    private final GroupVotingService voting;
    private final RuntimeService runtime;
    private final TaskService tasks;
    private final DelegationAuthorization auth;
    private final ExecutionAuditService audit;
    private final ExecutionContextResolver contexts;

    public GroupVotingRecovery(JdbcTemplate db, GroupVotingService voting, RuntimeService runtime,
            TaskService tasks, DelegationAuthorization auth, ExecutionAuditService audit,
            ExecutionContextResolver contexts, CaseOrigin caseOrigin) {
        this.db = db; this.voting = voting; this.runtime = runtime; this.tasks = tasks;
        this.auth = auth; this.audit = audit; this.contexts = contexts; this.caseOrigin = caseOrigin;
    }

    @Transactional
    public void changeGroup(String taskId, ChangeGroup request, String actor, String traceId) {
        requireSupervisor(actor);
        var rows = db.queryForList("SELECT * FROM application.approval_vote_stage WHERE id=? FOR UPDATE", request.stageId());
        if (rows.size() != 1) throw conflict("The voting stage changed; refresh the case before trying again");
        var stage = rows.getFirst();
        if (!"BLOCKED".equals(stage.get("status")) || !taskId.equals(stage.get("blocked_task_id")))
            throw conflict("Only the current paused group-voting task can change approval group");
        if (db.queryForObject("SELECT count(*) FROM application.approval_vote WHERE stage_id=?", Long.class, request.stageId()) != 0)
            throw conflict("A voting stage with recorded decisions cannot change approval group");
        var task = tasks.createTaskQuery().taskId(taskId).active().singleResult();
        if (task == null || task.isSuspended() || !Objects.equals(task.getProcessInstanceId(), stage.get("process_id")))
            throw conflict("The paused task is no longer active; refresh the case");
        caseOrigin.requireInternal(task.getProcessInstanceId());
        var parent = runtime.createExecutionQuery().executionId(task.getExecutionId()).singleResult();
        if (parent == null || !request.stageId().equals(parent.getParentId()))
            throw conflict("The paused voting execution changed; refresh the case");
        var body = runtime.createExecutionQuery().executionId(request.stageId()).singleResult();
        if (body == null || body.getParentId() == null)
            throw conflict("The paused voting body changed; refresh the case");
        var selection = voting.evaluate((String)stage.get("root_process_id"), request.groupId(),
                ((Number)stage.get("approvals_required")).intValue(), ((Number)stage.get("rejections_required")).intValue());
        if (selection.reason() != null)
            throw new ApiException(HttpStatus.CONFLICT, "GROUP_VOTING_GROUP_INELIGIBLE", selection.reason());
        var before = snapshot(request.stageId());
        // No votes or voter tasks exist in BLOCKED. Preserve the replaced snapshot in the same audit transaction.
        db.update("DELETE FROM application.approval_vote_member WHERE stage_id=?", request.stageId());
        for (var member : selection.members())
            db.update("INSERT INTO application.approval_vote_member(stage_id,user_id,user_name) VALUES (?,?,?)",
                    request.stageId(), member.id(), member.name());
        db.update("UPDATE application.approval_vote_stage SET group_id=?,group_name=?,creator_id=?,status='PENDING',blocked_reason=NULL,blocked_task_id=NULL WHERE id=?",
                request.groupId(), selection.groupName(), selection.creator(), request.stageId());
        // Add every native voter before removing the placeholder, so the multi-instance body cannot finish empty.
        for (var member : selection.members())
            runtime.addMultiInstanceExecution((String)stage.get("activity_id"), body.getParentId(),
                    Map.of("__groupVotingVoter", member.id()));
        runtime.deleteMultiInstanceExecution(task.getExecutionId(), false);
        audit.record(contexts.resolve(task.getProcessInstanceId()), "GROUP_VOTING_GROUP_CHANGED",
                (String)stage.get("activity_id"), taskId, actor, "API", "PENDING", traceId,
                "Paused approval group changed and voting resumed",
                Map.of("groupVotingStageId", request.stageId(), "reason", request.reason().trim(),
                        "before", before, "after", snapshot(request.stageId())));
    }

    private Map<String,Object> snapshot(String id) {
        var result = db.queryForMap("SELECT group_id,group_name,creator_id,approvals_required,rejections_required,status,blocked_reason,blocked_task_id FROM application.approval_vote_stage WHERE id=?", id);
        result.put("members", db.queryForList("SELECT user_id,user_name,task_id FROM application.approval_vote_member WHERE stage_id=? ORDER BY user_id", id));
        return result;
    }

    private void requireSupervisor(String actor) {
        if (!auth.entra()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GROUP_VOTING_AUTH_REQUIRED", "Group recovery requires validated Entra authentication");
        auth.require(null, actor);
        var attributes = RequestContextHolder.getRequestAttributes();
        var identity = attributes == null ? null : attributes.getAttribute(DelegationEntraTokens.Identity.class.getName(), 0);
        if (!(identity instanceof DelegationEntraTokens.Identity verified) || !verified.actor().equals(actor)
                || !DelegationAuthorization.supervisor(verified.roles()))
            throw new ApiException(HttpStatus.FORBIDDEN, "GROUP_VOTING_RECOVERY_FORBIDDEN", "A verified supervisor role is required to change the paused approval group");
    }

    private static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, "GROUP_VOTING_RECOVERY_CONFLICT", message);
    }

    public record ChangeGroup(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=64) String stageId,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Pattern(regexp="(?:local-[a-z0-9-]{1,80}|rbac-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})") String groupId,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=1000) String reason) { }
}
