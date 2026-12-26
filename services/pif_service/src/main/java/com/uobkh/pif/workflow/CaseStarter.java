package com.uobkh.pif.workflow;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.intake.EntraSenderCheck;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.sending.EmailPlanner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Creates the workflow case for a stored order, after the order has committed. A failure leaves the order
 * RECEIVED with the error recorded; {@code POST /api/v1/orders/{id}/case} retries it. A timeout is ambiguous (the
 * case may exist), which Case API's own retry contract does not resolve yet.
 */
@Component
public class CaseStarter {
    private static final Logger log = LoggerFactory.getLogger(CaseStarter.class);
    public static final String UNRESOLVED_SENDER_OWNER =
            "Case waits for the sender's TR/EAM ownership to be resolved; no dealer code was returned";

    private final OrderRepository orders;
    private final OrderAuditRepository audit;
    private final WorkflowClients clients;
    private final Clock clock;
    private final EntraSenderCheck verifierDirectory;
    private final EmailPlanner emails;
    private final boolean allowUnresolvedOwner;
    private final String verifierOverride;

    /**
     * {@code allowUnresolvedOwner} is EKS dev testing only ({@code pif.test.allow-unresolved-owner-case}): the case of
     * a mailbox order whose sender has no dealer code opens anyway. The order stays read-only (OrderAccess still needs
     * a real TR); this only lets the workflow be watched. Startup refuses it under uat and prod (DevOnlyTestFlags).
     * {@code verifierOverride} is EKS dev testing only ({@code pif.test.verifier-override}): every case is assigned to
     * that approver instead of the sender. Startup refuses it under uat and prod (DevOnlyTestFlags).
     */
    public CaseStarter(OrderRepository orders, OrderAuditRepository audit, WorkflowClients clients, Clock clock,
                       EntraSenderCheck verifierDirectory, EmailPlanner emails,
                       @Value("${pif.test.allow-unresolved-owner-case:false}") boolean allowUnresolvedOwner,
                       @Value("${pif.test.verifier-override:}") String verifierOverride) {
        this.orders = orders;
        this.audit = audit;
        this.clients = clients;
        this.clock = clock;
        this.verifierDirectory = verifierDirectory;
        this.emails = emails;
        this.allowUnresolvedOwner = allowUnresolvedOwner;
        this.verifierOverride = verifierOverride == null ? "" : verifierOverride.strip();
    }

    /**
     * Opens the case for a mailbox order through Case API's generic external command (service JWT, audience case-api,
     * scope case.create.service). Idempotent on the order id, so a retry after a lost response or a crash attaches
     * the same case. A failure is recorded on the order and retried by {@code MailboxOrders}' sweep.
     */
    public PifOrder startFromMailbox(UUID orderId) {
        PifOrder order = orders.find(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        if (order.processInstanceId() != null) return order;
        if (!allowUnresolvedOwner && (order.trCode() == null || order.trCode().isBlank())) {
            // The sender passed Entra, but no Mastersearch dealer mapping was available. A workflow case needs a
            // legitimate owner; do not send null or a client dealer code downstream. Review APIs expose caseError,
            // while OrderAccess continues to deny edit/Submit authorization until a real owner is known.
            orders.recordCaseError(orderId, UNRESOLVED_SENDER_OWNER, clock.instant());
            return orders.find(orderId).orElseThrow();
        }
        try {
            WorkflowClients.StartedCase started = clients.createIntakeCase(orderId, order.trEmail(), order.trCode(),
                    payload(order), "");
            orders.attachCase(orderId, started.caseId(), started.caseNumber(), started.processInstanceId(),
                    started.processInstanceId() == null ? "Workflow did not start: " + started.startError() : null,
                    clock.instant());
            audit.record(orderId, "CASE_CREATED", "pif-service", details(started), clock.instant());
        } catch (RestClientException | IllegalStateException | ServiceTokens.ServiceUnavailable | Directory.Unavailable exception) {
            log.warn("Could not open the case for mailbox order {}: {}", orderId, exception.getClass().getSimpleName());
            orders.recordCaseError(orderId, "Case could not be created: " + exception.getMessage(), clock.instant());
        }
        return orders.find(orderId).orElseThrow();
    }

    public PifOrder start(UUID orderId) {
        PifOrder order = orders.find(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        if (order.processInstanceId() != null) return order;
        try {
            // The external-reference command is the only normal path. A response lost after workflow start is
            // reconciled by the same command and never retried through the operator-only recovery endpoint.
            WorkflowClients.StartedCase started = clients.createCase(payload(order), order.trEmail());
            orders.attachCase(orderId, started.caseId(), started.caseNumber(), started.processInstanceId(),
                    started.processInstanceId() == null ? "Workflow did not start: " + started.startError() : null,
                    clock.instant());
            audit.record(orderId, "CASE_CREATED", "pif-service", details(started), clock.instant());
        } catch (RestClientException | IllegalStateException | Directory.Unavailable exception) {
            log.warn("Could not create the workflow case for order {}", orderId, exception);
            orders.recordCaseError(orderId, "Case could not be created: " + exception.getMessage(), clock.instant());
        }
        return orders.find(orderId).orElseThrow();
    }

    private Map<String, Object> payload(PifOrder order) {
        // Becomes the process variables. Only references and routing data: the order itself stays here.
        // Each key must be in the request type's payloadFields in Case Configuration, or Case API answers 400.
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("pifOrderId", order.id().toString());
        // The approver is the sender, who passed the intake sender checks (Entra existence included) before the order
        // existed. EKS dev testing may assign every case to one tester instead; trEmail keeps the real sender.
        payload.put("verifier", verifierDirectory.workflowVerifier(verifierOverride.isEmpty() ? order.trEmail() : verifierOverride));
        payload.put("trCode", order.trCode());
        payload.put("trName", order.trName());
        payload.put("trEmail", order.trEmail());
        var recipient = emails.senderRecipient(order);
        payload.put("pifNotificationTo", recipient.email());
        String recipientName = recipient.name();
        payload.put("pifNotificationRecipientName",
                recipientName == null || recipientName.isBlank() ? order.trEmail() : recipientName);
        // The workflow routes the whole order. Only confirmed EAM accounts may take the EAM branch.
        payload.put("isEAM", isEamOrder(order));
        return payload;
    }

    static boolean isEamOrder(PifOrder order) {
        return !order.clients().isEmpty() && order.clients().stream().allMatch(CaseStarter::isEamClient);
    }

    private static boolean isEamClient(PifOrder.Client client) {
        return client.ownership() == PifOrder.Ownership.EAM
                || (client.ownership() == PifOrder.Ownership.OWN_TR
                    && Directory.Kind.of(client.trCode()) == Directory.Kind.EAM);
    }

    private static Map<String, Object> details(WorkflowClients.StartedCase started) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("caseId", started.caseId());
        details.put("caseNumber", started.caseNumber());
        if (started.processInstanceId() != null) details.put("processInstanceId", started.processInstanceId());
        if (started.startError() != null) details.put("startError", started.startError());
        return details;
    }
}
