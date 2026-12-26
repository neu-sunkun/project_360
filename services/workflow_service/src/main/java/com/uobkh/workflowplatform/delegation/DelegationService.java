package com.uobkh.workflowplatform.delegation;

import com.uobkh.workflowplatform.common.PlatformBpmn;

import com.uobkh.workflowplatform.directory.*;
import com.uobkh.workflowplatform.common.api.ApiException;
import org.flowable.engine.*;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import static com.uobkh.workflowplatform.delegation.DelegationModels.*;
import com.uobkh.workflowplatform.delegation.DelegationModels.Period;
import static com.uobkh.workflowplatform.delegation.DelegationAuthorization.error;

@Service
public class DelegationService {
    final DelegationRepository repo;
    final UserDirectory directory;
    final TaskService tasks;
    final RepositoryService definitions;
    final TransactionTemplate tx;
    final Clock clock;
    final DelegationAuthorization auth;
    @Value("${delegation.period-times-enabled:false}") private boolean periodTimesEnabled;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.WorkbenchRbac rbac;
    private boolean superadmin(String actor){return rbac!=null&&rbac.context(actor).superadmin();}
    public DelegationService(DelegationRepository repo,UserDirectory directory,TaskService tasks,RepositoryService definitions,
                             PlatformTransactionManager transactions,Clock clock,DelegationAuthorization auth) {
        this.repo=repo;this.directory=directory;this.tasks=tasks;this.definitions=definitions;
        this.tx=new TransactionTemplate(transactions);this.clock=clock;this.auth=auth;
    }
    public DirectoryProfile eligibleProfile(String user) {
        DirectoryProfile p=availableProfile(user);
        if(p.department()==null||p.department().isBlank())
            throw error(HttpStatus.CONFLICT,"DELEGATION_PROFILE_INELIGIBLE","An enabled Singapore internal account with a department is required");
        return p;
    }
    DirectoryProfile availableProfile(String user){
        DirectoryProfile p=directory.profile(user);
        if(!p.enabled()||!"Member".equals(p.userType())||!"Singapore".equals(p.country()))
            throw error(HttpStatus.CONFLICT,"DELEGATION_PROFILE_INELIGIBLE","An enabled Singapore internal account is required");
        return p;
    }
    public Map<String,Object> metadata(String actor,String roles) {
        DirectoryProfile p=directory.profile(actor);
        boolean eligible=p.enabled()&&"Member".equals(p.userType())&&"Singapore".equals(p.country())&&p.department()!=null&&!p.department().isBlank();
        List<DirectoryGroup> groups=List.of();String groupError="";
        if(eligible)try{groups=directory.groups(actor);}catch(ApiException unavailable){groupError="Entra group membership could not be loaded. You can still record unavailable dates without cover.";}
        return Map.of("profile",p,"eligible",eligible,"groups",groups,"groupError",groupError,
                "supervisor",DelegationVisibility.reviewer(roles),"timezone",ZONE.toString(),
                "selectionRule",Arrays.asList(Objects.toString(roles,"").split(",")).contains("superadmin")
                    ?"Singapore internal accounts in the selected shared group; superadmin may select another department"
                    :"Singapore, same exact department and selected shared Entra group","periodTimes",periodTimesEnabled);
    }
    public UserDirectory.ProfilePage candidates(String owner,UUID group,String search,String cursor) {
        DirectoryProfile p=eligibleProfile(owner);requireGroup(owner,group);
        return directory.candidates(p,group.toString(),search,cursor);
    }
    public UserDirectory.ProfilePage candidates(String actor,String owner,UUID group,String search,String cursor){
        DirectoryProfile profile=eligibleProfile(owner);requireGroup(owner,group);
        return directory.candidates(profile,group.toString(),search,cursor,!superadmin(actor));
    }
    DirectoryGroup requireGroup(String owner,UUID group) {
        return directory.groups(owner).stream().filter(g->group.toString().equalsIgnoreCase(g.id())).findFirst()
                .orElseThrow(()->error(HttpStatus.FORBIDDEN,"DELEGATION_GROUP_REQUIRED","The account must belong to the selected Entra group"));
    }
    public void validateRule(Rule rule,Period period) {
        DirectoryProfile owner=eligibleProfile(rule.ownerId()),delegate=eligibleProfile(rule.delegateId());
        boolean exception=rule.departmentOverrideActor()!=null&&superadmin(rule.departmentOverrideActor());
        if(!owner.department().equals(rule.department())||(!exception&&!delegate.department().equals(rule.department())))
            throw error(HttpStatus.CONFLICT,"DELEGATION_DEPARTMENT_CHANGED","Cover needs review because an account's department changed");
        requireGroup(owner.id(),rule.groupId());requireGroup(delegate.id(),rule.groupId());
        if(repo.overlaps(delegate.id(),period.startsAt(),period.endsAt(),null))
            throw error(HttpStatus.CONFLICT,"DELEGATE_UNAVAILABLE","The selected delegate is unavailable during this period");
    }
    public Period save(String actor,String owner,String roles,UUID id,SavePeriod input,String trace) {
        DelegationVisibility.own(actor,owner);
        if(id!=null)DelegationVisibility.own(actor,required(id).ownerId());
        DirectoryProfile actorProfile=availableProfile(actor),ownerProfile=actorProfile;
        if(input==null||input.startsAt()==null||input.endsAt()==null||!input.startsAt().isBefore(input.endsAt())||input.fromDate()==null||input.toDate()==null||input.fromDate().isAfter(input.toDate())
                ||input.toDate().isAfter(LocalDate.of(9998,12,31)))throw error(HttpStatus.BAD_REQUEST,"DELEGATION_DATES_INVALID","Enter valid From and To dates in order");
        if(!Boolean.TRUE.equals(input.allDay())&&!periodTimesEnabled)throw error(HttpStatus.CONFLICT,"DELEGATION_TIMES_DISABLED","Timed periods are not enabled for this deployment");
        if(!Boolean.TRUE.equals(input.allDay())&&(input.startsAt().getEpochSecond()%60!=0||input.endsAt().getEpochSecond()%60!=0||input.startsAt().getNano()!=0||input.endsAt().getNano()!=0))
            throw error(HttpStatus.BAD_REQUEST,"DELEGATION_TIME_INVALID","Use whole minutes in Asia/Singapore");
        if(Boolean.TRUE.equals(input.allDay())&&(!input.startsAt().equals(input.fromDate().atStartOfDay(ZONE).toInstant())||!input.endsAt().equals(input.toDate().plusDays(1).atStartOfDay(ZONE).toInstant())))
            throw error(HttpStatus.BAD_REQUEST,"DELEGATION_TIME_INVALID","All-day periods must use complete Singapore days");
        reason(actor,ownerProfile.id(),input.reason());
        if(id==null)validateNewStart(input);
        List<CoverInput> covers=input.covers()==null?List.of():input.covers();
        if(covers.size()>10||covers.stream().anyMatch(c->c==null||c.groupId()==null||c.delegateId()==null)
                ||covers.stream().map(CoverInput::groupId).distinct().count()!=covers.size())
            throw error(HttpStatus.BAD_REQUEST,"DELEGATION_SCOPE_INVALID","Select at most one primary delegate for each group");
        List<Rule> selected=new ArrayList<>();
        if(!covers.isEmpty())eligibleProfile(ownerProfile.id());
        for(CoverInput c:covers){
            if(ownerProfile.id().equals(c.delegateId()))throw error(HttpStatus.BAD_REQUEST,"DELEGATION_SELF","Select another person as delegate");
            DirectoryGroup group=requireGroup(ownerProfile.id(),c.groupId());
            DirectoryProfile delegate=eligibleProfile(c.delegateId());requireGroup(delegate.id(),c.groupId());
            boolean crossDepartment=!ownerProfile.department().equals(delegate.department());
            if(crossDepartment&&!superadmin(actor))throw error(HttpStatus.CONFLICT,"DELEGATION_DEPARTMENT_MISMATCH","The delegate must have the same exact department");
            selected.add(new Rule(UUID.randomUUID(),id,ownerProfile.id(),delegate.id(),delegate.name(),c.groupId(),group.name(),"Singapore",ownerProfile.department(),false,0,crossDepartment?actor:null));
        }
        return tx.execute(status->{
            SortedSet<String> locks=new TreeSet<>();locks.add(ownerProfile.id());selected.forEach(r->locks.add(r.delegateId()));
            for(String user:locks)repo.lockOwner(user);
            if(selected.stream().anyMatch(rule->rule.departmentOverrideActor()!=null)&&!superadmin(actor))
                throw error(HttpStatus.FORBIDDEN,"DELEGATION_DEPARTMENT_EXCEPTION_REVOKED","Superadmin authority is required for cross-department cover");
            if(id==null)validateNewStart(input);
            Period before=id==null?null:required(id);
            if(before!=null&&(!before.ownerId().equals(ownerProfile.id())||input.revision()==null||before.revision()!=input.revision()||before.cancelled()))
                throw error(HttpStatus.CONFLICT,"DELEGATION_REVISION_CONFLICT","The period changed; refresh before saving");
            if(before!=null&&input.fromDate().isBefore(clock.instant().atZone(ZONE).toLocalDate())&&!input.fromDate().equals(before.fromDate()))
                throw error(HttpStatus.BAD_REQUEST,"DELEGATION_BACKDATED","An active period's original start date must be retained");
            if(before!=null&&!before.allDay()&&Boolean.TRUE.equals(input.allDay()))
                throw error(HttpStatus.CONFLICT,"DELEGATION_TIME_REQUIRED","Refresh and edit this period with its exact start and end times");
            if(before!=null&&input.startsAt().isBefore(clock.instant())&&!input.startsAt().equals(before.startsAt()))
                throw error(HttpStatus.BAD_REQUEST,"DELEGATION_BACKDATED","An active period's original start time must be retained");
            if(repo.overlaps(ownerProfile.id(),input.startsAt(),input.endsAt(),id))throw error(HttpStatus.CONFLICT,"UNAVAILABLE_PERIOD_OVERLAP","These times overlap another unavailable period");
            for(Rule r:selected)if(repo.overlaps(r.delegateId(),input.startsAt(),input.endsAt(),null))
                throw error(HttpStatus.CONFLICT,"DELEGATE_UNAVAILABLE","The selected delegate is unavailable during this period");
            UUID saved=id==null?repo.insertPeriod(ownerProfile.id(),ownerProfile.name(),input):id;
            if(before!=null&&!repo.updatePeriod(before,input,false))throw error(HttpStatus.CONFLICT,"DELEGATION_REVISION_CONFLICT","Refresh before saving");
            long revision=before==null?1:before.revision()+1;
            List<Rule> rules=selected.stream().map(r->new Rule(r.id(),saved,r.ownerId(),r.delegateId(),r.delegateName(),r.groupId(),r.groupName(),r.country(),r.department(),false,revision,r.departmentOverrideActor())).toList();
            repo.replaceRules(saved,rules);
            repo.queuePeriod(saved);
            repo.queueAffectedOwner(ownerProfile.id());
            Period after=required(saved);
            UUID event=repo.audit(actor,actorProfile.name(),after,null,before==null?"PERIOD_CREATED":"PERIOD_UPDATED","SUCCEEDED",input.reason(),trace,null,
                    actorProfile.name()+" "+(before==null?"created":"updated")+" an unavailable period for "+ownerProfile.name()+" from "+input.fromDate()+" to "+input.toDate()+" (Asia/Singapore)",snapshot(before),snapshot(after));
            notifyPeriod(event,after,before,"Unavailable period "+(before==null?"created":"updated"));
            for(Rule rule:after.covers())repo.audit(actor,actorProfile.name(),after,rule,"COVER_RULE_SAVED","SUCCEEDED",input.reason(),trace,null,
                    rule.delegateName()+" selected to cover "+after.ownerName()+" in "+rule.groupName()+" / "+rule.department()+" from "+after.fromDate()+" to "+after.toDate(),Map.of(),Map.of("cover",rule,"fromDate",after.fromDate(),"toDate",after.toDate(),"timezone",ZONE.toString()));
            if(before!=null)for(Rule rule:before.covers())repo.audit(actor,actorProfile.name(),after,rule,"COVER_RULE_REPLACED","SUCCEEDED",input.reason(),trace,null,
                    "Previous cover by "+rule.delegateName()+" was replaced by revision "+after.revision(),Map.of("cover",rule),Map.of("revision",after.revision()));
            // Availability may be recorded even when the owner is already covering another person.
            // Preserve that fact, notify affected owners and let the task policy block unsafe cover.
var inbound=repo.jdbc().query("SELECT DISTINCT r.period_id FROM application.delegation_rule r JOIN application.unavailable_period p ON p.id=r.period_id WHERE r.delegate_id=? AND r.retired=FALSE AND p.cancelled=FALSE AND p.starts_at<? AND p.ends_at>?",
                    (rs,n)->rs.getObject(1,UUID.class),ownerProfile.id(),java.sql.Timestamp.from(input.endsAt()),java.sql.Timestamp.from(input.startsAt()));
            inbound.forEach(repo::queuePeriod);
            for(UUID affected:inbound){Period p=required(affected);UUID conflict=repo.audit(actor,actorProfile.name(),p,null,"DELEGATE_BECAME_UNAVAILABLE","NEEDS_ATTENTION",input.reason(),trace,null,
                    ownerProfile.name()+" recorded an absence overlapping existing cover; arrange replacement cover",Map.of(),Map.of("unavailablePeriodId",saved));notifyPeriod(conflict,p,null,"Cover needs attention");}
            return after;
        });
    }
    void validateNewStart(SavePeriod input){
        if(input.fromDate().isBefore(clock.instant().atZone(ZONE).toLocalDate()))
            throw error(HttpStatus.BAD_REQUEST,"DELEGATION_BACKDATED","New unavailable periods cannot start in the past");
        if(!Boolean.TRUE.equals(input.allDay())&&input.startsAt().isBefore(clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MINUTES)))
            throw error(HttpStatus.BAD_REQUEST,"DELEGATION_BACKDATED","Start time must be the current minute or later");
    }
    public Period cancel(String actor,String roles,UUID id,CancelPeriod input,String trace) {
        Period initial=required(id);DelegationVisibility.own(actor,initial.ownerId());DirectoryProfile acting=availableProfile(actor);reason(actor,initial.ownerId(),input.reason());
        return tx.execute(status->{repo.lockOwner(initial.ownerId());Period before=required(id);
            if(before.cancelled())return before;
            if(before.revision()!=input.revision())throw error(HttpStatus.CONFLICT,"DELEGATION_REVISION_CONFLICT","The period changed; refresh before cancelling");
            if(!repo.updatePeriod(before,new SavePeriod(before.fromDate(),before.toDate(),before.revision(),List.of(),input.reason(),before.startsAt(),before.endsAt(),before.allDay()),true))throw error(HttpStatus.CONFLICT,"DELEGATION_REVISION_CONFLICT","Refresh before cancelling");
            repo.queuePeriod(id);
            repo.queueAffectedOwner(before.ownerId());
            Period after=required(id);UUID event=repo.audit(actor,acting.name(),after,null,"PERIOD_CANCELLED","SUCCEEDED",input.reason(),trace,null,
                    acting.name()+" cancelled "+before.ownerName()+"'s unavailable period; unfinished covered tasks will be returned",snapshot(before),snapshot(after));
            for(Rule rule:before.covers())repo.audit(actor,acting.name(),after,rule,"COVER_RULE_CANCELLED","SUCCEEDED",input.reason(),trace,null,
                    acting.name()+" ended "+rule.delegateName()+"'s cover for "+after.ownerName(),Map.of("cover",rule),Map.of("cancelled",true));
            notifyPeriod(event,after,before,"Unavailable period cancelled");return after;
        });
    }
    public Period required(UUID id){return repo.find(id).orElseThrow(()->error(HttpStatus.NOT_FOUND,"DELEGATION_NOT_FOUND","Unavailable period not found"));}
    static void reason(String actor,String owner,String reason){
        if(reason!=null&&reason.length()>500)throw error(HttpStatus.BAD_REQUEST,"DELEGATION_REASON_INVALID","Use a reason of at most 500 characters");
        if(!actor.equals(owner)&&(reason==null||reason.isBlank()))throw error(HttpStatus.BAD_REQUEST,"DELEGATION_REASON_REQUIRED","A reason is required when acting for another user");
    }
    Map<String,Object> snapshot(Period period){
        if(period==null)return Map.of();
        Map<String,Object> values=new LinkedHashMap<>();values.put("periodId",period.id());values.put("ownerId",period.ownerId());
        values.put("fromDate",period.fromDate());values.put("toDate",period.toDate());values.put("startsAt",period.startsAt().atZone(ZONE).toOffsetDateTime().toString());values.put("endsAt",period.endsAt().atZone(ZONE).toOffsetDateTime().toString());values.put("allDay",period.allDay());
        values.put("timezone",ZONE.toString());values.put("revision",period.revision());values.put("cancelled",period.cancelled());values.put("covers",period.covers());return values;
    }
    void notifyPeriod(UUID event,Period period,Period before,String title){
        Set<String> recipients=new HashSet<>();recipients.add(period.ownerId());period.covers().forEach(r->recipients.add(r.delegateId()));if(before!=null)before.covers().forEach(r->recipients.add(r.delegateId()));
        for(String user:recipients)repo.alert(event,user,title,period.ownerName()+": "+period.fromDate()+" to "+period.toDate()+". Open Availability & Delegation for details.");
    }
    public String taskAction(Task task){
        var model=definitions.getBpmnModel(task.getProcessDefinitionId());
        var element=model==null?null:model.getFlowElement(task.getTaskDefinitionKey());
        if(element==null)return "UNSUPPORTED";
        String action=element.getAttributeValue("https://uobkh.example/workflow-platform/bpmn","userTaskAction");return action==null||action.isBlank()?"APPROVAL":action;
    }
    public List<Rule> rulesForTask(String owner,Task task) {
        var element = definitions.getBpmnModel(task.getProcessDefinitionId()).getFlowElement(task.getTaskDefinitionKey());
        if ("GROUP_VOTING".equals(element.getAttributeValue(PlatformBpmn.APP_NS, "approvalMode"))
                || element.getAttributeValue(PlatformBpmn.APP_NS, "delegatedService") != null) return List.of();
        if(owner==null||owner.length()!=79||!owner.startsWith("entra-"))return List.of();
        List<Rule> rules=repo.activeRules(owner);
        Set<String> groups=new HashSet<>();
        String prefix="entra-group-"+owner.substring(6,42)+"-";
        for(var link:tasks.getIdentityLinksForTask(task.getId()))if("candidate".equals(link.getType())&&link.getGroupId()!=null){
            String group=link.getGroupId().toLowerCase(Locale.ROOT);
            groups.add(group.startsWith(prefix)?group.substring(prefix.length()):group);
        }
        return groups.isEmpty()?rules:rules.stream().filter(r->groups.contains(r.groupId().toString())).toList();
    }
    public void guardTask(String taskId,String actor,String suppliedKey,String roles,boolean assignment) {
        checkTask(taskId,actor,suppliedKey,roles,assignment,true);
    }
    public record TaskActions(boolean canComplete,boolean canReassign) {}
    /** Presentation only: validate once without acquiring command row locks. */
    public TaskActions taskActions(String taskId,String actor,String roles) {
        try { boolean managed=checkTask(taskId,actor,null,roles,false,false); return new TaskActions(true,!managed); }
        catch(RuntimeException denied) { return new TaskActions(false,false); }
    }
    public boolean canActTask(String taskId,String actor,String roles,boolean assignment) {
        var allowed=taskActions(taskId,actor,roles);
        return assignment?allowed.canReassign():allowed.canComplete();
    }
    private boolean checkTask(String taskId,String actor,String suppliedKey,String roles,boolean assignment,boolean lock) {
        if(!auth.enabled())return false;
        Transfer t=repo.transfer(taskId).orElse(null);
        Task testTask=tasks.createTaskQuery().taskId(taskId).active().singleResult();
        if(testTask!=null&&"TEST".equals(repo.executionContext().resolve(testTask.getProcessInstanceId()).origin())) {
            if(t!=null&&List.of("ACTIVE","NEEDS_ATTENTION").contains(t.status())&&!t.originalAssignee().equals(t.effectiveAssignee())&&Objects.equals(testTask.getAssignee(),t.effectiveAssignee()))
                throw error(HttpStatus.CONFLICT,"TEST_COVER_RETURN_PENDING","Automatic cover is being removed from this test task; refresh before acting");
            return false;
        }
        if(t==null||List.of("COMPLETED","SUPERSEDED","RETURNED").contains(t.status())){
            Task pending=tasks.createTaskQuery().taskId(taskId).active().singleResult();
            if(pending!=null&&pending.getAssignee()!=null&&pending.getAssignee().startsWith("entra-")&&List.of("APPROVAL","REVIEW").contains(taskAction(pending))&&!rulesForTask(pending.getAssignee(),pending).isEmpty())
                throw error(HttpStatus.CONFLICT,"DELEGATION_PROCESSING","Cover is being applied; refresh the task before acting");
            return false;
        }
        if(lock)for(String user:new TreeSet<>(List.of(t.originalAssignee(),t.effectiveAssignee())))repo.lockOwner(user);
        var attributes=org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        Object identity=attributes==null?null:attributes.getAttribute(DelegationEntraTokens.Identity.class.getName(),0);
        // Hints already have a verified viewer; transport credentials remain mandatory for commands.
        if(lock || !(identity instanceof DelegationEntraTokens.Identity verified) || !actor.equals(verified.actor()))
            auth.require(suppliedKey,actor);
        if(assignment)throw error(HttpStatus.CONFLICT,"DELEGATION_MANAGED_TASK","Change or cancel the cover period to reassign this covered task");
        if(!"ACTIVE".equals(t.status())||!t.effectiveAssignee().equals(actor))throw error(HttpStatus.FORBIDDEN,"DELEGATION_TASK_FORBIDDEN","Only the effective delegate may perform this task");
        Rule r=repo.rule(t.ruleId()).orElseThrow();Period p=required(t.periodId());
        if(r.retired()||!"ACTIVE".equals(p.status()))throw error(HttpStatus.CONFLICT,"DELEGATION_EXPIRED","Cover is no longer active; refresh the task");
        validateRule(r,p);
        if(!"ACTIVE".equals(required(p.id()).status()))throw error(HttpStatus.CONFLICT,"DELEGATION_EXPIRED","Cover is no longer active; refresh the task");
        Task task=tasks.createTaskQuery().taskId(taskId).active().singleResult();
        if(task==null||!actor.equals(task.getAssignee()))throw error(HttpStatus.CONFLICT,"DELEGATION_TASK_CHANGED","The task assignment changed; refresh before acting");
        if(rulesForTask(t.originalAssignee(),task).stream().noneMatch(candidate->candidate.id().equals(r.id())))
            throw error(HttpStatus.CONFLICT,"DELEGATION_SCOPE_CHANGED","The task's group scope changed; refresh before acting");
        return true;
    }
    /** Called inside the successful engine command transaction, never after commit. */
    public void completed(String taskId,String actor,String trace,Map<String,Object> variables){
        if(!auth.enabled())return;Transfer t=repo.transfer(taskId).orElse(null);if(t==null||!"ACTIVE".equals(t.status()))return;
        if("TEST".equals(repo.executionContext().resolve(t.processInstanceId()).origin()))return;
        Rule r=repo.rule(t.ruleId()).orElseThrow();Period p=required(t.periodId());String outcome=variables.get("approved") instanceof Boolean approved?(approved?"APPROVED":"REJECTED"):"REVIEWED";
        repo.transferState(taskId,"COMPLETED");UUID event=repo.audit(actor,r.delegateName(),p,r,"DELEGATED_TASK_"+outcome,outcome,null,trace,t,
                r.delegateName()+" "+outcome.toLowerCase()+" "+t.taskName()+" on behalf of "+p.ownerName(),
                Map.of("originalAssignee",t.originalAssignee(),"effectiveAssignee",t.effectiveAssignee(),"status",t.status()),Map.of("status","COMPLETED","decision",outcome));
        repo.alert(event,p.ownerId(),"Covered task "+outcome.toLowerCase(),r.delegateName()+" acted on your behalf. Open delegation audit for details.");
    }
}
