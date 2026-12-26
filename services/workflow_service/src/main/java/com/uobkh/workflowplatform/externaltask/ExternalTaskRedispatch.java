package com.uobkh.workflowplatform.externaltask;

import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.engine.ManagementService;
import org.flowable.engine.impl.util.CommandContextUtil;
import org.flowable.engine.runtime.Execution;
import org.flowable.job.api.Job;
import org.flowable.job.service.JobService;
import org.flowable.job.service.impl.persistence.entity.DeadLetterJobEntity;
import org.springframework.stereotype.Component;

/**
 * A worker's FAILED result becomes a native Flowable dead-letter job on the waiting EXTERNAL_TASK step, so it shows
 * as an incident and the operator recovers it with the ordinary job retry. The step keeps waiting meanwhile.
 */
@Component
public class ExternalTaskRedispatch {
    public static final String TYPE = "external-task-redispatch";

    private final ManagementService managementService;
    private final ExecutionIncidentService incidents;

    public ExternalTaskRedispatch(ManagementService managementService, ExecutionIncidentService incidents) {
        this.managementService = managementService;
        this.incidents = incidents;
    }

    /**
     * The worker completed the request after all: its earlier failure no longer needs an operator. Deletes that
     * request's dead-letter job, which would otherwise outlive the step, and resolves its incident.
     */
    void clear(String executionId, String requestId, String processInstanceId) {
        for (Job job : managementService.createDeadLetterJobQuery().executionId(executionId).handlerType(TYPE).list()) {
            if (!requestId.equals(job.getJobHandlerConfiguration())) continue;
            managementService.deleteDeadLetterJob(job.getId());
            incidents.resolveJob(job.getId(), processInstanceId);
        }
    }

    /** False when this request's failure is already waiting for an operator: a repeated FAILED changes nothing. */
    boolean deadLetter(Execution execution, String processDefinitionId, FlowElement step, String requestId, String topic,
                       String errorCode, String errorMessage) {
        boolean recorded = managementService.createDeadLetterJobQuery().executionId(execution.getId()).handlerType(TYPE)
                .list().stream().anyMatch(job -> requestId.equals(job.getJobHandlerConfiguration()));
        if (recorded) return false;
        managementService.executeCommand(context -> {
            JobService jobs = CommandContextUtil.getJobService(context);
            DeadLetterJobEntity job = jobs.createDeadLetterJob();
            job.setJobType(Job.JOB_TYPE_MESSAGE);
            job.setJobHandlerType(TYPE);
            job.setJobHandlerConfiguration(requestId);
            job.setExecutionId(execution.getId());
            job.setProcessInstanceId(execution.getProcessInstanceId());
            job.setProcessDefinitionId(processDefinitionId);
            job.setElementId(step.getId());
            job.setElementName(step.getName());
            job.setExclusive(true);
            job.setRetries(0);
            job.setTenantId(execution.getTenantId());
            job.setCustomValues(errorCode);
            job.setExceptionMessage("External task " + topic + " FAILED: " + errorCode);
            if (errorMessage != null && !errorMessage.isBlank()) job.setExceptionStacktrace(errorMessage);
            jobs.insertDeadLetterJob(job);
            return null;
        });
        return true;
    }
}
