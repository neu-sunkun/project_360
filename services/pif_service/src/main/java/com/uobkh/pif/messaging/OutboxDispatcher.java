package com.uobkh.pif.messaging;

import com.uobkh.pif.config.PifProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * Publishes outbox messages with persistent delivery, mandatory routing and a publisher confirm per message. The
 * claim commits before publishing and each message is marked on its own, so no transaction or row lock is held
 * while waiting for the broker. Delivery is at least once; consumers deduplicate on the message id.
 */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="pif.workers.enabled",havingValue="true",matchIfMissing=true)
public class OutboxDispatcher {
    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final Duration LEASE = Duration.ofMinutes(2);

    private final OutboxRepository repository;
    private final RabbitTemplate rabbit;
    private final PifProperties.Messaging settings;
    private final String producerUser;
    private final Clock clock;

    public OutboxDispatcher(OutboxRepository repository, RabbitTemplate rabbit, PifProperties properties,
                            @Value("${spring.rabbitmq.username}") String producerUser, Clock clock) {
        this.repository = repository;
        this.rabbit = rabbit;
        this.settings = properties.messaging();
        this.producerUser = producerUser;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${pif.messaging.outbox-poll-interval-ms:1000}")
    public void dispatch() {
        Instant now = clock.instant();
        for (OutboxRepository.OutboxMessage message :
                repository.claim(settings.outboxBatchSize(), settings.outboxMaxAttempts(), now, now.plus(LEASE))) {
            try {
                publish(message);
                repository.markPublished(message.id(), clock.instant());
            } catch (RuntimeException exception) {
                repository.markFailed(message, settings.outboxMaxAttempts(), exception.getMessage(), clock.instant());
                log.warn("Outbox publish failed for message {} ({})", message.messageId(), message.messageType(),
                        exception);
            }
        }
    }

    private void publish(OutboxRepository.OutboxMessage outbox) {
        Message message = MessageBuilder.withBody(outbox.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(outbox.messageId())
                // The broker rejects a user_id that differs from this connection's user, so consumers can trust it.
                .setUserId(producerUser)
                .setAppId("pif-service")
                .setType(outbox.messageType())
                .build();
        CorrelationData correlation = new CorrelationData(outbox.id().toString());
        rabbit.send(outbox.exchange(), outbox.routingKey(), message, correlation);
        CorrelationData.Confirm confirm;
        try {
            confirm = correlation.getFuture().get(settings.confirmTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the RabbitMQ confirm", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("RabbitMQ did not confirm the message", exception);
        }
        if (!confirm.ack()) {
            throw new IllegalStateException("RabbitMQ refused the message: " + confirm.reason());
        }
        if (correlation.getReturned() != null) {
            throw new IllegalStateException("RabbitMQ could not route the message to " + outbox.exchange() + " / "
                    + outbox.routingKey());
        }
    }
}
