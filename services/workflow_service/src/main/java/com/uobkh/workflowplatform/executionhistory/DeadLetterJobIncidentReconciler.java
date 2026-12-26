package com.uobkh.workflowplatform.executionhistory;

import com.uobkh.workflowplatform.externaltask.ExternalTaskRedispatch;

import org.flowable.engine.ManagementService;
import org.flowable.job.api.Job;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DeadLetterJobIncidentReconciler {

    private final ManagementService managementService;
    private final JobFailureIncidentListener listener;
    private final ExecutionIncidentService incidentService;

    public DeadLetterJobIncidentReconciler(ManagementService managementService,
                                           JobFailureIncidentListener listener,
                                           ExecutionIncidentService incidentService) {
        this.managementService = managementService;
        this.listener = listener;
        this.incidentService = incidentService;
    }

    @Scheduled(fixedDelayString = "${execution-history.dead-letter-scan-ms:60000}")
    public void reconcile() {
        for (Job job : managementService.createDeadLetterJobQuery()
                .orderByJobCreateTime().desc().listPage(0, 100)) {
            try {
                if (incidentService.hasRecordedDeadLetter(job.getId())) continue;
                // A worker's FAILED result: its errorCode and the topic are safe to show; its errorMessage is not.
                boolean workerFailed = ExternalTaskRedispatch.TYPE.equals(job.getJobHandlerType());
                incidentService.record(new IncidentInput(listener.context(job), job.getElementId(), null, job.getId(),
                        "DEAD_LETTER_JOB", "CRITICAL", workerFailed ? job.getCustomValues() : "JOB_DEAD_LETTERED",
                        workerFailed ? job.getExceptionMessage() : "An asynchronous workflow job exhausted its retries.", null,
                        "dead-letter-reconciler", null, "dead-letter:" + job.getId() + ":" + java.util.UUID.randomUUID()));
            } catch (RuntimeException ignored) {
                // The next scheduled pass retries reconciliation.
            }
        }
    }
}
