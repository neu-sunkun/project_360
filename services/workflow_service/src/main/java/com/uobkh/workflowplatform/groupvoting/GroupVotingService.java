package com.uobkh.workflowplatform.groupvoting;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.serviceoperation.CaseOrigin;
import com.uobkh.workflowplatform.common.PlatformBpmn;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.UserTask;
import com.uobkh.workflowplatform.delegation.DelegationAuthorization;
import com.uobkh.workflowplatform.directory.*;
import java.util.*;
import org.flowable.engine.*;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.task.service.delegate.DelegateTask;
import org.flowable.task.api.Task;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Voting projection and native multi-instance engine commands share the application transaction. */
@Service("groupVoting")
public class GroupVotingService {
    public static final String NS = PlatformBpmn.APP_NS;
    public static final String BLOCKED = "__groupVotingBlocked";
    private final JdbcTemplate db;
    private final CaseOrigin caseOrigin;
    private final ApprovalGroups groups;
    private final UserDirectory directory;
    private final ApprovalCaseCreators creators;
    private final HistoryService history;
    private final RuntimeService runtime;
    private final DelegationAuthorization auth;
    private final TaskService tasks;
    private final RepositoryService definitions;

    public GroupVotingService(JdbcTemplate db, ApprovalGroups groups, UserDirectory directory, ApprovalCaseCreators creators,
                              HistoryService history, RuntimeService runtime, DelegationAuthorization auth,
                              TaskService tasks, RepositoryService definitions, CaseOrigin caseOrigin) {
        this.db = db; this.groups = groups; this.directory = directory; this.creators = creators;
        this.history = history; this.runtime = runtime; this.auth = auth;
        this.tasks = tasks; this.definitions = definitions; this.caseOrigin = caseOrigin;
    }

    @Transactional
    public List<String> begin(DelegateExecution execution) {
        var element = requireVoting(execution);
        int approvals = threshold(execution, element, "approvalsRequired");
        int rejections = threshold(execution, element, "rejectionsRequired");
        execution = multiInstanceRoot(execution);
        String id = execution.getId();
        if (db.queryForObject("SELECT count(*) FROM application.approval_vote_stage WHERE id=?", Integer.class, id) > 0)
            return voters(id);
        String groupId = element.getAttributeValue(NS, "approvalGroupId");
        String root = root(execution.getProcessInstanceId());
        Eligibility selection = evaluate(root, groupId, approvals, rejections);
        String creator = selection.creator(), reason = selection.reason(), groupName = selection.groupName();
        List<DirectoryUser> eligible = selection.members();
        db.update("INSERT INTO application.approval_vote_stage(id,root_process_id,process_id,activity_id,activity_name,group_id,group_name,creator_id,approvals_required,rejections_required,status,blocked_reason) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                id, root, execution.getProcessInstanceId(), element.getId(), element.getName(), groupId, groupName,
                creator, approvals, rejections, reason == null ? "PENDING" : "BLOCKED", reason);
        for (var member : eligible)
            db.update("INSERT INTO application.approval_vote_member(stage_id,user_id,user_name) VALUES (?,?,?)", id, member.id(), member.name());
        return voters(id);
    }

    record Eligibility(String groupName, String creator, List<DirectoryUser> members, String reason) { }

    Eligibility evaluate(String root, String groupId, int approvals, int rejections) {
        String creator = null, reason = null, groupName = groupId;
        List<DirectoryUser> eligible = new ArrayList<>();
        try {
            var group = groups.require(groupId);
            groupName = group.name();
            var process = history.createHistoricProcessInstanceQuery().processInstanceId(root).singleResult();
            if (process == null || !"CASE".equals(process.getReferenceType()))
                throw new IllegalArgumentException("A case with a verified creator is required");
            String foundCreator = creators.require(process.getReferenceId(), process.getBusinessKey());
            if (ApprovalCaseCreators.isLocal(foundCreator))
                throw new IllegalStateException("A case with a verified creator is required");
            creator = foundCreator;
            long directoryDeadline = System.nanoTime() + java.time.Duration.ofSeconds(15).toNanos();
            for (String user : group.members()) {
                if (user.equals(creator)) continue;
                if (System.nanoTime() > directoryDeadline) throw new IllegalStateException("Directory snapshot time budget exceeded");
                try {
                    DirectoryUser member = directory.requireAvailable(user);
                    if (member.enabled() && user.equals(member.id())) eligible.add(member);
                } catch (ApiException error) {
                    if (!"DIRECTORY_USER_UNAVAILABLE".equals(error.getCode())) throw error;
                }
            }
            int size = eligible.size();
            if (size < approvals || size < rejections)
                reason = "Insufficient eligible voters after excluding the case creator and unavailable members";
            else if (approvals + rejections > size + 1)
                reason = "These thresholds can exhaust all votes without a result; reduce a threshold";
        } catch (RuntimeException unavailable) {
            // A non-voting wait task preserves the case and prevents an empty multi-instance auto-completion.
            reason = "Approval group or original case creator could not be verified; operator review is required";
        }
        return new Eligibility(groupName, creator, List.copyOf(eligible), reason);
    }

    private List<String> voters(String stage) {
        if ("BLOCKED".equals(db.queryForObject("SELECT status FROM application.approval_vote_stage WHERE id=?", String.class, stage)))
            return List.of(BLOCKED);
        return db.queryForList("SELECT user_id FROM application.approval_vote_member WHERE stage_id=? ORDER BY user_id", String.class, stage);
    }

    /** Create listener binds the actual engine task to its immutable voter snapshot. */
    @Transactional
    public void created(DelegateTask task) {
        String execution = task.getExecutionId();
        for (int depth = 0; execution != null && depth < 64; depth++) {
            var found = db.queryForList("SELECT id,status FROM application.approval_vote_stage WHERE id=?", execution);
            if (!found.isEmpty()) {
                if ("BLOCKED".equals(found.getFirst().get("status")))
                    db.update("UPDATE application.approval_vote_stage SET blocked_task_id=? WHERE id=?", task.getId(), execution);
                else if (db.update("UPDATE application.approval_vote_member SET task_id=? WHERE stage_id=? AND user_id=? AND task_id IS NULL", task.getId(), execution, task.getAssignee()) != 1)
                    throw new IllegalStateException("Voting task has no unique snapshotted member");
                return;
            }
            var current = runtime.createExecutionQuery().executionId(execution).singleResult();
            execution = current == null ? null : current.getParentId();
        }
        throw new IllegalStateException("Voting task has no stage");
    }

    public boolean finished(DelegateExecution execution) {
        requireVoting(execution);
        execution = multiInstanceRoot(execution);
        String status = db.queryForObject("SELECT status FROM application.approval_vote_stage WHERE id=?", String.class, execution.getId());
        return List.of("APPROVED", "REJECTED").contains(status);
    }

    private UserTask requireVoting(DelegateExecution execution) {
        if (!(execution.getCurrentFlowElement() instanceof UserTask task)
                || task.getLoopCharacteristics() == null || !"GROUP_VOTING".equals(task.getAttributeValue(NS, "approvalMode"))
                || !PlatformBpmn.VOTING_BEGIN.equals(task.getLoopCharacteristics().getInputDataItem())
                || !PlatformBpmn.VOTING_FINISHED.equals(task.getLoopCharacteristics().getCompletionCondition())
                || task.getAttributeValue(NS, "approvalGroupId") == null)
            throw com.uobkh.workflowplatform.expressionsandbox.SandboxRefusal.platform(execution, "groupVoting.position");
        return task;
    }

    private int threshold(DelegateExecution execution, UserTask task, String field) {
        try {
            int threshold = Integer.parseInt(task.getAttributeValue(NS, field));
            if (threshold < 1 || threshold > 100) throw new NumberFormatException();
            return threshold;
        } catch (NumberFormatException invalid) {
            throw com.uobkh.workflowplatform.expressionsandbox.SandboxRefusal.platform(execution, "groupVoting.threshold");
        }
    }

    private DelegateExecution multiInstanceRoot(DelegateExecution execution) {
        for (int depth=0; execution != null && depth<64; depth++, execution=execution.getParent())
            if (execution.isMultiInstanceRoot()) return execution;
        throw new IllegalStateException("Group voting requires a native multi-instance root");
    }

    public boolean contains(String task) { return isVoting(tasks.createTaskQuery().taskId(task).singleResult()); }
    private boolean isVoting(Task task) {
        return task != null && isVoting(taskElement(task));
    }
    private FlowElement taskElement(Task task) {
        return definitions.getBpmnModel(task.getProcessDefinitionId()).getFlowElement(task.getTaskDefinitionKey());
    }
    private static boolean isVoting(FlowElement element) {
        return "GROUP_VOTING".equals(element.getAttributeValue(NS, "approvalMode"));
    }
    private String stageId(String task) {
        var rows = db.queryForList("SELECT stage_id FROM application.approval_vote_member WHERE task_id=? UNION ALL SELECT id FROM application.approval_vote_stage WHERE blocked_task_id=?", String.class, task, task);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void guardAssignment(String task) {
        if (contains(task)) throw error(HttpStatus.CONFLICT, "GROUP_VOTING_ASSIGNMENT_FIXED", "Group votes cannot be claimed, reassigned or delegated");
    }

    /** Lock before touching engine state, so simultaneous opposite threshold votes have one winner. */
    @Transactional
    public boolean vote(Task task, Map<String, Object> variables, String actor) {
        if (!isVoting(task)) return false;
        caseOrigin.requireInternal(task.getProcessInstanceId());
        if (!auth.entra()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "GROUP_VOTING_AUTH_REQUIRED", "Group voting requires validated Entra authentication");
        auth.require(null, actor);
        return recordVote(task, variables, actor);
    }

    /** Service callers reach this after the persisted authorization and current task checks. */
    @Transactional
    public boolean voteForService(Task task, Map<String, Object> variables, String actor) {
        return isVoting(task) && recordVote(task, variables, actor);
    }

    public void requireEligibleVoter(Task task, String actor) {
        if (!isVoting(task)) return;
        String stage = requireStage(task);
        var row = db.queryForMap("SELECT * FROM application.approval_vote_stage WHERE id=?", stage);
        requireEligibleVoter(task, actor, stage, row);
    }

    private String requireStage(Task task) {
        String stage = stageId(task.getId());
        if (stage == null) throw error(HttpStatus.CONFLICT, "GROUP_VOTING_STATE_MISSING", "The voting snapshot is unavailable");
        return stage;
    }

    private void requireEligibleVoter(Task task, String actor, String stage, Map<String, Object> row) {
        if (!"PENDING".equals(row.get("status"))) throw error(HttpStatus.CONFLICT, "GROUP_VOTING_CLOSED", "This voting stage is blocked or already decided");
        var member = db.queryForList("SELECT user_id FROM application.approval_vote_member WHERE stage_id=? AND task_id=?", String.class, stage, task.getId());
        if (member.size() != 1 || !member.getFirst().equals(actor) || !actor.equals(task.getAssignee()) || actor.equals(row.get("creator_id")))
            throw error(HttpStatus.FORBIDDEN, "GROUP_VOTING_FORBIDDEN", "Only the eligible assigned voter may record this decision");
        if (!directory.requireAvailable(actor).enabled()) throw error(HttpStatus.FORBIDDEN, "GROUP_VOTING_FORBIDDEN", "The voter is unavailable");
    }

    private boolean recordVote(Task task, Map<String, Object> variables, String actor) {
        String stage = requireStage(task);
        var row = db.queryForMap("SELECT * FROM application.approval_vote_stage WHERE id=? FOR UPDATE", stage);
        requireEligibleVoter(task, actor, stage, row);
        if (!(variables.get("approved") instanceof Boolean approved)
                || variables.keySet().stream().anyMatch(key -> !Set.of("approved", "approvedBy", "approvalComment").contains(key)))
            throw error(HttpStatus.BAD_REQUEST, "GROUP_VOTING_DECISION_INVALID", "Submit one approval decision and an optional comment");
        Object value = variables.get("approvalComment");
        if (value != null && (!(value instanceof String) || ((String) value).length() > 2000))
            throw error(HttpStatus.BAD_REQUEST, "GROUP_VOTING_COMMENT_INVALID", "Use a comment of up to 2000 characters");
        int inserted = db.update("INSERT INTO application.approval_vote(stage_id,user_id,task_id,approved,comment) VALUES (?,?,?,?,?) ON CONFLICT DO NOTHING", stage, actor, task.getId(), approved, Objects.toString(value, ""));
        if (inserted != 1) throw error(HttpStatus.CONFLICT, "GROUP_VOTING_ALREADY_VOTED", "This voter has already recorded a decision");
        int count = db.queryForObject("SELECT count(*) FROM application.approval_vote WHERE stage_id=? AND approved=?", Integer.class, stage, approved);
        int required = ((Number) row.get(approved ? "approvals_required" : "rejections_required")).intValue();
        if (count >= required) {
            db.update("UPDATE application.approval_vote_stage SET status=?,decided_at=now() WHERE id=?", approved ? "APPROVED" : "REJECTED", stage);
            runtime.setVariable(task.getProcessInstanceId(), "approved", approved);
        }
        return true;
    }

    public record TaskVoting(String stageId, String status, int approvalsRequired, int rejectionsRequired,
                             long approvals, long rejections, String blockedReason, boolean canVote,
                             String groupId, String groupName, boolean canChangeGroup) { }
    public TaskVoting taskVoting(Task task) {
        return taskVoting(task, null);
    }

    public TaskVoting taskVoting(Task task, CaseOrigin.Origin projectionOrigin) {
        if (task == null) return null;
        FlowElement element = taskElement(task);
        if (!isVoting(element)) return null;
        String stage = stageId(task.getId());
        if (stage == null) return null;
        var row = db.queryForMap("SELECT * FROM application.approval_vote_stage WHERE id=?", stage);
        var request = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        Object identity = request == null ? null : request.getAttribute(com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity.class.getName(), 0);
        var origin = projectionOrigin == null ? caseOrigin.of(task.getProcessInstanceId()) : projectionOrigin;
        boolean userActions = !origin.external()
                && (origin.classified() || element.getAttributeValue(NS, "delegatedService") == null);
        boolean canVote = userActions && "PENDING".equals(row.get("status")) && identity instanceof com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity verified
                && verified.actor().equals(task.getAssignee()) && !verified.actor().equals(row.get("creator_id"));
        boolean canChangeGroup = userActions && "BLOCKED".equals(row.get("status")) && !task.isSuspended()
                && identity instanceof com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity verified
                && DelegationAuthorization.supervisor(verified.roles());
        return new TaskVoting(stage, (String) row.get("status"), ((Number)row.get("approvals_required")).intValue(),
                ((Number)row.get("rejections_required")).intValue(), votes(stage, true), votes(stage, false), (String)row.get("blocked_reason"), canVote,
                (String)row.get("group_id"), (String)row.get("group_name"), canChangeGroup);
    }
    private long votes(String stage, boolean approved) {
        return db.queryForObject("SELECT count(*) FROM application.approval_vote WHERE stage_id=? AND approved=?", Long.class, stage, approved);
    }
    @Transactional(readOnly = true)
    public List<Map<String,Object>> stages(String process) {
        String root = root(process);
        return db.queryForList("SELECT * FROM application.approval_vote_stage WHERE root_process_id=? ORDER BY created_at,id", root).stream().map(row -> {
            String stage = (String) row.get("id");
            Map<String,Object> result = new LinkedHashMap<>();
            result.put("id", stage); result.put("processInstanceId", row.get("process_id"));
            result.put("activityId", row.get("activity_id")); result.put("name", row.get("activity_name"));
            result.put("groupName", row.get("group_name")); result.put("status", row.get("status"));
            result.put("approvalsRequired", row.get("approvals_required")); result.put("rejectionsRequired", row.get("rejections_required"));
            result.put("approvals", votes(stage,true)); result.put("rejections", votes(stage,false));
            result.put("blockedReason", row.get("blocked_reason"));
            result.put("members", db.queryForList("SELECT m.user_id AS \"userId\",m.user_name AS \"name\",m.task_id AS \"taskId\",v.approved,v.voted_at AS \"votedAt\" FROM application.approval_vote_member m LEFT JOIN application.approval_vote v ON v.stage_id=m.stage_id AND v.user_id=m.user_id WHERE m.stage_id=? ORDER BY m.user_name,m.user_id", stage));
            return result;
        }).toList();
    }
    private String root(String process) {
        for (int depth=0; depth<64; depth++) {
            var current = history.createHistoricProcessInstanceQuery().processInstanceId(process).singleResult();
            if (current == null) throw error(HttpStatus.NOT_FOUND, "PROCESS_NOT_FOUND", "Process instance was not found");
            if (current.getSuperProcessInstanceId() == null) return process;
            process = current.getSuperProcessInstanceId();
        }
        throw new IllegalStateException("Process nesting exceeds supported depth");
    }
    private static ApiException error(HttpStatus status, String code, String message) { return new ApiException(status, code, message); }
}
