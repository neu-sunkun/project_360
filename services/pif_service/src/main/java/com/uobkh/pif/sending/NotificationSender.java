package com.uobkh.pif.sending;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.messaging.Outbox;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.sending.EmailPlanner.EmailPlan;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns {@link EmailPlanner}'s plans into {@code notification.send.v1} commands for the Notification Service,
 * through the outbox, so they are sent only if the caller's transaction commits. The order's PIF and desk emails
 * use the template versions pinned at Submit, which are the ones the verifier previewed.
 */
@Component
public class NotificationSender {
    private static final String TYPE = "notification.send.v1";

    private final EmailPlanner planner;
    private final Outbox outbox;
    private final PifProperties.Messaging messaging;

    public NotificationSender(EmailPlanner planner, Outbox outbox, PifProperties properties) {
        this.planner = planner;
        this.outbox = outbox;
        this.messaging = properties.messaging();
    }

    /** Returns the number of notification commands queued. */
    public int sendOrder(PifOrder order, String requestId) {
        return sendOrder(order, requestId, planner.orderEmails(order));
    }

    public int sendOrder(PifOrder order, String requestId, List<EmailPlan> plans) {
        Map<String, Integer> pinned = order.templateVersions() == null ? Map.of() : order.templateVersions();
        int sequence = 0;
        for (EmailPlan plan : plans) send(order, requestId, ++sequence, plan, pinned.get(plan.templateKey()));
        return sequence;
    }

    public void sendReturn(PifOrder order, String note, String requestId) {
        send(order, requestId, 1, planner.returnEmail(order, note), null);
    }

    public int sendEamApprovalRequests(PifOrder order, String reference, String requestId) {
        int sequence = 0;
        for (EmailPlan plan : planner.approvalTestEmails(order, reference)) {
            // This dev-only request uses the published template's fixed v1 payload.
            send(order, requestId, ++sequence, plan, 1);
        }
        return sequence;
    }

    private void send(PifOrder order, String requestId, int sequence, EmailPlan plan, Integer version) {
        String notificationId = "pif:" + requestId + ":" + sequence;
        Map<String, Object> template = new LinkedHashMap<>();
        template.put("key", plan.templateKey());
        if (version != null) template.put("version", version);

        Map<String, Object> recipients = new LinkedHashMap<>();
        if (!plan.to().isEmpty()) recipients.put("to", plan.to().stream().map(NotificationSender::address).toList());
        if (!plan.groups().isEmpty()) recipients.put("groups", plan.groups());
        if (!plan.cc().isEmpty()) recipients.put("cc", plan.cc().stream().map(NotificationSender::address).toList());

        Map<String, Object> correlation = new LinkedHashMap<>();
        correlation.put("source", "pif");
        if (order.caseId() != null) correlation.put("caseId", order.caseId().toString());
        if (order.caseNumber() != null) correlation.put("caseNumber", order.caseNumber());
        if (order.processInstanceId() != null) correlation.put("processInstanceId", order.processInstanceId());
        correlation.put("businessKey", order.id().toString());

        Map<String, Object> command = new LinkedHashMap<>();
        command.put("notificationId", notificationId);
        command.put("template", template);
        command.put("recipients", recipients);
        command.put("data", plan.data());
        command.put("correlation", correlation);
        outbox.enqueue(messaging.notificationExchange(), messaging.notificationRoutingKey(), TYPE, notificationId,
                command);
    }

    private static Map<String, Object> address(EmailPlanner.Address address) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("email", address.email());
        if (address.name() != null && !address.name().isBlank()) result.put("name", address.name());
        return result;
    }
}
