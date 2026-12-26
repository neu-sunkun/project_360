package com.uobkh.workflowplatform.externaltask;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Publishes external_task_outbox rows to workflow.tasks, routing key = topic, persistent, mandatory and confirmed one
 * by one. The claim commits before publishing and each row is marked on its own, so no transaction is held while
 * waiting for the broker. Delivery is at least once; workers deduplicate on requestId.
 */
@Component
@ConditionalOnExpression(ExternalTaskMessaging.ENABLED)
public class ExternalTaskDispatcher {
    private static final Logger log = LoggerFactory.getLogger(ExternalTaskDispatcher.class);

    private final ExternalTaskOutboxRepository repository;
    private final RabbitTemplate rabbitTemplate;
    private final String exchange;
    private final String producerUser;
    private final long confirmTimeoutSeconds;
    private final int batchSize;
    private final int maxAttempts;

    public ExternalTaskDispatcher(
            ExternalTaskOutboxRepository repository,
            RabbitTemplate rabbitTemplate,
            @Value("${external-tasks.request-exchange:workflow.tasks}") String exchange,
            @Value("${spring.rabbitmq.username:workflow-service}") String producerUser,
            @Value("${messaging.outbox.confirm-timeout-seconds:10}") long confirmTimeoutSeconds,
            @Value("${external-tasks.batch-size:20}") int batchSize,
            @Value("${external-tasks.max-publish-attempts:10}") int maxAttempts) {
        this.repository = repository;
        this.rabbitTemplate = rabbitTemplate;
        this.exchange = exchange;
        this.producerUser = producerUser;
        this.confirmTimeoutSeconds = confirmTimeoutSeconds;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
    }

    @Scheduled(fixedDelayString = "${external-tasks.poll-interval-ms:1000}")
    public void dispatch() {
        for (ExternalTaskOutboxRepository.OutboxMessage message : repository.claim(batchSize, maxAttempts)) {
            try {
                publish(message);
                repository.markPublished(message.id());
            } catch (RuntimeException exception) {
                repository.markPublishFailed(message, maxAttempts, exception.getMessage());
                log.warn("External task request {} ({}) could not be published", message.id(), message.topic(), exception);
            }
        }
    }

    void publish(ExternalTaskOutboxRepository.OutboxMessage outbox) {
        Message message = MessageBuilder.withBody(outbox.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(outbox.id().toString())
                // The broker rejects a user_id other than this connection's, so workers can trust it.
                .setUserId(producerUser)
                .setAppId("workflow-service")
                .setType(ExternalTaskMessages.REQUEST_TYPE)
                .build();
        CorrelationData correlation = new CorrelationData(outbox.id().toString());
        rabbitTemplate.send(exchange, outbox.topic(), message, correlation);
        CorrelationData.Confirm confirm;
        try {
            confirm = correlation.getFuture().get(confirmTimeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the RabbitMQ confirm", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("RabbitMQ did not confirm the external task request", exception);
        }
        if (!confirm.ack()) throw new IllegalStateException("RabbitMQ refused the request: " + confirm.reason());
        // Unroutable: no worker queue is bound for this topic yet. Retried with backoff until one is.
        if (correlation.getReturned() != null) {
            throw new IllegalStateException("No queue is bound to " + exchange + " for topic " + outbox.topic());
        }
    }
}
