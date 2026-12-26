package com.uobkh.workflowplatform.notification;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name = "messaging.enabled", havingValue = "true")
public class ConfirmedNotificationPublisher {
    private final RabbitTemplate rabbitTemplate;
    private final long confirmTimeoutSeconds;
    private final String exchange;
    private final String routingKey;
    private final String producerUser;

    public ConfirmedNotificationPublisher(
            RabbitTemplate rabbitTemplate,
            @Value("${messaging.outbox.confirm-timeout-seconds:10}") long confirmTimeoutSeconds,
            @Value("${notification-service.messaging.exchange:notification}") String exchange,
            @Value("${notification-service.messaging.routing-key:notification.send.v1}") String routingKey,
            @Value("${notification-service.messaging.producer-user:workflow-service}") String producerUser) {
        this.rabbitTemplate = rabbitTemplate;
        this.rabbitTemplate.setMandatory(true);
        this.confirmTimeoutSeconds = confirmTimeoutSeconds;
        this.exchange = exchange;
        this.routingKey = routingKey;
        this.producerUser = producerUser;
    }

    public void publish(NotificationOutboxRepository.OutboxMessage outbox) {
        Message message = MessageBuilder.withBody(outbox.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId("workflow:" + outbox.id())
                .setUserId(producerUser)
                .setAppId("workflow-service")
                .setType(outbox.eventType())
                .build();
        CorrelationData correlation = new CorrelationData(outbox.id().toString());
        rabbitTemplate.send(exchange, routingKey, message, correlation);
        try {
            CorrelationData.Confirm confirm = correlation.getFuture()
                    .get(confirmTimeoutSeconds, TimeUnit.SECONDS);
            if (!confirm.ack()) {
                throw new IllegalStateException("RabbitMQ negatively acknowledged the message: " + confirm.reason());
            }
            if (correlation.getReturned() != null) {
                throw new IllegalStateException("RabbitMQ returned the unroutable notification message");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for RabbitMQ confirmation", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("RabbitMQ publication was not confirmed", exception);
        }
    }
}
