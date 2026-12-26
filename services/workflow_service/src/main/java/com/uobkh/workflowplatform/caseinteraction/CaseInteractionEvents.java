package com.uobkh.workflowplatform.caseinteraction;

import org.flowable.common.engine.api.delegate.event.*;
import org.flowable.engine.impl.util.CommandContextUtil;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.flowable.task.service.impl.persistence.entity.TaskEntity;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.*;

@Configuration
public class CaseInteractionEvents {
    @Bean
    ProcessEngineConfigurationConfigurer caseInteractionConfigurer(ObjectProvider<CaseInteractionOutbox> outbox,
            @Value("${case-notifications.enabled:false}") boolean notifications) {
        return config -> {
            var listeners = config.getTypedEventListeners() == null
                    ? new HashMap<String,List<FlowableEventListener>>() : new HashMap<>(config.getTypedEventListeners());
            FlowableEventListener listener = new TaskEvents(outbox,notifications);
            for (String type : List.of("TASK_CREATED", "TASK_ASSIGNED", "TASK_COMPLETED", "TASK_OWNER_CHANGED",
                    "ENTITY_CREATED", "ENTITY_UPDATED", "ENTITY_DELETED")) {
                var configured = new ArrayList<>(listeners.getOrDefault(type, List.of()));
                configured.add(listener);
                listeners.put(type, configured);
            }
            config.setTypedEventListeners(listeners);
        };
    }

    private record TaskEvents(ObjectProvider<CaseInteractionOutbox> outbox, boolean notifications) implements FlowableEventListener {
        public void onEvent(FlowableEvent event) {
            if (!(event instanceof FlowableEntityEvent entity)) return;
            var type = event.getType();
            TaskEntity task;
            if (entity.getEntity() instanceof TaskEntity item && type != FlowableEngineEventType.ENTITY_CREATED) {
                task = item;
            } else if (entity.getEntity() instanceof IdentityLink link && link.getTaskId()!=null
                    && IdentityLinkType.CANDIDATE.equals(link.getType())) {
                task = CommandContextUtil.getTaskService().getTask(link.getTaskId());
            } else {
                return;
            }
            if (task == null) return;
            if(type==FlowableEngineEventType.ENTITY_DELETED && entity.getEntity() instanceof TaskEntity
                    && outbox.getObject().refreshParticipants(task.getId()))return;
            if (task.getProcessInstanceId() == null) return;
            if (notifications && (type == FlowableEngineEventType.TASK_CREATED || type == FlowableEngineEventType.TASK_ASSIGNED)) {
                outbox.getObject().capture(task.getId());
            }
            var process = CommandContextUtil.getExecutionEntityManager().findById(task.getProcessInstanceId());
            var root = process == null ? null : process.getRootProcessInstance();
            if (root == null || !"CASE".equals(root.getReferenceType()) || root.getReferenceId() == null
                    || !root.getReferenceId().matches("[1-9][0-9]{0,17}")) return;
            outbox.getObject().captureParticipants(Long.parseLong(root.getReferenceId()),root.getId(),task.getId(),null);
            if (type == FlowableEngineEventType.TASK_ASSIGNED) {
                outbox.getObject().refreshReassignedAssignee(task.getId(),task.getAssignee());
            }
        }

        // The intent must commit with the engine command.
        public boolean isFailOnException() { return true; }
        public boolean isFireOnTransactionLifecycleEvent() { return false; }
        public String getOnTransaction() { return null; }
        public Collection<? extends FlowableEventType> getTypes() { return List.of(); }
    }
}
