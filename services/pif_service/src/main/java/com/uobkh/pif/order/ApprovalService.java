package com.uobkh.pif.order;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.order.PifOrder.Status;
import com.uobkh.pif.workflow.WorkflowClients;
import com.uobkh.pif.workflow.WorkflowRefusals;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * EKS dev testing only: either EAM or client can approve at the shared task on a SENT EAM order. Older workflows
 * retain their original approval tasks. Like Submit, the approval, decision and audit are stored together first,
 * then the decision is delivered. Repeating the winning request redelivers it if needed.
 */
@Service
public class ApprovalService {
    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);
    private static final String APPROVAL_LOOKUP_UNAVAILABLE = "Workflow Service could not be asked about the approval task; try again";
    private static final String SAVED_APPROVAL_DELIVERY_FAILED =
            "The approval is saved but the workflow could not be updated; send the same request again";
    /** How many recent candidates per route the pending lookup checks with Workflow Service. */
    static final int PENDING_SCAN = 20;
    static final Map<String, Object> APPROVED = Map.of("pifApproval", "APPROVED");

    private final OrderRepository orders;
    private final ApprovalRepository approvals;
    private final WorkflowDecisionRepository decisions;
    private final OrderAuditRepository audit;
    private final WorkflowClients workflow;
    private final TransactionTemplate transactions;
    private final PifProperties.Workflow tasks;
    private final Clock clock;

    public ApprovalService(OrderRepository orders, ApprovalRepository approvals, WorkflowDecisionRepository decisions,
                           OrderAuditRepository audit, WorkflowClients workflow, TransactionTemplate transactions,
                           PifProperties properties, Clock clock) {
        this.orders = orders;
        this.approvals = approvals;
        this.decisions = decisions;
        this.audit = audit;
        this.workflow = workflow;
        this.transactions = transactions;
        this.tasks = properties.workflow();
        this.clock = clock;
    }

    /** The order now waiting at this kind's approval task, for the test page. */
    public record PendingOrder(UUID orderId, String reference, String caseNumber, String clientNames, Instant sentAt,
                               int version) { }

    /** A recorded approval; {@code workflow} is COMPLETED or ALREADY_COMPLETED. */
    public record Approval(UUID orderId, String kind, Instant approvedAt, String approvedBy, String workflow) { }

    /** The latest waiting shared approval, or the latest waiting approval of this kind on a legacy workflow. */
    public Optional<PendingOrder> pending(ApprovalKind kind) {
        return pending(kind, true).or(() -> pending(kind, false));
    }

    private Optional<PendingOrder> pending(ApprovalKind kind, boolean shared) {
        String taskKey = taskKey(kind, shared);
        for (ApprovalRepository.Candidate candidate : approvals.unapprovedSent(kind, shared, PENDING_SCAN)) {
            if (waiting(taskKey, candidate)) {
                return Optional.of(new PendingOrder(candidate.orderId(), candidate.reference(), candidate.caseNumber(),
                        candidate.clientNames(), candidate.sentAt(), candidate.version()));
            }
        }
        return Optional.empty();
    }

    private boolean waiting(String taskKey, ApprovalRepository.Candidate candidate) {
        try {
            return workflow.waiting(taskKey, candidate.processInstanceId(), candidate.caseId());
        } catch (HttpClientErrorException.NotFound unknown) {
            return false;
        } catch (RestClientException | ServiceTokens.ServiceUnavailable | IllegalStateException unavailable) {
            log.warn("Could not ask Workflow Service whether order {} waits for approval: {}", candidate.orderId(),
                    unavailable.getClass().getSimpleName());
            throw workflowUnavailable();
        }
    }

    /**
     * Records the approval and completes the approval task with {@code pifApproval=APPROVED}. {@code actor} is the
     * audit identity, {@code workflowActor} the canonical Workflow identity of the caller (the task's assignee).
     */
    public Approval approve(ApprovalKind kind, UUID orderId, String actor, String workflowActor, String userProof) {
        PifOrder current = orders.find(orderId).orElseThrow(ApprovalService::notFound);
        Optional<ApprovalRepository.Approval> recorded = approvals.find(orderId, kind);
        if (recorded.isPresent()) return deliver(kind, orderId, recorded.get()); // A repeat: redeliver if needed.
        requireSent(current);
        if (current.processInstanceId() == null || current.caseId() == null) throw notPending(kind);
        boolean shared = approvals.eamApprovalRequestsQueued(orderId);
        requireNotApprovedByOther(kind, orderId, shared);
        String taskKey = taskKey(kind, shared);
        GatewayAuthentication.requireUserProof(userProof);
        WorkflowClients.WorkflowDecision prepared = lookup(kind, () -> shared
                ? workflow.prepareAssignedDecision(taskKey, current.processInstanceId(), current.caseId(), APPROVED, workflowActor)
                : workflow.prepareDecision(taskKey, current.processInstanceId(), current.caseId(), APPROVED, workflowActor));
        workflow.authorize(prepared, userProof);
        ApprovalRepository.Approval saved = transactions.execute(status -> {
            PifOrder locked = orders.lock(orderId).orElseThrow(ApprovalService::notFound);
            Optional<ApprovalRepository.Approval> already = approvals.find(orderId, kind);
            if (already.isPresent()) return already.get(); // Approved concurrently; that one's decision is stored.
            requireSent(locked);
            if (locked.version() != current.version() || !Objects.equals(locked.caseId(), prepared.caseId())
                    || !Objects.equals(locked.processInstanceId(), prepared.processInstanceId())) throw notPending(kind);
            requireNotApprovedByOther(kind, orderId, shared);
            Instant now = clock.instant();
            approvals.insert(orderId, kind, actor, now);
            if (kind == ApprovalKind.CLIENT) approvals.markClientAccepted(orderId, now);
            decisions.insert(orderId, prepared, kind.decision(), locked.version(), null, now);
            audit.record(orderId, kind.auditEvent(), actor, Map.of("version", locked.version(), "taskKey", taskKey), now);
            return new ApprovalRepository.Approval(actor, now);
        });
        return deliver(kind, orderId, saved);
    }

    private Approval deliver(ApprovalKind kind, UUID orderId, ApprovalRepository.Approval recorded) {
        String outcome = WorkflowClients.Recorded.ALREADY_COMPLETED.name();
        Optional<WorkflowDecisionRepository.SavedDecision> saved = decisions.findFor(orderId, kind.decision());
        if (saved.isPresent() && saved.get().deliveredAt() == null) outcome = tellWorkflow(kind, saved.get()).name();
        return new Approval(orderId, kind.path(), recorded.approvedAt(), recorded.approvedBy(), outcome);
    }

    private WorkflowClients.Recorded tellWorkflow(ApprovalKind kind, WorkflowDecisionRepository.SavedDecision saved) {
        try {
            WorkflowClients.Recorded recorded = workflow.deliverDecision(saved.workflowDecision());
            decisions.markDelivered(saved.commandId(), clock.instant());
            return recorded;
        } catch (HttpClientErrorException refused) {
            log.warn("Workflow Service refused the {} approval of order {}: HTTP {}", kind.path(), saved.orderId(),
                    refused.getStatusCode().value());
            ApiException unauthorized = WorkflowRefusals.unauthorized(refused, SAVED_APPROVAL_DELIVERY_FAILED,
                    "The approval is saved.");
            if (unauthorized != null) throw unauthorized;
            ApiException refusal = refusal(kind, refused);
            throw new ApiException(refusal.status(), refusal.code(), "The approval is saved. " + refusal.getMessage());
        } catch (RestClientException | ServiceTokens.ServiceUnavailable exception) {
            log.warn("Could not deliver the {} approval of order {}: {}", kind.path(), saved.orderId(),
                    exception.getClass().getSimpleName());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "WORKFLOW_NOT_UPDATED", SAVED_APPROVAL_DELIVERY_FAILED);
        }
    }

    /** Reads the waiting task occurrence; a lookup failure is an API error, never a 500. */
    private WorkflowClients.WorkflowDecision lookup(ApprovalKind kind, Supplier<WorkflowClients.WorkflowDecision> call) {
        try {
            return call.get();
        } catch (HttpClientErrorException refused) {
            ApiException unauthorized = WorkflowRefusals.unauthorized(refused, APPROVAL_LOOKUP_UNAVAILABLE);
            if (unauthorized != null) throw unauthorized;
            int status = refused.getStatusCode().value();
            if (status == 403 || status == 404 || status == 409) throw refusal(kind, refused);
            log.warn("Workflow Service answered HTTP {} to the {} approval lookup", status, kind.path());
            throw workflowUnavailable();
        } catch (RestClientException | ServiceTokens.ServiceUnavailable | IllegalStateException unavailable) {
            log.warn("Could not read the {} approval task: {}", kind.path(), unavailable.getClass().getSimpleName());
            throw workflowUnavailable();
        }
    }

    private static ApiException refusal(ApprovalKind kind, HttpClientErrorException refused) {
        if (refused.getStatusCode().value() == 403) {
            return new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_NOT_GRANTED",
                    "Workflow Service does not let this caller complete the " + kind.path() + " approval task");
        }
        return notPending(kind);
    }

    private void requireNotApprovedByOther(ApprovalKind kind, UUID orderId, boolean shared) {
        if (shared && approvals.find(orderId, kind.other()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_PENDING_APPROVAL", "The other party has already approved this order");
        }
    }

    private String taskKey(ApprovalKind kind, boolean shared) {
        if (shared) return tasks.eitherApprovalTaskKey();
        return kind == ApprovalKind.EAM ? tasks.eamApprovalTaskKey() : tasks.clientApprovalTaskKey();
    }

    private static void requireSent(PifOrder order) {
        if (order.status() != Status.SENT) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_SENT",
                    "The order is " + order.status() + "; only a sent order can be approved");
        }
    }

    private static ApiException notPending(ApprovalKind kind) {
        return new ApiException(HttpStatus.CONFLICT, "NOT_PENDING_APPROVAL",
                "The order's workflow is not waiting for the " + kind.path() + " approval");
    }

    private static ApiException workflowUnavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "WORKFLOW_UNAVAILABLE", APPROVAL_LOOKUP_UNAVAILABLE);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found");
    }
}
