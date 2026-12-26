package com.uobkh.workflowplatform.workflowexecution.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ManagementService;
import org.flowable.engine.RuntimeService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class ExecutionRecoveryService {
    private final FailedExecutionQuery failures;
    private final WorkflowExecutionService executions;
    private final ExecutionIncidentService incidents;
    private final ManagementService management;
    private final RuntimeService runtime;
    private final HistoryService history;
    private final ExecutionAuditService audit;
    private final ExecutionContextResolver contexts;
    private final RecoveryAuthorization authorization;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    public ExecutionRecoveryService(FailedExecutionQuery failures, WorkflowExecutionService executions,
            ExecutionIncidentService incidents, ManagementService management, RuntimeService runtime, HistoryService history,
            ExecutionAuditService audit, ExecutionContextResolver contexts, RecoveryAuthorization authorization, org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.failures = failures; this.executions = executions; this.incidents = incidents;
        this.management = management; this.runtime = runtime; this.history = history;
        this.audit = audit; this.contexts = contexts; this.authorization = authorization;
        this.jdbc = jdbc;
    }

    @Transactional
    public ProcessInstanceResponse restart(UUID id, RestartExecutionRequest request, String actor, String traceId,
                                            String credential, String roles, boolean fromCaseApi) {
        if (fromCaseApi) {
            actor = authorization.caseRecoveryActor(credential, actor);
        } else {
            authorization.requireGateway(credential, roles);
            com.uobkh.workflowplatform.serviceoperation.CaseOrigin.rejectVariables(request.variables());
        }
        if (fromCaseApi && request.caseId() != null) {
            incidents.ensureCaseRecoveryLock(request.caseId());
            jdbc.queryForList("SELECT case_reference FROM application.execution_recovery_case_lock WHERE case_reference=? FOR UPDATE", request.caseId());
        }
        var failure = failures.lock(id);
        if ("NOTIFICATION".equals(failure.category())) throw conflict("Recover notification failures in Notification Service; restarting the workflow cannot resend this notification.");
        boolean caseStart = "CASE".equals(failure.origin()) || request.caseId() != null;
        if (caseStart != fromCaseApi) throw conflict("Retry case starts only through the owning Case API record.");
        if (caseStart && (request.caseId() == null || !Objects.equals(failure.workflowKey(), request.workflowKey())
                || !Objects.equals(failure.businessKey(), request.businessKey())
                || (failure.originReference() != null && !Objects.equals(failure.originReference(), request.caseId()))))
            throw conflict("This failure does not belong to the supplied case.");
        if ("RESOLVED".equals(failure.status())) {
            if (failure.recoveredProcessId() != null) return executions.get(failure.recoveredProcessId());
            throw conflict("This failure has already been resolved. Refresh the monitor.");
        }
        if ("PROCESS_START".equals(failure.category()) && failure.processId() == null) {
            if (failure.origin() == null && !request.confirmLegacyTestApi() && !fromCaseApi)
                throw conflict("Confirm this legacy failure was a test/API start, or retry through its owning case.");
            ExecutionOrigin origin = fromCaseApi ? ExecutionOrigin.CASE : failure.origin() == null ? ExecutionOrigin.API : ExecutionOrigin.valueOf(failure.origin());
            String reference = fromCaseApi ? request.caseId() : failure.originReference();
            if (caseStart && history.createHistoricProcessInstanceQuery().processInstanceReferenceType("CASE")
                    .processInstanceReferenceId(reference).count() > 0)
                throw conflict("The case already has a workflow execution. Reconcile the case before retrying.");
            var process = executions.restartFailedStart(new StartProcessRequest(failure.workflowKey(), failure.version(),
                    failure.businessKey(), request.variables(), origin, reference), actor, traceId);
            incidents.recovered(id, process.processInstanceId(), actor, traceId, "Failed start recovered with a new process instance");
            audit.record(contexts.resolve(process.processInstanceId()), "PROCESS_RESTARTED", null, null, actor, "API", "STARTED",
                    traceId, "Failed workflow start restarted on its original published version", Map.of("failureId", id.toString()));
            return process;
        }
        if (fromCaseApi) throw conflict("The case workflow has already started; recover its existing execution.");
        if (failure.jobId() != null) {
            var job = management.createDeadLetterJobQuery().jobId(failure.jobId()).singleResult();
            if (job == null) throw conflict("This job is already retrying or no longer exists. Refresh the execution.");
            var process = runtime.createProcessInstanceQuery().processInstanceId(failure.processId()).singleResult();
            if (process == null || process.isSuspended()) throw conflict("Only a running, unsuspended workflow job can be resumed.");
            management.moveDeadLetterJobToExecutableJob(job.getId(), 3);
            incidents.retryQueued(id, actor, traceId);
            audit.record(contexts.resolve(failure.processId()), "JOB_RETRY_REQUESTED", job.getElementId(), null, actor,
                    "API", "QUEUED", traceId, "Failed workflow job queued for retry", Map.of("failureId", id.toString(), "jobId", job.getId()));
            return executions.get(failure.rootId());
        }
        throw conflict("The workflow is still waiting at its user task. Open the execution and retry that task action.");
    }
    private ApiException conflict(String message) { return new ApiException(HttpStatus.CONFLICT, "EXECUTION_RESTART_NOT_AVAILABLE", message); }
}
