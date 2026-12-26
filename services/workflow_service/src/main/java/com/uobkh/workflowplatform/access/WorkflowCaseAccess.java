package com.uobkh.workflowplatform.access;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions;
import com.uobkh.workflowplatform.groupvoting.CaseCreatorClient;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.flowable.engine.*;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.task.api.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestContextHolder;

@Component
public class WorkflowCaseAccess {
    final TaskService tasks;final HistoryService history;final WorkbenchRbac rbac;final CaseCreatorClient cases;
    private final ExecutionAuditService audit;
    public WorkflowCaseAccess(TaskService tasks, HistoryService history, WorkbenchRbac rbac,
                              CaseCreatorClient cases, ExecutionAuditService audit) {
        this.tasks=tasks;this.history=history;this.rbac=rbac;this.cases=cases;this.audit=audit;
    }
    public HistoricProcessInstance root(String process){
        return requestValue(WorkflowCaseAccess.class.getName()+":root:"+process,()->findRoot(process));
    }
    private HistoricProcessInstance findRoot(String process){
        for(int depth=0;depth<64;depth++){
            String current=process;
            var item=history(history,current);
            if(item==null)return null;
            if(item.getSuperProcessInstanceId()==null)return item;
            process=item.getSuperProcessInstanceId();
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"CASE_ACCESS_UNAVAILABLE","Execution ancestry could not be verified");
    }
    public static HistoricProcessInstance history(HistoryService history,String process) {
        return requestValue(WorkflowCaseAccess.class.getName()+":history:"+process,
            ()->history.createHistoricProcessInstanceQuery().processInstanceId(process).singleResult());
    }
    public Set<Long> actionCases(String actor){
        return Set.copyOf(findActionBindings(actor,context(actor)).values());
    }
    public Set<String> actionRoots(String actor){
        return findActionBindings(actor,context(actor)).keySet();
    }
    private List<Task> findActionTasks(String actor, WorkbenchRbac.Context verified, boolean includeAssignedCandidates) {
        return requestValue(getClass().getName()+":actionTasks:"+actor+":"+includeAssignedCandidates,()->{
            var found=new LinkedHashMap<String,Task>();
            add(found,tasks.createTaskQuery().active().taskAssignee(actor));
            var candidateQuery = tasks.createTaskQuery().active().taskCandidateUser(actor);
            add(found, includeAssignedCandidates ? candidateQuery.ignoreAssigneeValue() : candidateQuery);
            var groups=candidateGroups(actor,verified);
            for(int offset=0;offset<groups.size();offset+=100) {
                var groupQuery = tasks.createTaskQuery().active().taskCandidateGroupIn(groups.subList(offset,Math.min(offset+100,groups.size())));
                add(found, includeAssignedCandidates ? groupQuery.ignoreAssigneeValue() : groupQuery);
            }
            return List.copyOf(found.values());
        });
    }
    private Map<String,Long> findActionBindings(String actor,WorkbenchRbac.Context verified){
        return requestValue(getClass().getName()+":actions:"+actor,()->{
            var references=new HashMap<String,Long>();
            var roots=new HashMap<String,HistoricProcessInstance>();
            for(var task:findActionTasks(actor,verified,false)){
                var root=roots.computeIfAbsent(task.getProcessInstanceId(),this::root);
                if(root!=null&&"CASE".equals(root.getReferenceType())&&root.getReferenceId()!=null&&root.getReferenceId().matches("[1-9][0-9]{0,17}"))
                    references.put(root.getId(),Long.valueOf(root.getReferenceId()));
            }
            return Map.copyOf(references);
        });
    }
    public List<String> candidateGroups(String actor) {
        return candidateGroups(actor,null);
    }
    public List<String> currentCandidateGroups(String actor) {
        var verified = rbac.context(actor);
        return verified != null && verified.groups() != null && actor.equals(verified.actor())
                ? candidateGroups(actor,verified) : List.of();
    }
    private List<String> candidateGroups(String actor,WorkbenchRbac.Context verified) {
        var groups=new ArrayList<String>();
        for(var group:(verified==null?context(actor):verified).groups()){
            String id=Objects.toString(group.get("id"),"");if(!id.isBlank())groups.add("rbac-"+id);
            String entra=Objects.toString(group.get("entra_object_id"),"");
            if(!entra.isBlank()){groups.add(entra);if(com.uobkh.workflowplatform.delegation.DelegationEntraTokens.isActor(actor))groups.add("entra-group-"+actor.substring(6,42)+"-"+entra);}
        }
        return groups;
    }
    private void add(Map<String,Task> result,TaskQuery query){
        for(int offset=0;offset<20000;offset+=200){
            var page=query.orderByTaskId().asc().listPage(offset,200);page.forEach(task->result.put(task.getId(),task));
            if(page.size()<200)return;
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"CASE_ACCESS_LIMIT","Current case responsibilities exceed the supported request limit");
    }
    public boolean canView(String process,String actor){
        return requestValue(getClass().getName()+":view:"+actor+":"+process,()->canViewWithContext(process,actor,null));
    }
    public boolean canViewRun(String process, String actor) {
        try {
            var verified = context(actor);
            if (actor.equals(verified.actor()) && verified.admin() && !verified.superadmin()) {
                var root = root(process);
                if (root != null && ("TEST".equals(root.getReferenceType()) || "API".equals(root.getReferenceType()))) return true;
            }
            return canView(process, actor);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
    public boolean canViewWithContext(String process,String actor,WorkbenchRbac.Context verified){
        try {
            return allowed(process,actor,true,verified==null?context(actor):verified);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
    public boolean canAct(String process,String actor){
        return allowed(process,actor,false,context(actor));
    }
    public boolean hasRequestTypeReadGrant(String process,String actor){
        return hasRequestTypeGrant(process,actor,false);
    }
    public boolean hasRequestTypeReassignGrant(String process,String actor){
        return hasRequestTypeGrant(process,actor,true);
    }
    private boolean hasRequestTypeGrant(String process,String actor,boolean reassign){
        if(process==null||process.isBlank())return false;
        var verified=context(actor);
        if(!actor.equals(verified.actor())||verified.requestTypes().isEmpty())return false;
        return hasRequestTypeGrant(root(process),verified,reassign);
    }
    private boolean hasRequestTypeGrant(HistoricProcessInstance root,WorkbenchRbac.Context verified,boolean reassign){
        if(verified.requestTypes().isEmpty()||root==null||!"CASE".equals(root.getReferenceType()))return false;
        var reference=root.getReferenceId();
        if(reference==null||!reference.matches("[1-9][0-9]{0,17}"))return false;
        var owner=binding(root);
        if(!Boolean.TRUE.equals(owner.boundWorkflow())||owner.requestTypeCode()==null)return false;
        String grant=verified.requestTypes().get(owner.requestTypeCode());
        return reassign ? Boolean.TRUE.equals(owner.currentWorkflow())&&"WRITE".equals(grant)
                : "READ".equals(grant)||"WRITE".equals(grant);
    }
    private CaseCreatorClient.Owner binding(HistoricProcessInstance root){
        String reference=root.getReferenceId();
        return requestValue(lookupKey("binding:"+root.getId(),reference,root.getBusinessKey(),""),
                ()->cases.owner(reference,root.getBusinessKey(),null,root.getId()));
    }
    private boolean allowed(String process,String actor,boolean read,WorkbenchRbac.Context verified){
        if (!actor.equals(verified.actor())) return false;
        if(verified.superadmin())return true;
        var root=root(process);if(root==null)return false;
        if (!"CASE".equals(root.getReferenceType())) {
            if (!"TEST".equals(root.getReferenceType())) return false;
            // Isolated draft definitions already establish that the start used the publisher gate.
            boolean starter = "TEST".equals(ExecutionDefinitions.origin(root))
                    ? audit.startedBy(root.getId(), actor)
                    : audit.startedByVerifiedPublisher(root.getId(), actor);
            return starter || findActionTasks(actor, verified, true).stream()
                    .filter(task -> task.getProcessInstanceId() != null)
                    .map(task -> root(task.getProcessInstanceId()))
                    .anyMatch(taskRoot -> taskRoot != null && root.getId().equals(taskRoot.getId()));
        }
        String reference=root.getReferenceId();
        if(reference==null||!reference.matches("[1-9][0-9]{0,17}"))return false;
        if(read&&hasRequestTypeGrant(root,verified,false))return true;
        boolean assigned=findActionBindings(actor,verified).containsKey(root.getId());
        if (assigned || !read) {
            var owner=binding(root);
            if(Boolean.TRUE.equals(owner.currentWorkflow())&&(assigned||actor.equals(owner.createdBy())))return true;
            if(!read)return false;
        }
        var owner=requestValue(lookupKey("viewer:"+root.getId(),reference,root.getBusinessKey(),actor),
                ()->cases.owner(reference,root.getBusinessKey(),actor,root.getId()));
        return Boolean.TRUE.equals(owner.boundWorkflow()) && Boolean.TRUE.equals(owner.participantView());
    }
    private static String lookupKey(String kind,String reference,String number,String actor) {
        return List.of(WorkflowCaseAccess.class.getName(),kind,reference,Objects.toString(number,""),actor).toString();
    }
    private String creator(String reference,String number) {
        return requestValue(lookupKey("creator",reference,number,""),()->cases.creator(reference,number));
    }
    public boolean operator(String actor){return context(actor).superadmin();}
    public boolean canStartCase(String reference,String businessKey,String actor){
        return actor.equals(creator(reference,businessKey))||operator(actor);
    }
    public boolean visibleTask(Task task){
        if(task.getProcessInstanceId()==null)return true;
        var attributes=RequestContextHolder.getRequestAttributes();
        if(attributes!=null&&Boolean.TRUE.equals(attributes.getAttribute(InternalCaseWorkflowController.TRUSTED,0)))return true;
        if (attributes != null && task.getProcessInstanceId().equals(
                attributes.getAttribute(WorkflowCaseAccessFilter.VISIBLE_TASK_PROCESS, 0))) return true;
        return visibleProcess(task.getProcessInstanceId());
    }
    public boolean visibleProcess(String process){
        var attributes=RequestContextHolder.getRequestAttributes();
        Object value=attributes==null?null:attributes.getAttribute(DelegationEntraTokens.Identity.class.getName(),0);
        if(!(value instanceof DelegationEntraTokens.Identity identity))return false;
        return canView(process,identity.actor());
    }
    public HistoricProcessInstance requireVisibleCase(String process, HttpServletRequest request) {
        Object verified = request.getAttribute(DelegationEntraTokens.Identity.class.getName());
        if (!(verified instanceof DelegationEntraTokens.Identity identity)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "WORKFLOW_IDENTITY_REQUIRED", "A verified Workbench identity is required");
        }
        String actor = identity.actor();
        return requestValue(getClass().getName() + ":required-case:" + actor + ":" + process,
                () -> findVisibleCase(process, actor));
    }

    private HistoricProcessInstance findVisibleCase(String process, String actor) {
        try {
            var item = root(process);
            if (item != null && "CASE".equals(item.getReferenceType()) && item.getReferenceId() != null
                    && item.getReferenceId().matches("[1-9][0-9]{0,17}")
                    && allowed(process, actor, true, context(actor))) {
                return item;
            }
        } catch (ApiException failure) {
            if (failure.getStatus() != HttpStatus.FORBIDDEN) throw failure;
        } catch (RestClientResponseException failure) {
            if (failure.getStatusCode().value() != 404) throw caseAccessUnavailable();
        } catch (CaseCreatorClient.CaseIdentityMismatch | CaseCreatorClient.UntrustedCreator rejectedCase) {
            // The case response did not match the execution binding or had an untrusted creator.
        } catch (RuntimeException unavailable) {
            throw caseAccessUnavailable();
        }
        throw new ApiException(HttpStatus.NOT_FOUND, "PROCESS_NOT_FOUND", "Execution not found");
    }

    private static ApiException caseAccessUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "CASE_ACCESS_UNAVAILABLE", "Case access could not be verified");
    }
    private WorkbenchRbac.Context context(String actor){return requestValue(WorkflowCaseAccess.class.getName()+":context:"+actor,()->rbac.context(actor));}
    /** Reuse successful authorization reads only inside this HTTP request, never across sessions/requests. */
    @SuppressWarnings("unchecked")
    public static <T>T requestValue(String key,java.util.function.Supplier<T> read){
        var attributes=RequestContextHolder.getRequestAttributes();
        if(attributes==null)return read.get();
        String name=key;
        Object existing=attributes.getAttribute(name,0);
        if(existing!=null)return (T)existing;
        T value=read.get();if(value!=null)attributes.setAttribute(name,value,0);return value;
    }
}
