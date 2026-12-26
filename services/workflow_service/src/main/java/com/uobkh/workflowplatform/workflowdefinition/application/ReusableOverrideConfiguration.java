package com.uobkh.workflowplatform.workflowdefinition.application;

import org.flowable.common.engine.api.delegate.event.FlowableEntityEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.flowable.common.engine.api.delegate.event.FlowableEventType;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.flowable.task.api.Task;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Instant;
import java.util.*;

/** Applies to old pinned children too, without changing their deployed definition. */
@Configuration
public class ReusableOverrideConfiguration {
    @Bean
    ProcessEngineConfigurationConfigurer reusableOverrideConfigurer(ObjectProvider<RuntimeService> runtime,
                                                                    ObjectProvider<TaskService> tasks) {
        return configuration -> {
            Map<String, List<FlowableEventListener>> listeners = configuration.getTypedEventListeners() == null
                    ? new HashMap<>() : new HashMap<>(configuration.getTypedEventListeners());
            List<FlowableEventListener> created = new ArrayList<>(listeners.getOrDefault("TASK_CREATED", List.of()));
            created.add(new FlowableEventListener() {
                public void onEvent(FlowableEvent event) {
                    if (!(event instanceof FlowableEntityEvent entity) || !(entity.getEntity() instanceof Task task)
                            || task.getProcessInstanceId() == null) return;
                    Object overrides = runtime.getObject().getVariable(task.getExecutionId(), ReusableOverrides.VARIABLE);
                    String id = task.getTaskDefinitionKey();
                    TaskService service = tasks.getObject();
                    String name = ReusableOverrides.value(overrides, id, "name", null);
                    if (name != null) task.setName(name);
                    String assignee = ReusableOverrides.value(overrides, id, "assignee", null);
                    if (assignee != null) service.setAssignee(task.getId(), assignee);
                    String groups = ReusableOverrides.value(overrides, id, "candidateGroup", null);
                    if (groups != null) {
                        service.getIdentityLinksForTask(task.getId()).stream()
                                .filter(link -> "candidate".equals(link.getType()) && link.getGroupId() != null)
                                .forEach(link -> service.deleteCandidateGroup(task.getId(), link.getGroupId()));
                        for (String group : groups.split(",")) if (!group.isBlank()) service.addCandidateGroup(task.getId(), group.trim());
                    }
                    String priority = ReusableOverrides.value(overrides, id, "priority", null);
                    if (priority != null) task.setPriority(Integer.parseInt(priority));
                    String due = ReusableOverrides.value(overrides, id, "dueDate", null);
                    if (due != null) task.setDueDate(Date.from(Instant.parse(due)));
                    String form = ReusableOverrides.value(overrides, id, "formKey", null);
                    if (form != null) task.setFormKey(form);
                    if (name != null || priority != null || due != null || form != null) service.saveTask(task);
                }
                public boolean isFailOnException() { return true; }
                public boolean isFireOnTransactionLifecycleEvent() { return false; }
                public String getOnTransaction() { return null; }
                public Collection<? extends FlowableEventType> getTypes() { return List.of(); }
            });
            listeners.put("TASK_CREATED", created);
            configuration.setTypedEventListeners(listeners);
        };
    }
}
