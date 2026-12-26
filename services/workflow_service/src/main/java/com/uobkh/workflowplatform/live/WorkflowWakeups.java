package com.uobkh.workflowplatform.live;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Coalesced post-commit acceleration. Persisted work and periodic recovery remain authoritative. */
@Component
public class WorkflowWakeups {
    public record Work(String kind){}
    final ExecutorService executor=Executors.newFixedThreadPool(4,Thread.ofPlatform().daemon().name("workflow-wakeup-",0).factory());
    final ConcurrentHashMap<String,AtomicInteger> pending=new ConcurrentHashMap<>();
    final ObjectProvider<com.uobkh.workflowplatform.caseinteraction.CaseInteractionDispatcher> cases;
    final ObjectProvider<com.uobkh.workflowplatform.caseinteraction.CaseParticipantDispatcher> participants;
    final ObjectProvider<com.uobkh.workflowplatform.notification.NotificationOutboxDispatcher> email;
    final ObjectProvider<com.uobkh.workflowplatform.workflowdefinition.application.DependencyPublicationWorker> dependencies;
    final ObjectProvider<com.uobkh.workflowplatform.delegation.DelegationAlertPublisher> delegation;
    final ObjectProvider<WorkflowChangeDispatcher> changes;
    public WorkflowWakeups(ObjectProvider<com.uobkh.workflowplatform.caseinteraction.CaseInteractionDispatcher> cases,
            ObjectProvider<com.uobkh.workflowplatform.caseinteraction.CaseParticipantDispatcher> participants,
            ObjectProvider<com.uobkh.workflowplatform.notification.NotificationOutboxDispatcher> email,
            ObjectProvider<com.uobkh.workflowplatform.workflowdefinition.application.DependencyPublicationWorker> dependencies,
            ObjectProvider<com.uobkh.workflowplatform.delegation.DelegationAlertPublisher> delegation,ObjectProvider<WorkflowChangeDispatcher> changes){
        this.cases=cases;this.participants=participants;this.email=email;this.dependencies=dependencies;this.delegation=delegation;this.changes=changes;
    }
    @EventListener(ApplicationReadyEvent.class)public void ready(){for(String kind:new String[]{"changes","cases","participants","email","dependencies","delegation"})wake(new Work(kind));}
    @TransactionalEventListener(fallbackExecution=true)public void wake(Work work){
        var state=pending.computeIfAbsent(work.kind(),key->new AtomicInteger());
        if(state.getAndIncrement()!=0)return;
        try{executor.execute(()->{
            int observed=1;
            do{
                try{switch(work.kind()){
                    case "cases"->{var target=cases.getIfAvailable();if(target!=null)target.dispatchPending();}
                    case "participants"->{var target=participants.getIfAvailable();if(target!=null)target.dispatchPending();}
                    case "email"->{var target=email.getIfAvailable();if(target!=null)target.dispatch();}
                    case "dependencies"->{var target=dependencies.getIfAvailable();if(target!=null)target.tick();}
                    case "delegation"->{var target=delegation.getIfAvailable();if(target!=null)target.publish();}
                    case "changes"->{var target=changes.getIfAvailable();if(target!=null)target.tick();}
                    default->throw new IllegalArgumentException("Unknown workflow wakeup");
                }}catch(Exception failure){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Workflow wakeup failed; scheduled recovery retained");}
                observed=state.addAndGet(-observed);
            }while(observed>0&&!Thread.currentThread().isInterrupted());
        });}catch(RejectedExecutionException stopped){state.set(0);}
    }
    @jakarta.annotation.PreDestroy public void close(){executor.shutdownNow();}
}
