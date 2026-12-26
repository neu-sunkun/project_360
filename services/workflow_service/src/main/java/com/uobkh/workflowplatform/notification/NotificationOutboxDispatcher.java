package com.uobkh.workflowplatform.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "messaging.enabled", havingValue = "true")
public class NotificationOutboxDispatcher {
    private static final Logger log = LoggerFactory.getLogger(NotificationOutboxDispatcher.class);

    private final NotificationOutboxRepository repository;
    private final ConfirmedNotificationPublisher publisher;
    private final int batchSize;
    private final int maxAttempts;

    public NotificationOutboxDispatcher(
            NotificationOutboxRepository repository,
            ConfirmedNotificationPublisher publisher,
            @Value("${messaging.outbox.batch-size:20}") int batchSize,
            @Value("${messaging.outbox.max-publish-attempts:10}") int maxAttempts) {
        this.repository = repository;
        this.publisher = publisher;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
    }

    @Scheduled(fixedDelayString = "${messaging.outbox.poll-interval-ms:60000}")
    @Transactional
    public void dispatch() {
        for (NotificationOutboxRepository.OutboxMessage message : repository.claim(batchSize, maxAttempts)) {
            try {
                publisher.publish(message);
                repository.markPublished(message.id());
            } catch (RuntimeException exception) {
                repository.markPublishFailed(message, maxAttempts, exception.getMessage());
                log.warn("Notification outbox publish failed for event {}", message.id(), exception);
            }
        }
    }
}
