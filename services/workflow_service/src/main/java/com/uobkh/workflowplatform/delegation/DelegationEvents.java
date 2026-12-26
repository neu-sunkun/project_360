package com.uobkh.workflowplatform.delegation;

import org.flowable.common.engine.api.delegate.event.*;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.flowable.task.api.Task;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import java.util.*;

@Configuration
@ConditionalOnProperty(name="delegation.enabled",havingValue="true")
public class DelegationEvents {
    @Bean ProcessEngineConfigurationConfigurer delegationEventConfigurer(ObjectProvider<DelegationRepository> repository) {
        return config->{
            var listeners=config.getTypedEventListeners()==null?new HashMap<String,List<FlowableEventListener>>():new HashMap<>(config.getTypedEventListeners());
            FlowableEventListener listener=new FlowableEventListener(){
                public void onEvent(FlowableEvent event){
                    if(!(event instanceof FlowableEntityEvent entity)||!(entity.getEntity() instanceof Task task)||task.getProcessInstanceId()==null)return;
                    DelegationRepository repo=repository.getObject();
                    boolean tracked=repo.transfer(task.getId()).filter(t->List.of("ACTIVE","NEEDS_ATTENTION").contains(t.status())).isPresent();
                    if(tracked||(task.getAssignee()!=null&&task.getAssignee().startsWith("entra-")&&!repo.activeRules(task.getAssignee()).isEmpty()))repo.queue(task.getId());
                }
                public boolean isFailOnException(){return true;}
                public boolean isFireOnTransactionLifecycleEvent(){return false;}
                public String getOnTransaction(){return null;}
                public Collection<? extends FlowableEventType> getTypes(){return List.of();}
            };
            for(String type:List.of("TASK_CREATED","TASK_ASSIGNED","TASK_COMPLETED")){var values=new ArrayList<>(listeners.getOrDefault(type,List.of()));values.add(listener);listeners.put(type,values);}
            config.setTypedEventListeners(listeners);
        };
    }
}
