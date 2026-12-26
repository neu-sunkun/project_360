package com.uobkh.workflowplatform.delegation;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.*;
import org.flowable.engine.*;
import org.flowable.task.api.Task;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.PostConstruct;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import static com.uobkh.workflowplatform.delegation.DelegationModels.*;
import com.uobkh.workflowplatform.delegation.DelegationModels.Period;
import static com.uobkh.workflowplatform.delegation.DelegationAuthorization.error;
import org.springframework.http.HttpStatus;

@Component
public class DelegationWorker {
    final DelegationService service;
    final DelegationRepository repo;
    final TaskService tasks;
    final HistoryService history;
    final ExecutionContextResolver contexts;
    final ExecutionAuditService executionAudit;
    final Clock clock;
    private final TransactionTemplate scans;
    private final ExecutorService executor=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("delegation-events").factory());
    private final AtomicBoolean queued=new AtomicBoolean();
    @Value("${delegation.wake-enabled:true}") private boolean wakeEnabled;
    @Value("${delegation.work-retention-hours:24}") private int retentionHours;
    @PostConstruct void validateRetention(){if(retentionHours<1||retentionHours>720)throw new IllegalArgumentException("Delegation work retention must be between 1 and 720 hours");}
    @PreDestroy void stop(){executor.shutdownNow();}
    @TransactionalEventListener(fallbackExecution=true)
    public void wake(DelegationRepository.WorkQueued event){
        if(!wakeEnabled||!service.auth.enabled()||!queued.compareAndSet(false,true))return;
        executor.execute(()->{try{tick();}finally{queued.set(false);}});
    }
    public DelegationWorker(DelegationService service,DelegationRepository repo,TaskService tasks,HistoryService history,
                            ExecutionContextResolver contexts,ExecutionAuditService executionAudit,Clock clock){
        this.service=service;this.repo=repo;this.tasks=tasks;this.history=history;this.contexts=contexts;this.executionAudit=executionAudit;this.clock=clock;
        this.scans=new TransactionTemplate(service.tx.getTransactionManager());this.scans.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }
    @Scheduled(fixedDelayString="${delegation.delay-ms:60000}")
    public void tick(){
        if(!service.auth.enabled())return;
        try{scans.executeWithoutResult(status->scan());}catch(RuntimeException failure){return;}
        for(int batch=0;batch<5;batch++){
            List<Work> work=service.tx.execute(status->repo.claim());
            if(work==null||work.isEmpty())break;
            for(Work item:work)process(item);
        }
    }
    void scan(){
var periods=repo.jdbc().query("SELECT id,scan_offset,lifecycle FROM application.unavailable_period WHERE lifecycle NOT IN ('ENDED','CANCELLED') AND next_scan_at<=? ORDER BY next_scan_at,id LIMIT 5 FOR UPDATE SKIP LOCKED",
                (rs,n)->Map.of("id",rs.getObject("id",UUID.class),"offset",rs.getInt("scan_offset"),"lifecycle",rs.getString("lifecycle")),repo.now());
        for(var row:periods){
            Period p=service.required((UUID)row.get("id"));String previous=(String)row.get("lifecycle");
            if(!p.status().equals(previous)){
                UUID event=repo.audit("system","Delegation scheduler",p,null,"PERIOD_STATE_"+p.status(),"SUCCEEDED",null,null,null,
                        p.ownerName()+"'s unavailable period is now "+p.status().toLowerCase()+" (Asia/Singapore)",Map.of("status",previous),Map.of("status",p.status()));
                service.notifyPeriod(event,p,null,"Unavailable period "+p.status().toLowerCase());
                repo.queueAffectedOwner(p.ownerId());
            }
            // Enumerate in pages before any queued assignments run; changing an assignee must not shift later pages.
            if(!"SCHEDULED".equals(p.status())){
                for(int offset=0;;offset+=25){
                    List<String> tracked=repo.jdbc().queryForList("SELECT task_id FROM application.delegation_task_transfer WHERE period_id=? AND status IN ('ACTIVE','NEEDS_ATTENTION') ORDER BY task_id LIMIT 25 OFFSET ?",String.class,p.id(),offset);
                    tracked.forEach(repo::queue);if(tracked.size()<25)break;
                }
                if("ACTIVE".equals(p.status())&&!p.covers().isEmpty()){
                    for(int offset=0;;offset+=25){
                        List<Task> tasksPage=tasks.createTaskQuery().active().taskAssignee(p.ownerId()).orderByTaskCreateTime().asc().orderByTaskId().asc().listPage(offset,25);
                        tasksPage.forEach(t->repo.queue(t.getId()));if(tasksPage.size()<25)break;
                    }
                }
            }
            Instant next="SCHEDULED".equals(p.status())?p.startsAt():p.endsAt();
            repo.jdbc().update("UPDATE application.unavailable_period SET lifecycle=?,scan_offset=?,next_scan_at=? WHERE id=?",
                    p.status(),0,Timestamp.from(next),p.id());
        }
    }
    @Scheduled(fixedDelayString="${delegation.cleanup-delay-ms:3600000}")
    public void cleanup(){
        if(service.auth.enabled())repo.jdbc().update("DELETE FROM application.delegation_work WHERE id IN (SELECT id FROM application.delegation_work WHERE status='DONE' AND completed_at<? ORDER BY completed_at,id LIMIT 500)",Timestamp.from(clock.instant().minus(Duration.ofHours(retentionHours))));
    }
    public void process(Work work){
        Task observed=tasks.createTaskQuery().taskId(work.taskId()).active().singleResult();
        Transfer previous=repo.transfer(work.taskId()).orElse(null);
        if(observed==null){service.tx.executeWithoutResult(status->{if(repo.owns(work)){closeMissing(previous);repo.settle(work,null);}});return;}
        String action=service.taskAction(observed);
        if(!List.of("APPROVAL","REVIEW").contains(action)){service.tx.executeWithoutResult(status->repo.settle(work,null));return;}
        var origin=repo.executionContext().resolve(observed.getProcessInstanceId());
        if("TEST".equals(origin.origin())){skipTest(work,observed,origin);return;}
        if(previous!=null&&List.of("ACTIVE","NEEDS_ATTENTION").contains(previous.status())&&!Objects.equals(previous.effectiveAssignee(),observed.getAssignee())){
            service.tx.executeWithoutResult(status->{if(repo.owns(work)){repo.transferState(work.taskId(),"SUPERSEDED");auditTask(previous,"TASK_ASSIGNMENT_SUPERSEDED","SUPERSEDED","An explicit assignment replaced this cover; the new assignment was retained",Map.of("effectiveAssignee",previous.effectiveAssignee()),Map.of("effectiveAssignee",Objects.toString(observed.getAssignee(),"")));repo.settle(work,null);}});return;
        }
        String owner=previous!=null&&List.of("ACTIVE","NEEDS_ATTENTION").contains(previous.status())?previous.originalAssignee():observed.getAssignee();
        if(owner==null||!owner.startsWith("entra-")){service.tx.executeWithoutResult(status->repo.settle(work,null));return;}
        List<Rule> matches=service.rulesForTask(owner,observed);
        if(matches.isEmpty()){
            service.tx.executeWithoutResult(status->{if(!repo.owns(work))return;repo.lockOwner(owner);
                Task current=tasks.createTaskQuery().taskId(work.taskId()).active().singleResult();
                if(previous!=null&&List.of("ACTIVE","NEEDS_ATTENTION").contains(previous.status())&&current!=null&&Objects.equals(current.getAssignee(),previous.effectiveAssignee())&&service.rulesForTask(owner,current).isEmpty()){
                    tasks.setAssignee(current.getId(),owner);repo.transferState(current.getId(),"RETURNED");
                    auditTask(previous,"TASK_RETURNED","RETURNED","Unfinished task returned to its original assignee after cover ended or was cancelled",Map.of("effectiveAssignee",previous.effectiveAssignee()),Map.of("effectiveAssignee",owner));
                }
                repo.settle(work,null);
            });return;
        }
        Rule chosen=matches.getFirst();Period period=service.required(chosen.periodId());
        try{
            if(repo.overlaps(chosen.delegateId(),period.startsAt(),period.endsAt(),null))throw error(HttpStatus.CONFLICT,"DELEGATE_UNAVAILABLE","The selected delegate is unavailable during this period");
            if(previous!=null&&"ACTIVE".equals(previous.status())&&previous.ruleId().equals(chosen.id())&&chosen.delegateId().equals(observed.getAssignee())){
                service.tx.executeWithoutResult(status->{if(repo.owns(work))repo.settle(work,null);});return;
            }
            if(matches.stream().map(Rule::delegateId).distinct().count()>1)throw error(HttpStatus.CONFLICT,"DELEGATION_AMBIGUOUS_SCOPE","Several active scopes select different delegates for this task; a supervisor must resolve the cover");
            service.validateRule(chosen,period);
            service.tx.executeWithoutResult(status->{
                if(!repo.owns(work))return;
                for(String user:new TreeSet<>(List.of(owner,chosen.delegateId())))repo.lockOwner(user);
                Task current=tasks.createTaskQuery().taskId(work.taskId()).active().singleResult();
                Rule live=repo.rule(chosen.id()).orElseThrow();Period currentPeriod=service.required(chosen.periodId());
                if(current==null||!Objects.equals(current.getAssignee(),observed.getAssignee())||live.retired()||!"ACTIVE".equals(currentPeriod.status())
                        ||repo.overlaps(chosen.delegateId(),currentPeriod.startsAt(),currentPeriod.endsAt(),null))throw error(HttpStatus.CONFLICT,"DELEGATION_CHANGED","Cover or assignment changed during processing");
                List<Rule> currentRules=service.rulesForTask(owner,current);
                if(currentRules.stream().noneMatch(r->r.id().equals(chosen.id()))||currentRules.stream().map(Rule::delegateId).distinct().count()>1)
                    throw error(HttpStatus.CONFLICT,"DELEGATION_SCOPE_CHANGED","Task scope changed during processing");
                Transfer old=repo.transfer(work.taskId()).orElse(null);
                if(old!=null&&List.of("ACTIVE","NEEDS_ATTENTION").contains(old.status())&&old.ruleId().equals(chosen.id())
                        &&old.periodId().equals(chosen.periodId())&&owner.equals(old.originalAssignee())
                        &&chosen.delegateId().equals(old.effectiveAssignee())&&chosen.delegateId().equals(current.getAssignee())){
                    // A failed eligibility check does not undo the assignment. Recovery verifies it; it does not assign it again.
                    if("NEEDS_ATTENTION".equals(old.status())){
                        repo.transferState(current.getId(),"ACTIVE");
                        repo.audit("system","Delegation scheduler",currentPeriod,chosen,"TASK_COVER_VERIFIED","SUCCEEDED",null,work.id().toString(),old,
                                "Existing cover by "+chosen.delegateName()+" for "+currentPeriod.ownerName()+" was verified again for "+current.getName()+". The assignment was unchanged",
                                Map.of("status","NEEDS_ATTENTION","effectiveAssignee",old.effectiveAssignee()),
                                Map.of("status","ACTIVE","effectiveAssignee",old.effectiveAssignee()));
                    }
                    repo.settle(work,null);return;
                }
                ExecutionContext context=contexts.resolve(current.getProcessInstanceId());
                var root=history.createHistoricProcessInstanceQuery().processInstanceId(context.rootProcessInstanceId()).singleResult();
                Transfer transfer=new Transfer(current.getId(),chosen.id(),chosen.periodId(),owner,chosen.delegateId(),current.getName(),action,current.getProcessInstanceId(),context.rootProcessInstanceId(),root==null?context.businessKey():root.getBusinessKey(),"ACTIVE");
                tasks.setAssignee(current.getId(),chosen.delegateId());repo.putTransfer(transfer);
                UUID event=repo.audit("system","Delegation scheduler",currentPeriod,chosen,"TASK_COVER_APPLIED","ACTIVE",null,work.id().toString(),transfer,
                        chosen.delegateName()+" now covers "+currentPeriod.ownerName()+" for "+current.getName(),Map.of("effectiveAssignee",Objects.toString(observed.getAssignee(),"")),Map.of("effectiveAssignee",chosen.delegateId(),"originalAssignee",owner,"groupId",chosen.groupId(),"department",chosen.department()));
                executionAudit.record(context,"TASK_DELEGATED",current.getTaskDefinitionKey(),current.getId(),"system","DELEGATION","ASSIGNED",work.id().toString(),
                        chosen.delegateName()+" covering "+currentPeriod.ownerName(),Map.of("delegationPeriodId",period.id(),"delegationRuleId",chosen.id(),"originalAssignee",owner,"assignee",chosen.delegateId()));
                repo.alert(event,chosen.delegateId(),"Task assigned for cover",currentPeriod.ownerName()+": "+current.getName()+". Open your assigned work to respond.");repo.settle(work,null);
            });
        }catch(RuntimeException failure){
            String code=failure instanceof ApiException api?api.getCode():"DELEGATION_PROCESSING_FAILED";
            service.tx.executeWithoutResult(status->{
                if(!repo.owns(work))return;
                Transfer old=repo.transfer(work.taskId()).orElse(null);
                if(old==null||!"NEEDS_ATTENTION".equals(old.status())){
                    ExecutionContext context=contexts.resolve(observed.getProcessInstanceId());
                    Transfer blocked=new Transfer(observed.getId(),chosen.id(),chosen.periodId(),owner,observed.getAssignee(),observed.getName(),action,observed.getProcessInstanceId(),context.rootProcessInstanceId(),context.businessKey(),"NEEDS_ATTENTION");
                    repo.putTransfer(blocked);UUID event=repo.audit("system","Delegation scheduler",period,chosen,"TASK_COVER_BLOCKED","NEEDS_ATTENTION",code,work.id().toString(),blocked,
                            "Cover could not be applied or verified for "+observed.getName()+". Review the recorded outcome code and arrange eligible cover.",Map.of(),Map.of("code",code));
                    repo.alert(event,owner,"Cover needs attention","An assigned task could not be covered. Open delegation audit for details.");repo.alert(event,chosen.delegateId(),"Cover needs attention","Eligibility or assignment needs review. No decision was made automatically.");
                }
                boolean retry=List.of("DIRECTORY_UNAVAILABLE","DIRECTORY_THROTTLED","DELEGATION_PROCESSING_FAILED","DELEGATION_CHANGED","DELEGATION_SCOPE_CHANGED").contains(code);
                repo.settle(work,retry?code:null);
            });
        }
    }
    void skipTest(Work work,Task observed,DelegationExecutionContext.Context origin) {
        service.tx.executeWithoutResult(status->{
            if(!repo.owns(work))return;
            Transfer old=repo.transfer(work.taskId()).orElse(null);
            boolean tracked=old!=null&&List.of("ACTIVE","NEEDS_ATTENTION").contains(old.status());
            String owner=tracked?old.originalAssignee():observed.getAssignee();
            if(owner==null||!owner.startsWith("entra-")){repo.settle(work,null);return;}
            for(String user:new TreeSet<>(tracked?List.of(owner,old.effectiveAssignee()):List.of(owner)))repo.lockOwner(user);
            Task current=tasks.createTaskQuery().taskId(work.taskId()).active().singleResult();
            if(current==null){closeMissing(old);repo.settle(work,null);return;}
            List<Rule> matches=service.rulesForTask(owner,current);
            Rule rule=tracked?repo.rule(old.ruleId()).orElse(null):matches.isEmpty()?null:matches.getFirst();
            if(rule==null){repo.settle(work,null);return;}
            Period period=service.required(rule.periodId());
            String before=Objects.toString(current.getAssignee(),"");
            boolean returned=tracked&&Objects.equals(current.getAssignee(),old.effectiveAssignee())&&!owner.equals(current.getAssignee());
            if(returned)tasks.setAssignee(current.getId(),owner);
            String effective=returned?owner:current.getAssignee();
            if(tracked)repo.transferState(current.getId(),Objects.equals(before,old.effectiveAssignee())||returned?"RETURNED":"SUPERSEDED");
            if(!repo.testSkipRecorded(current.getId(),period.id())) {
                Transfer skipped=new Transfer(current.getId(),rule.id(),period.id(),owner,effective,current.getName(),service.taskAction(current),current.getProcessInstanceId(),origin.rootId(),origin.businessKey(),"SKIPPED");
                repo.audit("system","Delegation scheduler",period,rule,"TASK_COVER_SKIPPED_TEST","SKIPPED","TEST_EXECUTION",work.id().toString(),skipped,
                        "Not delegated because this is a workflow test execution: "+current.getName()+(returned?". Existing automatic cover was removed and the task returned to its original owner":". The existing assignment was retained"),
                        Map.of("effectiveAssignee",before),Map.of("executionOrigin","TEST","effectiveAssignee",Objects.toString(effective,""),"automaticCoverRemoved",returned));
            }
            repo.settle(work,null);
        });
    }
    void closeMissing(Transfer previous){if(previous!=null&&List.of("ACTIVE","NEEDS_ATTENTION").contains(previous.status())){
        repo.transferState(previous.taskId(),"COMPLETED");auditTask(previous,"TASK_CLOSED","CLOSED","Task is no longer active; no automatic approval or review was performed",Map.of("status",previous.status()),Map.of("status","CLOSED"));}}
    void auditTask(Transfer t,String action,String outcome,String summary,Object before,Object after){
        Rule rule=repo.rule(t.ruleId()).orElseThrow();Period period=service.required(t.periodId());
        UUID event=repo.audit("system","Delegation scheduler",period,rule,action,outcome,null,null,t,summary,before,after);
        repo.alert(event,period.ownerId(),"Delegated task updated",summary);repo.alert(event,rule.delegateId(),"Delegated task updated",summary);
    }
}
