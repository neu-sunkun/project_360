package com.uobkh.pif.messaging;

import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;

/**
 * Records a message to publish in the caller's transaction. It reaches RabbitMQ only after that transaction
 * commits, and never if it rolls back.
 */
@Service
public class Outbox {
    private final OutboxRepository repository;
    private final JsonMapper json;
    private final Clock clock;

    public Outbox(OutboxRepository repository, JsonMapper json, Clock clock) {
        this.repository = repository;
        this.json = json;
        this.clock = clock;
    }

    public void enqueue(String exchange, String routingKey, String messageType, String messageId, Object payload) {
        repository.add(UUID.randomUUID(), exchange, routingKey, messageType, messageId,
                json.writeValueAsString(payload), clock.instant());
    }
}
