package com.uobkh.notification.intake;

import com.uobkh.notification.common.Channel;
import com.uobkh.notification.common.Keys;
import com.uobkh.notification.recipient.RecipientDtos.Recipient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Contract {@code notification.send.v1}; see {@code contracts/notification.send.v1.schema.json}. */
public final class NotificationDtos {
    private NotificationDtos() { }

    public enum IntakeChannel { HTTP, AMQP }

    public record NotificationCommand(
            @NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9:._-]*$") String notificationId,
            @NotNull @Valid TemplateRef template,
            @NotNull @Valid Recipients recipients,
            Map<String, Object> data,
            @NotNull @Valid Correlation correlation
    ) {
        public NotificationCommand {
            data = data == null ? Map.of() : data;
        }
    }

    public record TemplateRef(
            @NotBlank @Pattern(regexp = Keys.PATTERN) String key,
            @Positive Integer version
    ) { }

    /**
     * Each resolved {@code to} or group address receives its own email, never exposed to the other primary
     * recipients. {@code cc} and {@code bcc} are copied on every one of those emails.
     */
    public record Recipients(
            @Size(max = 500) List<@Valid Recipient> to,
            @Size(max = 20) List<@NotBlank @Pattern(regexp = Keys.PATTERN) String> groups,
            @Size(max = 50) List<@Valid Recipient> cc,
            @Size(max = 50) List<@Valid Recipient> bcc
    ) {
        public Recipients {
            to = to == null ? List.of() : to;
            groups = groups == null ? List.of() : groups;
            cc = cc == null ? List.of() : cc;
            bcc = bcc == null ? List.of() : bcc;
        }

        public Recipients(List<Recipient> to, List<String> groups) {
            this(to, groups, List.of(), List.of());
        }
    }

    public record Correlation(
            @NotBlank @Size(max = 100) String source,
            @Size(max = 200) String caseId,
            @Size(max = 200) String caseNumber,
            @Size(max = 200) String processInstanceId,
            @Size(max = 200) String activityId,
            @Size(max = 200) String businessKey,
            @Size(max = 200) String traceId
    ) { }

    public record NotificationResponse(
            String notificationId,
            NotificationStatus status,
            String templateKey,
            int templateVersion,
            IntakeChannel intakeChannel,
            Map<String, Object> correlation,
            String createdBy,
            Instant createdAt,
            List<DeliveryResponse> deliveries
    ) { }

    public record DeliveryResponse(
            long id,
            String notificationId,
            Channel channel,
            String address,
            String name,
            String recipientSource,
            String status,
            int attempts,
            String subject,
            Instant nextAttemptAt,
            String lastError,
            Instant sentAt,
            Instant updatedAt,
            // What SES reported after accepting the email, for the primary recipient: DELAYED, DELIVERED, BOUNCED,
            // REJECTED or COMPLAINED; null until an event arrives (or when SES events are not tracked).
            String outcome,
            String outcomeDetail,
            Instant outcomeAt,
            List<CopyResponse> copies
    ) {
        DeliveryResponse withCopies(List<CopyResponse> copies) {
            return new DeliveryResponse(id, notificationId, channel, address, name, recipientSource, status, attempts,
                    subject, nextAttemptAt, lastError, sentAt, updatedAt, outcome, outcomeDetail, outcomeAt, copies);
        }
    }

    /** A CC or BCC copy of one delivery: {@code PENDING}, {@code SENT}, {@code SUPPRESSED} or {@code REJECTED}. */
    public record CopyResponse(String kind, String address, String name, String status) { }

    public record DeliveryPageResponse(List<DeliveryResponse> items, int page, int size, long totalElements) { }

    /** {@code created} is false when an identical command with the same notificationId was already accepted. */
    public record AcceptResult(NotificationResponse notification, boolean created) { }
}
