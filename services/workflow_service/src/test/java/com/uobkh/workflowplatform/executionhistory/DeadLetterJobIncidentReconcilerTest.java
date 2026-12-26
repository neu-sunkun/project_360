package com.uobkh.workflowplatform.executionhistory;

import org.flowable.engine.ManagementService;
import org.flowable.job.api.DeadLetterJobQuery;
import org.flowable.job.api.Job;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeadLetterJobIncidentReconcilerTest {

    @Test
    void reconcilesDeadLetterJobsWithTheCanonicalIdempotencyKey() {
        ManagementService managementService = mock(ManagementService.class);
        DeadLetterJobQuery query = mock(DeadLetterJobQuery.class);
        JobFailureIncidentListener listener = mock(JobFailureIncidentListener.class);
        ExecutionIncidentService incidentService = mock(ExecutionIncidentService.class);
        Job job = mock(Job.class);
        ExecutionContext context = new ExecutionContext("root-1", "process-1", UUID.randomUUID(),
                "workflowKey", 3, "CASE-1");

        when(job.getId()).thenReturn("job-42");
        when(job.getElementId()).thenReturn("asyncTask");
        when(listener.context(job)).thenReturn(context);
        when(managementService.createDeadLetterJobQuery()).thenReturn(query);
        when(query.orderByJobCreateTime()).thenReturn(query);
        when(query.desc()).thenReturn(query);
        when(query.listPage(0, 100)).thenReturn(List.of(job));
        when(incidentService.record(any())).thenReturn(UUID.randomUUID());

        new DeadLetterJobIncidentReconciler(managementService, listener, incidentService).reconcile();

        ArgumentCaptor<IncidentInput> input = ArgumentCaptor.forClass(IncidentInput.class);
        verify(incidentService).record(input.capture());
        assertThat(input.getValue().context()).isEqualTo(context);
        assertThat(input.getValue().category()).isEqualTo("DEAD_LETTER_JOB");
        assertThat(input.getValue().severity()).isEqualTo("CRITICAL");
        assertThat(input.getValue().sourceEventKey()).startsWith("dead-letter:job-42:");
    }
}
