package com.uobkh.workflowplatform.workflowtask.application;

import com.uobkh.workflowplatform.common.PlatformBpmn;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionContext;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.executionhistory.IncidentInput;
import com.uobkh.workflowplatform.workflowtask.api.TaskResponse;
import com.uobkh.workflowplatform.serviceoperation.CaseOrigin;
import com.uobkh.workflowplatform.workflowtask.api.ProcessTasksResponse;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.engine.TaskService;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WorkflowTaskService {

    private final com.uobkh.workflowplatform.directory.UserDirectory directory;
    private final TaskActionAccess actionAccess;
    private final org.flowable.engine.ManagementService managementService;
    private final TaskService taskService;
    private final CaseOrigin caseOrigin;
    private final RepositoryService repositoryService;
    private final HistoryService historyService;
    private final TaskAssignmentVariables assignmentVariables;
    private final ExecutionContextResolver contextResolver;
    private final ExecutionAuditService auditService;
    private final ExecutionIncidentService incidentService;
    private final com.uobkh.workflowplatform.delegation.DelegationService delegation;
    private final com.uobkh.workflowplatform.groupvoting.GroupVotingService voting;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.WorkflowCaseAccess caseAccess;

    public WorkflowTaskService(TaskService taskService, HistoryService historyService,
                               ExecutionContextResolver contextResolver,
                               ExecutionAuditService auditService,
                               ExecutionIncidentService incidentService, RepositoryService repositoryService, com.uobkh.workflowplatform.directory.UserDirectory directory,
                               com.uobkh.workflowplatform.delegation.DelegationService delegation,
                               com.uobkh.workflowplatform.groupvoting.GroupVotingService voting,
                               TaskActionAccess actionAccess,org.flowable.engine.ManagementService managementService, CaseOrigin caseOrigin) {
        this.actionAccess=actionAccess;
        this.caseOrigin = caseOrigin;
        this.managementService=managementService;
        this.voting = voting;
        this.delegation = delegation;
        this.directory = directory;
        this.taskService = taskService;
        this.repositoryService = repositoryService;
        this.historyService = historyService;
        this.assignmentVariables = new TaskAssignmentVariables(repositoryService, historyService);
        this.contextResolver = contextResolver;
        this.auditService = auditService;
        this.incidentService = incidentService;
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> list(String assignee, String candidateGroup, String processInstanceId) {
        TaskQuery query = taskService.createTaskQuery().active();
        if (assignee != null && !assignee.isBlank()) {
            query.taskAssignee(assignee);
        }
        if (candidateGroup != null && !candidateGroup.isBlank()) {
            query.taskCandidateGroup(candidateGroup);
        }
        if (processInstanceId != null && !processInstanceId.isBlank()) {
            query.processInstanceId(processInstanceId);
        }
        var origins = taskCollectionOrigins();
        return query.orderByTaskCreateTime().asc().list().stream()
                .filter(task -> caseAccess == null || caseAccess.visibleTask(task))
                .map(task -> response(task, origins.apply(task.getProcessInstanceId()))).toList();
    }

    @Transactional(readOnly = true)
    public TaskResponse get(String id) {
        return response(task(id));
    }

    /** One bounded read for the visible Case page; no diagrams, variables, decisions or assignments. */
    @Transactional(readOnly = true)
    public List<ProcessTasksResponse> casePage(List<String> processInstanceIds) {
        if (processInstanceIds == null || processInstanceIds.isEmpty() || processInstanceIds.size() > 100
                || processInstanceIds.stream().anyMatch(id -> id == null || id.isBlank() || id.length() > 120)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TASK_PAGE", "Request between 1 and 100 process instances");
        }
        var results = new java.util.ArrayList<ProcessTasksResponse>();
        var origins = taskCollectionOrigins();
        int returned = 0;
        int[] remainingProcesses = {1000};
        for (String id : new java.util.LinkedHashSet<>(processInstanceIds)) {
            try {
                if (caseAccess == null || remainingProcesses[0] <= 0 || returned >= 5000 || !caseAccess.visibleProcess(id)) {
                    results.add(new ProcessTasksResponse(id, false, List.of()));
                    continue;
                }
                var tasks = taskService.createTaskQuery().active().processInstanceIdIn(processTree(id, remainingProcesses))
                        .orderByTaskCreateTime().asc().listPage(0, Math.min(501, 5001 - returned));
                if (tasks.size() > 500 || returned + tasks.size() > 5000) {
                    results.add(new ProcessTasksResponse(id, false, List.of()));
                    continue;
                }
                // Child tasks inherit the root's read scope; the existing response computes fresh action hints.
                var projected = tasks.isEmpty() ? List.<TaskResponse>of() : projectTasks(tasks, origins.apply(id));
                results.add(new ProcessTasksResponse(id, true, projected));
                returned += projected.size();
            } catch (RuntimeException unavailable) {
                // Preserve unrelated fresh rows; never return partial permissions for a failed process tree.
                results.add(new ProcessTasksResponse(id, false, List.of()));
            }
        }
        return List.copyOf(results);
    }

    private java.util.Set<String> processTree(String root, int[] remainingProcesses) {
        var found = new java.util.LinkedHashSet<String>();
        found.add(root);
        var pending = List.of(root);
        for (int depth = 0; depth < 64 && !pending.isEmpty(); depth++) {
            var next = new java.util.ArrayList<String>();
            remainingProcesses[0] -= pending.size();
            if (remainingProcesses[0] < 0) throw new IllegalStateException("Process tree exceeds the Case page limit");
            var calls = historyService.createHistoricActivityInstanceQuery().processInstanceIds(java.util.Set.copyOf(pending))
                    .activityType("callActivity").listPage(0, Math.min(1001, remainingProcesses[0] + 1));
            if (calls.size() > remainingProcesses[0]) {
                remainingProcesses[0] = 0;
                throw new IllegalStateException("Process tree exceeds the Case page limit");
            }
            for (var call : calls) {
                String child = call.getCalledProcessInstanceId();
                if (child != null && found.add(child)) next.add(child);
            }
            pending = next;
        }
        if (!pending.isEmpty()) throw new IllegalStateException("Process tree exceeds the Case page depth limit");
        return found;
    }

    @Transactional
    public TaskResponse claim(String id, String assignee) {
        return claim(id, assignee, assignee, null);
    }

    @Transactional
    public TaskResponse claim(String id, String assignee, String actor, String traceId) {
        Task task=task(id);
        if (!caseOrigin.of(task.getProcessInstanceId()).requireInternal().classified()) guardUserAssignment(taskElement(task));
        claimStep(task,assignee,actor,traceId);
        return response(task(id));
    }
    private void claimStep(Task task,String assignee,String actor,String traceId) {
        voting.guardAssignment(task.getId());
        ExecutionContext context = contextResolver.resolve(task.getProcessInstanceId());
        try {
            taskService.claim(task.getId(), assignee);
            auditService.record(context, "TASK_CLAIMED", task.getTaskDefinitionKey(), task.getId(), actor,
                    "API", "CLAIMED", traceId, "User task claimed", Map.of("assignee", assignee, "completionAction", completionAction(task)));
            incidentService.resolveTaskIncidents(task.getProcessInstanceId(), task.getId(), actor, traceId);
        } catch (RuntimeException exception) {
            recordFailure(context, task, "TASK_CLAIM", "TASK_CLAIM_FAILED",
                    "The user task could not be claimed.", exception, actor, traceId);
            throw exception;
        }
    }

    @Transactional
    public TaskResponse assign(String id, String assignee, String actor, String traceId) {
        Task task = task(id);
        var origin = caseOrigin.of(task.getProcessInstanceId()).requireInternal();
        FlowElement element = taskElement(task);
        if (!origin.classified()) guardUserAssignment(element);
        voting.guardAssignment(id);
        return assignStep(task, completionAction(element), assignee, actor, traceId);
    }

    private TaskResponse assignStep(Task task, String action, String assignee, String actor, String traceId) {
        String id = task.getId();
        if (!reassignable(action)) {
            throw new ApiException(HttpStatus.CONFLICT, "TASK_ASSIGNEE_READ_ONLY",
                    "Approval task assignees are selected by the workflow and cannot be edited");
        }
        if (task.isSuspended()) {
            throw new ApiException(HttpStatus.CONFLICT, "TASK_NOT_ACTIVE", "Only active tasks can be assigned");
        }
        if (assignee == null || assignee.isBlank() || assignee.trim().length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TASK_ASSIGNEE_INVALID", "Enter an assignee of up to 120 characters");
        }
        String selected = assignee.trim();
        if (selected.startsWith("local-") || selected.startsWith("entra-")) directory.requireAvailable(selected);
        if (selected.equals(task.getAssignee())) return response(task);
        ExecutionContext context = contextResolver.resolve(task.getProcessInstanceId());
        String previous = task.getAssignee() == null ? "" : task.getAssignee();
        try {
            taskService.setAssignee(id, selected);
            caseInteractions.reassignParticipants(id,selected);
            auditService.record(context, "TASK_ASSIGNED", task.getTaskDefinitionKey(), id, actor,
                    "API", "ASSIGNED", traceId, "User task assignee updated",
                    Map.of("previousAssignee", previous, "assignee", selected, "completionAction", action));
            return response(task(id));
        } catch (RuntimeException exception) {
            recordFailure(context, task, "TASK_ASSIGNMENT", "TASK_ASSIGNMENT_FAILED",
                    "The user task assignee could not be updated.", exception, actor, traceId);
            throw exception;
        }
    }

    @Transactional
    public TaskResponse claim(String id, String assignee, String actor, String traceId, String key, String roles) {
        var identity=TaskActionAccess.identity(actor);
        Task observed = task(id);
        if (!caseOrigin.of(observed.getProcessInstanceId()).requireInternal().classified()) guardUserAssignment(taskElement(observed));
        voting.guardAssignment(id);
        delegation.guardTask(id,identity.actor(),key,identity.roles(),true);
        return userCommand(()->{
            Task current=task(id);
            actionAccess.claim(current,assignee,identity.actor());
            claimStep(current,assignee,identity.actor(),traceId);
            return response(task(id));
        });
    }

    @Transactional
    public TaskResponse assign(String id, String assignee, String actor, String traceId, String key, String roles) {
        var identity=TaskActionAccess.identity(actor);
        Task observed = task(id);
        var origin = caseOrigin.of(observed.getProcessInstanceId());
        if (origin.external()) {
            if (!externalReassigner(identity.roles())) {
                throw TaskActionAccess.denied("TASK_REASSIGN_FORBIDDEN", "Task reassignment is not permitted");
            }
            delegation.guardTask(id,identity.actor(),key,identity.roles(),true);
            return userCommand(() -> {
                Task current = task(id);
                voting.guardAssignment(id);
                String action = completionAction(current);
                if (reassignable(action) && (assignee == null
                        || !com.uobkh.workflowplatform.delegation.DelegationEntraTokens.isActor(assignee.trim()))) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "TASK_ASSIGNEE_INVALID",
                            "Select an Entra user for an externally handled task");
                }
                return assignStep(current, action, assignee, identity.actor(), traceId);
            });
        }
        if (!origin.classified()) guardUserAssignment(taskElement(observed));
        voting.guardAssignment(id);
        delegation.guardTask(id,identity.actor(),key,identity.roles(),true);
        return userCommand(()->{
            Task current=task(id);
            if(!actionAccess.reassign(current,identity.actor(),identity.roles(),assignee))
                throw TaskActionAccess.denied("TASK_REASSIGN_FORBIDDEN","Task reassignment is not permitted");
            return assignStep(current,completionAction(current),assignee,identity.actor(),traceId);
        });
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.uobkh.workflowplatform.caseinteraction.CaseInteractionOutbox caseInteractions;

    @Transactional
    public void complete(String id, Map<String, Object> variables, String actor, String traceId, String key, String roles) {
        var identity=TaskActionAccess.identity(actor);
        Task observed=task(id);
        var origin = caseOrigin.of(observed.getProcessInstanceId()).requireInternal();
        FlowElement element=taskElement(observed);
        if (!origin.classified()) guardUserCompletion(element);
        boolean groupVote=voting.contains(id);
        if(!groupVote) {
            // Resolve the creator before delegation takes participant row locks.
            actionAccess.creator(observed,completionAction(element));
            delegation.guardTask(id,identity.actor(),key,identity.roles(),false);
        }
        userCommand(()->{
            Task current=task(id);
            if(!groupVote) {
                actionAccess.complete(current,completionAction(current),identity.actor());
            }
            completeTask(id,variables,identity.actor(),traceId,false,groupVote?null:identity.actor(),
                    verifiedRequestActor(identity.actor()), false);
            return null;
        });
        recordProcessCompleted(observed,identity.actor(),traceId);
    }

    private record UserCommandResult<T>(T value,ApiException failure) {}
    /** Expected application failures leave the engine context normally; Spring rolls back on the rethrow. */
    private <T>T userCommand(java.util.function.Supplier<T> work) {
        UserCommandResult<T> result=managementService.executeCommand(context->{
            try { return new UserCommandResult<>(work.get(),null); }
            catch(ApiException denied) { return new UserCommandResult<>(null,denied); }
        });
        if(result.failure()!=null)throw result.failure();
        return result.value();
    }

    @Transactional
    public void complete(String id, Map<String, Object> variables) {
        complete(id, variables, "system", null);
    }

    @Transactional
    public void complete(String id, Map<String, Object> variables, String actor, String traceId) {
        Task observed = task(id);
        if (!caseOrigin.of(observed.getProcessInstanceId()).requireInternal().classified()) guardUserCompletion(taskElement(observed));
        completeTask(id,variables,actor,traceId,true,null,verifiedRequestActor(actor), false);
    }

    public boolean isGroupVote(Task task) {
        return voting.contains(task.getId());
    }

    public String eligibleServiceCompleter(Task task, String actor) {
        var eligible = actionAccess.eligibleServiceCompleter(task, completionAction(task), actor);
        voting.requireEligibleVoter(task, eligible);
        return eligible;
    }

    /** The authorized service operation attests the human decision maker. */
    @Transactional
    public String completeForService(String id, Map<String, Object> variables, String humanActor, String traceId,
                                     java.util.function.Consumer<Task> requireCurrent) {
        Task observed = task(id);
        String actor = humanActor.trim();
        String completer = userCommand(() -> {
            Task current = task(id);
            requireCurrent.accept(current);
            String eligible = eligibleServiceCompleter(current, actor);
            completeTask(id,variables,actor,traceId,false,null,eligible,true);
            return eligible;
        });
        recordProcessCompleted(observed,actor,traceId);
        return completer;
    }

    private static String verifiedRequestActor(String actor) {
        var verified = TaskActionAccess.verified();
        return verified != null && java.util.Objects.equals(actor, verified.actor()) ? verified.actor() : null;
    }

    private void completeTask(String id, Map<String,Object> variables,String actor,String traceId,boolean recordProcess,
                              String autoClaimActor,String verifiedActor,boolean serviceCommand) {
        Task task = task(id);
        ExecutionContext context = contextResolver.resolve(task.getProcessInstanceId());
        try {
            validateCompletion(task,variables);
            String completionAction = completionAction(task);
            if(autoClaimActor!=null&&(task.getAssignee()==null||task.getAssignee().isBlank()))
                claimStep(task,autoClaimActor,actor,traceId);
            boolean groupVote = serviceCommand ? voting.voteForService(task, variables, actor) : voting.vote(task, variables, actor);
            var engineVariables = groupVote ? Map.<String,Object>of() : variables;
            if (com.uobkh.workflowplatform.delegation.DelegationEntraTokens.isActor(verifiedActor)) {
                taskService.complete(id, verifiedActor, engineVariables);
                caseInteractions.captureCompletion(id,verifiedActor);
            } else {
                taskService.complete(id, engineVariables);
            }
            delegation.completed(id, actor, traceId, variables);
            Object approved = variables.get("approved");
            String eventType = approved instanceof Boolean value
                    ? (value ? "TASK_APPROVED" : "TASK_REJECTED") : "TASK_COMPLETED";
            String outcome = approved instanceof Boolean value ? (value ? "APPROVED" : "REJECTED") : "COMPLETED";
            Map<String, Object> details = task.getAssignee() == null
                    ? Map.of("resultRecorded", approved instanceof Boolean, "completionAction", completionAction)
                    : Map.of("assignee", task.getAssignee(), "resultRecorded", approved instanceof Boolean, "completionAction", completionAction);
            if (groupVote) {
                details = new java.util.LinkedHashMap<>(details);
                details.put("groupVotingStageId", voting.taskVoting(task).stageId());
            }
            auditService.record(context, eventType, task.getTaskDefinitionKey(), id, actor,
                    "API", outcome, traceId, "User task " + outcome.toLowerCase(), details);
            incidentService.resolveTaskIncidents(task.getProcessInstanceId(), id, actor, traceId);
            if(recordProcess)recordProcessCompleted(task,actor,traceId);
        } catch (RuntimeException exception) {
            recordFailure(context, task, "TASK_COMPLETION", "TASK_COMPLETION_FAILED",
                    "The user task could not be completed.", exception, actor, traceId);
            throw exception;
        }
    }

    private void recordProcessCompleted(Task task,String actor,String traceId) {
        if(historyService.createHistoricProcessInstanceQuery().processInstanceId(task.getProcessInstanceId()).finished().count()>0)
            auditService.record(contextResolver.resolve(task.getProcessInstanceId()),"PROCESS_COMPLETED",null,null,actor,
                "ENGINE","COMPLETED",traceId,"Process instance completed",Map.of());
    }
    private void validateCompletion(Task task,Map<String,Object> variables) {
        com.uobkh.workflowplatform.serviceoperation.CaseOrigin.rejectVariables(variables);
        if(variables.containsKey(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE))
            throw new ApiException(HttpStatus.BAD_REQUEST,"RESERVED_WORKFLOW_VARIABLE","Reusable overrides cannot be changed by task completion");
        if (!variables.isEmpty())
            assignmentVariables.validate(task, variables.keySet());
        String action=completionAction(task);
        if(!"APPROVAL".equals(action)&&variables.containsKey("approved"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"TASK_ACTION_INVALID","General user tasks cannot record an approval decision");
        if(variables.containsKey("taskAction")&&!action.equals(variables.get("taskAction")))
            throw new ApiException(HttpStatus.BAD_REQUEST,"TASK_ACTION_INVALID","Use the configured task action");
        if("SUBMIT_INFORMATION".equals(action)&&(!(variables.get("submittedInformation") instanceof String info)||info.isBlank()))
            throw new ApiException(HttpStatus.BAD_REQUEST,"TASK_INFORMATION_REQUIRED","Enter information before submitting");
    }

    private Task task(String id) {
        Task task = taskService.createTaskQuery().taskId(id).singleResult();
        if (task == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "TASK_NOT_FOUND", "Task " + id + " was not found");
        }
        return task;
    }

    private java.util.function.Function<String, CaseOrigin.Origin> taskCollectionOrigins() {
        var roots = new java.util.HashMap<String, String>();
        var origins = new java.util.HashMap<String, CaseOrigin.Origin>();
        return process -> origins.computeIfAbsent(roots.computeIfAbsent(process, caseOrigin::rootProcessId),
                caseOrigin::ofRoot);
    }

    private List<TaskResponse> projectTasks(List<Task> tasks, CaseOrigin.Origin origin) {
        return tasks.stream().map(task -> response(task, origin)).toList();
    }

    private TaskResponse response(Task task) {
        return response(task, caseOrigin.of(task.getProcessInstanceId()));
    }

    private TaskResponse response(Task task, CaseOrigin.Origin origin) {
        var links=taskService.getIdentityLinksForTask(task.getId());
        List<String> candidateGroups = links.stream()
                .filter(link -> IdentityLinkType.CANDIDATE.equals(link.getType()) && link.getGroupId() != null)
                .map(link -> link.getGroupId())
                .distinct()
                .sorted()
                .toList();
        FlowElement element = taskElement(task);
        String action = completionAction(element);
        boolean serviceBound = !origin.classified() && hasDelegatedService(element);
        boolean assignmentLocked = serviceBound && TaskActionAccess.isApprovalAction(action);
        var groupVoting = voting.taskVoting(task, origin);
        boolean canComplete=false, canReassign=false;
        var identity=TaskActionAccess.verified();
        if (origin.external()) {
            try {
                canReassign = identity != null && !task.isSuspended() && groupVoting == null
                        && externalReassigner(identity.roles()) && reassignable(action)
                        && canReassignCase(task, identity.actor())
                        && delegation.taskActions(task.getId(),identity.actor(),identity.roles()).canReassign();
            } catch(RuntimeException denied) { canReassign=false; }
        } else if(identity!=null && !task.isSuspended() && !assignmentLocked) {
            if(groupVoting!=null)canComplete=!serviceBound && groupVoting.canVote();
            else try {
                boolean tester=actionAccess.tester(task,identity.actor());
                var cover=delegation.taskActions(task.getId(),identity.actor(),identity.roles());
                if (!serviceBound) {
                    try {
                        actionAccess.complete(task,action,identity.actor(),tester,links);
                        canComplete=cover.canComplete();
                    } catch(RuntimeException denied) { canComplete=false; }
                }
                try {
                    canReassign=cover.canReassign() && reassignable(action)
                        && canReassignCase(task, identity.actor())
                        && actionAccess.reassign(task,identity.actor(),identity.roles(),null,tester);
                } catch(RuntimeException denied) { canReassign=false; }
            } catch(RuntimeException denied) { canComplete=false;canReassign=false; }
        }
        return new TaskResponse(task.getId(), task.getName(), task.getTaskDefinitionKey(), task.getProcessInstanceId(),
                task.getProcessDefinitionId(), task.getAssignee(), candidateGroups, task.getCreateTime().toInstant(),
                task.getPriority(), task.getFormKey(), action, groupVoting, "APPROVAL".equals(action) && canComplete, canComplete, canReassign,
                origin.external() ? origin.displayApplication() : null);
    }

    private boolean canReassignCase(Task task, String actor) {
        return caseAccess == null || caseAccess.canAct(task.getProcessInstanceId(), actor)
                || caseAccess.hasRequestTypeReassignGrant(task.getProcessInstanceId(), actor);
    }

    private static boolean reassignable(String action) {
        return List.of("COMPLETE", "SUBMIT_INFORMATION", "REVIEW", "ACKNOWLEDGE").contains(action);
    }

    private static boolean externalReassigner(String roles) {
        return roles != null && java.util.Arrays.stream(roles.split(","))
                .map(String::trim).anyMatch(role -> "admin".equals(role) || "superadmin".equals(role));
    }

    private String completionAction(Task task) {
        return completionAction(taskElement(task));
    }

    private FlowElement taskElement(Task task) {
        return repositoryService.getBpmnModel(task.getProcessDefinitionId()).getFlowElement(task.getTaskDefinitionKey());
    }

    private static String completionAction(FlowElement element) {
        String action = element.getAttributeValue(PlatformBpmn.APP_NS, "userTaskAction");
        return action == null || action.isBlank() ? "APPROVAL" : action;
    }

    private static boolean hasDelegatedService(FlowElement element) {
        return element.getAttributeValue(PlatformBpmn.APP_NS, "delegatedService") != null;
    }

    private static void guardUserAssignment(FlowElement element) {
        if (hasDelegatedService(element) && TaskActionAccess.isApprovalAction(completionAction(element))) {
            throw TaskActionAccess.denied("TASK_SERVICE_BOUND",
                    "This task is completed through its owning service and cannot be reassigned");
        }
    }

    private static void guardUserCompletion(FlowElement element) {
        if (hasDelegatedService(element)) {
            throw TaskActionAccess.denied("TASK_SERVICE_BOUND", "This task is completed through its owning service");
        }
    }

    private void recordFailure(ExecutionContext context, Task task, String category, String errorCode,
                               String message, RuntimeException exception, String actor, String traceId) {
        incidentService.record(new IncidentInput(context, task.getTaskDefinitionKey(), task.getId(), null,
                category, "ERROR", errorCode, message, exception.getClass().getName(), actor, traceId,
                category.toLowerCase() + ":" + task.getId() + ":"
                        + (traceId == null ? UUID.randomUUID() : traceId)));
    }
}
