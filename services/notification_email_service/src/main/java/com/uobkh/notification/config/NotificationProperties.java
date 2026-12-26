package com.uobkh.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Service configuration. Every instance runs the HTTP API, the RabbitMQ listener and the delivery dispatcher. */
@ConfigurationProperties("notification")
public record NotificationProperties(
        @DefaultValue Delivery delivery,
        @DefaultValue Messaging messaging
) {
    public enum DeliveryMode { LIVE, ALLOWLIST }

    /** Which provider sends the email: an SMTP relay (Mailpit locally) or the Amazon SES API. */
    public enum Transport { SMTP, SES }

    public record Delivery(
            @DefaultValue("ALLOWLIST") DeliveryMode mode,
            @DefaultValue List<String> allowlist,
            @DefaultValue("no-reply@localhost") String fromAddress,
            @DefaultValue("Notification Service") String fromName,
            @DefaultValue("5") int maxAttempts,
            @DefaultValue("30s") Duration initialBackoff,
            @DefaultValue("30m") Duration maxBackoff,
            @DefaultValue("5m") Duration lease,
            @DefaultValue("20") int batchSize,
            @DefaultValue("SMTP") Transport transport,
            // Optional SES configuration set, for sending events (bounces, complaints) and dedicated IPs.
            String sesConfigurationSet,
            // Optional role to assume before calling SES, when the sending identity lives in another account.
            String sesRoleArn,
            // Optional SQS queue (in this account) that the configuration set's SNS topic delivers SES events to;
            // when set, SesEventPoller records deliveries, bounces and complaints against each delivery.
            String sesEventsQueueUrl
    ) { }

    public record Messaging(
            @DefaultValue("notification") String exchange,
            @DefaultValue("notification.send.v1") String sendQueue,
            @DefaultValue("notification.send.v1") String sendRoutingKey,
            @DefaultValue("notification.dlx") String deadLetterExchange,
            @DefaultValue("notification.send.v1.dlq") String deadLetterQueue,
            // RabbitMQ user -> producer key. Only messages from these users are accepted.
            @DefaultValue Map<String, String> producers
    ) { }
}
