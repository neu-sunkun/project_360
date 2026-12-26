package com.uobkh.pif.workflow;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.messaging.Outbox;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.order.PifOrder.Status;
import com.uobkh.pif.order.WorkflowDecisionRepository;
import com.uobkh.pif.sending.NotificationSender;
import com.uobkh.pif.workflow.TaskMessages.TaskRequest;
import com.uobkh.pif.workflow.TaskMessages.TaskResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Does what the PIF workflow asks, in one transaction: the order change, the notification commands and the reply
 * to Workflow Service all commit together or not at all. A redelivered request gets its stored reply again.
 *
 * <p>Only an order this service itself marked SUBMITTED, at the version the workflow names, is sent. If the
 * Verify task was completed some other way (for example from the Cases screen), the reply is NOT_SUBMITTED and the
 * workflow goes back to Verify.
 */
@Service
public class TaskHandler {
    public static final String SEND_ORDER = "pif.send-order";
    public static final String RETURN_ORDER = "pif.return-order";
    public static final String SEND_EAM_APPROVAL_REQUEST = "pif.send-eam-approval-request";
    private static final String RESULT_TYPE = "workflow.task-result.v1";

    private final OrderRepository orders;
    private final OrderAuditRepository audit;
    private final HandledTaskRepository handled;
    private final WorkflowDecisionRepository decisions;
    private final NotificationSender sender;
    private final Outbox outbox;
    private final PifProperties.Messaging messaging;
    private final JsonMapper json;
    private final Clock clock;
    private final com.uobkh.pif.portal.PortalNoticeRepository notices;
    private final boolean approvalsEnabled;

    public TaskHandler(OrderRepository orders, OrderAuditRepository audit, HandledTaskRepository handled,
                       WorkflowDecisionRepository decisions,
                       NotificationSender sender, Outbox outbox, PifProperties properties, JsonMapper json,
                       Clock clock, com.uobkh.pif.portal.PortalNoticeRepository notices,
                       @Value("${pif.test.approvals-enabled:false}") boolean approvalsEnabled) {
        this.orders = orders;
        this.audit = audit;
        this.handled = handled;
        this.decisions = decisions;
        this.sender = sender;
        this.outbox = outbox;
        this.messaging = properties.messaging();
        this.json = json;
        this.clock = clock;
        this.notices = notices;
        this.approvalsEnabled = approvalsEnabled;
    }

    @Transactional
    public TaskResult handle(TaskRequest request) {
        boolean approvalRequest = SEND_EAM_APPROVAL_REQUEST.equals(request.topic());
        Optional<String> previous = approvalRequest ? Optional.empty() : handled.result(request.requestId());
        if (previous.isPresent()) {
            TaskResult result = json.readValue(previous.get(), TaskResult.class);
            reply(result);
            return result;
        }
        UUID orderId;
        PifOrder order;
        int requestedVersion;
        Map<String, Object> variables;
        try {
            orderId = orderId(request);
            UUID id = orderId;
            order = orders.lock(id).orElseThrow(() -> new InvalidTaskException("ORDER_NOT_FOUND",
                    "The requested order does not exist"));
            requestedVersion = version(request);
            if (approvalRequest) validateApprovalRequest(order, request, requestedVersion);
            // Another replica may have handled the request while this one waited for the row lock.
            previous = handled.result(request.requestId());
            if (previous.isPresent()) {
                TaskResult result = json.readValue(previous.get(), TaskResult.class);
                reply(result);
                return result;
            }
            Optional<String> successful = handled.successfulResult(orderId, request.topic(), requestedVersion);
            if (successful.isPresent()) {
                variables = json.readValue(successful.get(), TaskResult.class).variables();
            } else {
                variables = switch (request.topic()) {
                    case SEND_ORDER -> sendOrder(order, request);
                    case RETURN_ORDER -> returnOrder(order, request);
                    case SEND_EAM_APPROVAL_REQUEST -> sendEamApprovalRequests(order, request, requestedVersion);
                    default -> throw new InvalidTaskException("TOPIC_NOT_HANDLED",
                            "The task topic is not handled by pif-service");
                };
            }
        } catch (InvalidTaskException invalid) {
            // Not stored as handled: once the cause is fixed, a retry of the same request is tried again.
            TaskResult failed = TaskResult.failed(request, invalid.code(), invalid.getMessage(), clock.instant());
            reply(failed);
            return failed;
        }
        Instant now = clock.instant();
        TaskResult result = TaskResult.completed(request, variables, now);
        handled.insert(request.requestId(), request.taskId(), request.topic(), orderId, requestedVersion,
                json.writeValueAsString(result), now);
        reply(result);
        return result;
    }

    private Map<String, Object> sendOrder(PifOrder order, TaskRequest request) {
        int version = version(request);
        Instant now = clock.instant();
        boolean submittedAtVersion = order.submittedVersion() != null && order.submittedVersion() == version;
        if (order.status() == Status.SENT && submittedAtVersion) {
            return Map.of("pifSendOutcome", "SENT");
        }
        if (order.status() != Status.SUBMITTED || !submittedAtVersion) {
            audit.record(order.id(), "SEND_REFUSED", "pif-service", Map.of("requestId", request.requestId(),
                    "status", order.status().name(), "requestedVersion", version), now);
            return Map.of("pifSendOutcome", "NOT_SUBMITTED");
        }
        int notifications = decisions.approvedEmails(order.id(), version)
                .map(approved -> sender.sendOrder(order, request.requestId(), approved.plans()))
                .orElseGet(() -> sender.sendOrder(order, request.requestId()));
        orders.markSent(order.id(), now);
        notices.capture(order, now);
        audit.record(order.id(), "SENT", "pif-service", Map.of("requestId", request.requestId(),
                "version", version, "notifications", notifications), now);
        return Map.of("pifSendOutcome", "SENT");
    }

    private void validateApprovalRequest(PifOrder order, TaskRequest request, int version) {
        if (!approvalsEnabled) {
            throw new InvalidTaskException("APPROVAL_TEST_DISABLED", "Dev approval requests are disabled");
        }
        if (order.caseId() == null || !order.caseId().toString().equals(request.caseId())
                || order.processInstanceId() == null || !order.processInstanceId().equals(request.processInstanceId())) {
            throw new InvalidTaskException("CASE_MISMATCH", "The approval request does not match the order's case");
        }
        if (order.status() != Status.SENT || order.submittedVersion() == null || order.submittedVersion() != version) {
            throw new InvalidTaskException("ORDER_NOT_SENT", "The requested order version has not been sent");
        }
        if (!CaseStarter.isEamOrder(order)) {
            throw new InvalidTaskException("ORDER_NOT_EAM", "The order does not qualify for EAM approval");
        }
    }

    private Map<String, Object> sendEamApprovalRequests(PifOrder order, TaskRequest request, int version) {
        int notifications = sender.sendEamApprovalRequests(order, orders.reference(order.id()), request.requestId());
        if (notifications == 0) {
            throw new InvalidTaskException("APPROVAL_TEST_RECIPIENT_REQUIRED", "A dev test recipient is required");
        }
        audit.record(order.id(), "EAM_APPROVAL_REQUESTS_QUEUED", "pif-service",
                Map.of("requestId", request.requestId(), "version", version, "notifications", notifications), clock.instant());
        return Map.of("pifEamApprovalEmailOutcome", "QUEUED");
    }

    private Map<String, Object> returnOrder(PifOrder order, TaskRequest request) {
        if (audit.returnNoticeHandledManually(order.id(), version(request))) {
            return Map.of("pifReturnOutcome", "RETURNED");
        }
        if (order.version() != version(request)) return Map.of("pifReturnOutcome", "NOT_RETURNED");
        Instant now = clock.instant();
        String note = order.returnNote();
        if (order.status() == Status.AWAITING_VERIFICATION) {
            // Returned from the workflow rather than the review API: record it here with the workflow's note.
            Object workflowNote = request.variables().get("pifReturnNote");
            note = workflowNote == null ? "Returned in the workflow" : workflowNote.toString();
            orders.markReturned(order.id(), note, now);
        } else if (order.status() != Status.RETURNED) {
            audit.record(order.id(), "RETURN_REFUSED", "pif-service", Map.of("requestId", request.requestId(),
                    "status", order.status().name()), now);
            return Map.of("pifReturnOutcome", "NOT_RETURNED");
        }
        sender.sendReturn(order, note, request.requestId());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("requestId", request.requestId());
        details.put("note", note);
        audit.record(order.id(), "RETURN_NOTIFIED", "pif-service", details, now);
        return Map.of("pifReturnOutcome", "RETURNED");
    }

    private void reply(TaskResult result) {
        outbox.enqueue(messaging.resultExchange(), messaging.resultRoutingKey(), RESULT_TYPE,
                "pif-task-result:" + result.requestId(), result);
    }

    private static UUID orderId(TaskRequest request) {
        Object value = request.variables().get("pifOrderId");
        try {
            return UUID.fromString(String.valueOf(value));
        } catch (IllegalArgumentException exception) {
            throw new InvalidTaskException("INVALID_REQUEST", "The task has no valid pifOrderId");
        }
    }

    private static int version(TaskRequest request) {
        Object value = request.variables().get("pifOrderVersion");
        try {
            int version = Integer.parseInt(String.valueOf(value));
            if (version < 1) throw new NumberFormatException();
            return version;
        } catch (NumberFormatException exception) {
            throw new InvalidTaskException("INVALID_REQUEST", "The task has no valid pifOrderVersion");
        }
    }

    /** A request that can never succeed: answered FAILED with {@code code}, never retried here. */
    public static class InvalidTaskException extends RuntimeException {
        private final String code;

        public InvalidTaskException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
