package com.uobkh.notification.delivery;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One SES event, per recipient, as published by a configuration set to SNS and delivered to SQS. The body is the
 * event JSON itself when the subscription uses raw message delivery, or an SNS notification envelope wrapping it
 * otherwise; both are read.
 *
 * <p>{@code key} is the same in every copy of the event that SNS or SQS delivers: the bounce or complaint
 * {@code feedbackId} where SES gives one, else the message ID, event type, recipient and the event's own timestamp.
 *
 * @param messageId the SES message ID, as SendEmail returned it ({@code provider_message_id})
 * @param recipient the address the event is about; null for a reject, which covers the whole message
 */
public record SesEvent(String key, Type type, String messageId, String recipient, String detail, Instant occurredAt) {
    private static final int MAX_DETAIL = 1000;

    /** The events delivery tracking uses; any other type (Send, Open, Click…) is ignored. */
    public enum Type { DELIVERY, BOUNCE, COMPLAINT, DELIVERY_DELAY, REJECT }

    /** Why a body could not be read; such a message is left on the queue, and so ends in its dead-letter queue. */
    public static class MalformedEventException extends RuntimeException {
        MalformedEventException(String message) {
            super(message);
        }
    }

    /** The events in one SQS message body: none for an event type delivery tracking does not use. */
    public static List<SesEvent> parse(String body, JsonMapper json) {
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (JacksonException invalid) {
            throw new MalformedEventException("The message body is not JSON");
        }
        // Without raw message delivery, SNS wraps the event as a string in its own JSON envelope.
        if (root != null && "Notification".equals(root.path("Type").asString(null)) && root.path("Message").isString()) {
            try {
                root = json.readTree(root.path("Message").asString());
            } catch (JacksonException invalid) {
                throw new MalformedEventException("The SNS message is not JSON");
            }
        }
        if (root == null || !root.isObject()) throw new MalformedEventException("The event is not a JSON object");
        // Configuration sets publish eventType; an identity's own SNS feedback uses notificationType.
        String typeName = text(root, "eventType");
        if (typeName == null) typeName = text(root, "notificationType");
        String messageId = text(root.path("mail"), "messageId");
        if (typeName == null || messageId == null) {
            throw new MalformedEventException("The event has no eventType or mail.messageId");
        }
        return switch (typeName) {
            case "Delivery" -> perRecipient(Type.DELIVERY, messageId, root.path("delivery"), "recipients", null,
                    delivery -> truncate(text(delivery, "smtpResponse")));
            case "Bounce" -> {
                JsonNode bounce = root.path("bounce");
                String kind = text(bounce, "bounceType") + " / " + text(bounce, "bounceSubType");
                yield perRecipient(Type.BOUNCE, messageId, bounce, "bouncedRecipients", text(bounce, "feedbackId"),
                        recipient -> truncate(kind + diagnostic(recipient)));
            }
            case "Complaint" -> {
                JsonNode complaint = root.path("complaint");
                String kind = text(complaint, "complaintFeedbackType");
                yield perRecipient(Type.COMPLAINT, messageId, complaint, "complainedRecipients",
                        text(complaint, "feedbackId"), recipient -> kind == null ? "Marked as spam" : kind);
            }
            case "DeliveryDelay" -> {
                JsonNode delay = root.path("deliveryDelay");
                String kind = text(delay, "delayType");
                yield perRecipient(Type.DELIVERY_DELAY, messageId, delay, "delayedRecipients", null,
                        recipient -> truncate(kind + diagnostic(recipient)));
            }
            case "Reject" -> List.of(new SesEvent(messageId + "|REJECT", Type.REJECT, messageId, null,
                    truncate("Rejected by SES: " + text(root.path("reject"), "reason")),
                    timestamp(root.path("mail"), messageId)));
            default -> List.of();
        };
    }

    private interface Detail {
        String of(JsonNode node);
    }

    /**
     * One event per listed recipient. Delivery lists plain addresses; the others list objects with
     * {@code emailAddress}, whose own fields (such as a bounce's diagnosticCode) feed the detail.
     */
    private static List<SesEvent> perRecipient(Type type, String messageId, JsonNode section, String listName,
                                               String feedbackId, Detail detail) {
        Instant occurredAt = timestamp(section, messageId);
        List<SesEvent> events = new ArrayList<>();
        for (JsonNode entry : section.path(listName)) {
            String address = entry.isString() ? entry.asString() : text(entry, "emailAddress");
            if (address == null || address.isBlank()) continue;
            String recipient = address.strip().toLowerCase(Locale.ROOT);
            String identity = feedbackId != null ? feedbackId : messageId + "|" + occurredAt;
            events.add(new SesEvent(identity + "|" + type + "|" + recipient, type, messageId, recipient,
                    detail.of(type == Type.DELIVERY ? section : entry), occurredAt));
        }
        if (events.isEmpty()) throw new MalformedEventException("The " + type + " event lists no recipients");
        return events;
    }

    private static Instant timestamp(JsonNode section, String messageId) {
        String value = text(section, "timestamp");
        if (value == null) throw new MalformedEventException("The event for " + messageId + " has no timestamp");
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException invalid) {
            throw new MalformedEventException("The event for " + messageId + " has an unreadable timestamp");
        }
    }

    private static String diagnostic(JsonNode recipient) {
        String code = text(recipient, "diagnosticCode");
        return code == null ? "" : ": " + code;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || !value.isString() || value.asString().isBlank() ? null : value.asString().strip();
    }

    private static String truncate(String value) {
        if (value == null) return null;
        return value.length() <= MAX_DETAIL ? value : value.substring(0, MAX_DETAIL);
    }
}
