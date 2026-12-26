package com.uobkh.workflowplatform.executionhistory;

import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.common.engine.api.delegate.event.FlowableEntityEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.flowable.common.engine.api.delegate.event.FlowableEventType;
import org.flowable.job.api.Job;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

@Component
public class JobFailureIncidentListener implements FlowableEventListener {

    private final ExecutionContextResolver contextResolver;
    private final ExecutionIncidentService incidentService;

    public JobFailureIncidentListener(ExecutionContextResolver contextResolver,
                                      ExecutionIncidentService incidentService) {
        this.contextResolver = contextResolver;
        this.incidentService = incidentService;
    }

    @Override
    public void onEvent(FlowableEvent event) {
        if (!(event instanceof FlowableEntityEvent entityEvent) || !(entityEvent.getEntity() instanceof Job job)) {
            return;
        }
        try {
            if (event.getType() == FlowableEngineEventType.JOB_EXECUTION_SUCCESS) {
                incidentService.resolveJob(job.getId(), job.getProcessInstanceId());
                return;
            }
            ExecutionContext context = context(job);
            boolean deadLetter = event.getType() == FlowableEngineEventType.JOB_MOVED_TO_DEADLETTER;
            incidentService.record(new IncidentInput(context, job.getElementId(), null, job.getId(),
                    deadLetter ? "DEAD_LETTER_JOB" : "ASYNC_JOB", deadLetter ? "CRITICAL" : "ERROR",
                    deadLetter ? "JOB_DEAD_LETTERED" : "JOB_EXECUTION_FAILED",
                    deadLetter ? "An asynchronous workflow job exhausted its retries."
                            : "An asynchronous workflow job execution failed.",
                    null, "flowable-engine", null,
                    (deadLetter ? "dead-letter:" : "job-failure:") + job.getId() + ":" + java.util.UUID.randomUUID()));
        } catch (RuntimeException ignored) {
            // Observability must never change Flowable command behavior.
        }
    }

    ExecutionContext context(Job job) {
        if (job.getProcessInstanceId() == null || job.getProcessDefinitionId() == null) return null;
        try {
            return contextResolver.resolve(job.getProcessInstanceId());
        } catch (RuntimeException ignored) {
            return contextResolver.fromProcessDefinition(job.getProcessInstanceId(), job.getProcessInstanceId(),
                    job.getProcessDefinitionId(), null);
        }
    }

    @Override
    public boolean isFailOnException() { return false; }

    @Override
    public boolean isFireOnTransactionLifecycleEvent() { return false; }

    @Override
    public String getOnTransaction() { return null; }

    @Override
    public Collection<? extends FlowableEventType> getTypes() {
        return List.of(FlowableEngineEventType.JOB_EXECUTION_FAILURE,
                FlowableEngineEventType.JOB_EXECUTION_SUCCESS,
                FlowableEngineEventType.JOB_MOVED_TO_DEADLETTER);
    }
}
