package com.uobkh.workflowplatform.live;

import java.util.*;
import org.flowable.common.engine.api.delegate.event.*;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.Task;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.*;

@Configuration
public class WorkflowEngineChanges {
    @Bean ProcessEngineConfigurationConfigurer workflowChangeConfigurer(ObjectProvider<WorkflowChanges> changes){
        return config->{
            var listeners=config.getTypedEventListeners()==null?new HashMap<String,List<FlowableEventListener>>():new HashMap<>(config.getTypedEventListeners());
            FlowableEventListener listener=new FlowableEventListener(){
                public void onEvent(FlowableEvent event){
                    if(event instanceof FlowableEntityEvent entity){
                        if(entity.getEntity() instanceof Task task&&task.getProcessInstanceId()!=null)
                            changes.getObject().capture("task-change",task.getProcessInstanceId(),task.getAssignee(),null);
                        else if(entity.getEntity() instanceof ProcessInstance process)
                            changes.getObject().capture("process-change",process.getId(),null,null);
                    }else if(event instanceof FlowableEngineEvent engine&&engine.getProcessInstanceId()!=null)
                        changes.getObject().capture("process-change",engine.getProcessInstanceId(),null,null);
                }
                public boolean isFailOnException(){return true;}
                public boolean isFireOnTransactionLifecycleEvent(){return false;}
                public String getOnTransaction(){return null;}
                public Collection<? extends FlowableEventType> getTypes(){return List.of();}
            };
            for(String type:List.of("TASK_CREATED","TASK_ASSIGNED","TASK_COMPLETED","PROCESS_STARTED","PROCESS_COMPLETED","PROCESS_CANCELLED")){
                var current=new ArrayList<>(listeners.getOrDefault(type,List.of()));current.add(listener);listeners.put(type,current);
            }
            config.setTypedEventListeners(listeners);
        };
    }
}
