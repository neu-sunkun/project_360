package com.uobkh.workflowplatform.workflowtask.application;

import com.uobkh.workflowplatform.access.WorkflowCaseAccess;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.delegation.DelegationVisibility;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions;
import com.uobkh.workflowplatform.groupvoting.ApprovalCaseCreators;
import com.uobkh.workflowplatform.groupvoting.CaseCreatorClient.UntrustedCreator;
import org.flowable.engine.TaskService;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.task.api.Task;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;

@Component
public class TaskActionAccess {
    private final WorkflowCaseAccess cases;
    private final TaskService tasks;
    private final ApprovalCaseCreators creators;
    private final ExecutionAuditService audit;
    public TaskActionAccess(WorkflowCaseAccess cases, TaskService tasks, ApprovalCaseCreators creators, ExecutionAuditService audit) {
        this.cases=cases; this.tasks=tasks; this.creators=creators; this.audit=audit;
    }
    public static DelegationEntraTokens.Identity verified() {
        var attributes=RequestContextHolder.getRequestAttributes();
        Object value=attributes==null?null:attributes.getAttribute(DelegationEntraTokens.Identity.class.getName(),0);
        return value instanceof DelegationEntraTokens.Identity identity?identity:null;
    }
    public static DelegationEntraTokens.Identity identity(String actor) {
        var verified=verified();
        return verified==null?new DelegationEntraTokens.Identity(actor,""):verified;
    }
    public boolean tester(Task task,String actor) {
        var root=cases.root(task.getProcessInstanceId());
        if(root==null) throw denied("TASK_AUTHORIZATION_UNAVAILABLE","Execution origin could not be verified");
        if (!"TEST".equals(root.getReferenceType())) return false;
        if ("TEST".equals(ExecutionDefinitions.origin(root))) {
            return actor.equals(WorkflowCaseAccess.requestValue(TaskActionAccess.class.getName()+":starter:"+root.getId(),
                    () -> audit.starter(root.getId())));
        }
        return WorkflowCaseAccess.requestValue(TaskActionAccess.class.getName()+":publisher:"+root.getId()+":"+actor,
                () -> audit.startedByVerifiedPublisher(root.getId(), actor));
    }
    public boolean candidate(Task task,String actor) {
        return candidate(tasks.getIdentityLinksForTask(task.getId()),actor);
    }
    public String eligibleServiceCompleter(Task task, String action, String humanActor) {

        boolean assigned = hasAssignee(task);
        String actor = humanActor.trim();
        requireDifferentCreator(task, action, actor);
        boolean canonicalActor = DelegationEntraTokens.isActor(actor);
        if (assigned) {
            if (canonicalActor && actor.equals(task.getAssignee())) return actor;
            throw notAssignee();
        }
        if (canonicalActor) {
            try {
                if (candidate(tasks.getIdentityLinksForTask(task.getId()),actor,true)) return actor;
            } catch (RuntimeException unavailable) {
                var refusal = notCandidate();
                refusal.initCause(unavailable);
                throw refusal;
            }
        }
        throw notCandidate();
    }
    private boolean candidate(java.util.List<org.flowable.identitylink.api.IdentityLink> links,String actor) {
        return candidate(links,actor,false);
    }
    private boolean candidate(java.util.List<org.flowable.identitylink.api.IdentityLink> links,String actor,boolean freshGroups) {
        links=links.stream().filter(link->IdentityLinkType.CANDIDATE.equals(link.getType())).toList();
        if(links.stream().anyMatch(link->actor.equals(link.getUserId())))return true;
        var groups=links.stream().map(link->link.getGroupId()).filter(java.util.Objects::nonNull).toList();
        return !groups.isEmpty() && (freshGroups ? cases.currentCandidateGroups(actor) : cases.candidateGroups(actor))
                .stream().anyMatch(groups::contains);
    }
    public void complete(Task task,String action,String actor) {
        complete(task,action,actor,tester(task,actor));
    }
    public void complete(Task task,String action,String actor,boolean tester) {
        complete(task,action,actor,tester,null);
    }
    public void complete(Task task,String action,String actor,boolean tester,java.util.List<org.flowable.identitylink.api.IdentityLink> links) {
        if(tester)return;
        requireDifferentCreator(task,action,actor);
        if(hasAssignee(task)) {
            if(!actor.equals(task.getAssignee()))throw notAssignee();
        } else if(!(links==null?candidate(task,actor):candidate(links,actor)))throw notCandidate();
    }

    private void requireDifferentCreator(Task task,String action,String actor) {
        String creator=creator(task,action);
        if(actor.equals(creator))throw denied("TASK_SELF_APPROVAL_FORBIDDEN","The case creator cannot approve or review their own case");
    }

    static boolean isApprovalAction(String action) {
        return "APPROVAL".equals(action) || "REVIEW".equals(action);
    }

    private static boolean hasAssignee(Task task) {
        return task.getAssignee() != null && !task.getAssignee().isBlank();
    }

    private static ApiException notAssignee() {
        return denied("TASK_NOT_ASSIGNEE","Only the task assignee may complete this task");
    }

    private static ApiException notCandidate() {
        return denied("TASK_NOT_CANDIDATE","Only a task candidate may complete this task");
    }

    private record CreatorLookup(String actor, ApiException failure) {}
    /** Non-null failure marker bounds outages to one owning-service attempt per root/request. */
    public String creator(Task task,String action) {
        if(!isApprovalAction(action))return null;
        var root=cases.root(task.getProcessInstanceId());
        if(root==null)throw denied("TASK_AUTHORIZATION_UNAVAILABLE","Execution origin could not be verified");
        if(!"CASE".equals(root.getReferenceType()))return null;
        var lookup=WorkflowCaseAccess.requestValue(TaskActionAccess.class.getName()+":creator:"+root.getId(),()->{
            try { return new CreatorLookup(creators.require(root.getReferenceId(),root.getBusinessKey()), null); }
            catch(UntrustedCreator untrusted) {
                return new CreatorLookup(null, denied("TASK_CREATOR_NOT_TRUSTED", untrusted.getMessage()));
            }
            catch(RuntimeException unavailable) {
                return new CreatorLookup(null, denied("TASK_CREATOR_UNAVAILABLE", "Case creator could not be verified"));
            }
        });
        if(lookup.failure()!=null)throw lookup.failure();
        return lookup.actor();
    }
    public void claim(Task task,String assignee,String actor) {
        if(tester(task,actor))return;
        if(!actor.equals(assignee))throw denied("TASK_CLAIM_FOR_OTHER_FORBIDDEN","Only claim a task for yourself");
        if(!candidate(task,actor))throw denied("TASK_NOT_CANDIDATE","Only a task candidate may claim this task");
    }
    public boolean reassign(Task task,String actor,String roles,String selected) {
        return reassign(task,actor,roles,selected,tester(task,actor));
    }
    public boolean reassign(Task task,String actor,String roles,String selected,boolean tester) {
        if(actor.equals(task.getAssignee())||tester)return true;
        selected=selected==null?null:selected.trim();
        return (DelegationVisibility.reviewer(roles)||cases.hasRequestTypeReassignGrant(task.getProcessInstanceId(),actor))
                && (!actor.equals(selected)||candidate(task,actor));
    }
    public static ApiException denied(String code,String message) { return new ApiException(HttpStatus.FORBIDDEN,code,message); }
}
