package com.uobkh.pif.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Exchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps this service's task topology (its dead-letter exchange, {@code pif.tasks}, the DLQ and both bindings) declared
 * on the broker, not only when a connection opens. RabbitAdmin declares on connect and ignores failures, so if the
 * broker restarts and pif-service reconnects before Workflow Service has re-declared {@code workflow.tasks}, the
 * binding fails once and is never tried again while the connection stays up: Workflow Service's {@code pif.*}
 * publishes then find no queue. This job re-declares the same declarables (idempotent, same arguments) until all of
 * them succeed, backing off from {@code retryMin} to {@code retryMax} while one fails, and every {@code refresh} once
 * healthy, so a binding lost later is restored. It never declares {@code workflow.tasks}, which Workflow Service owns.
 * Safe on every replica.
 */
class TaskTopologyKeeper {
    private static final Logger log = LoggerFactory.getLogger(TaskTopologyKeeper.class);

    private final List<Declarable> declarables;
    private final RabbitAdmin admin;
    private final Clock clock;
    private final Duration retryMin;
    private final Duration retryMax;
    private final Duration refresh;
    private Instant nextAttempt = Instant.MIN;
    private Duration delay;
    private Boolean healthy;

    TaskTopologyKeeper(Declarables topology, ConnectionFactory connections, Clock clock, Duration retryMin,
                       Duration retryMax, Duration refresh) {
        List<Declarable> ordered = new ArrayList<>(topology.getDeclarablesByType(Exchange.class));
        ordered.addAll(topology.getDeclarablesByType(Queue.class));
        ordered.addAll(topology.getDeclarablesByType(Binding.class));
        this.declarables = List.copyOf(ordered);
        // Not a bean, so it does not declare on connect; unlike that admin it reports failures.
        this.admin = new RabbitAdmin(connections);
        this.admin.setIgnoreDeclarationExceptions(false);
        this.clock = clock;
        this.retryMin = retryMin;
        this.retryMax = retryMax;
        this.refresh = refresh;
        this.delay = retryMin;
    }

    @Scheduled(fixedDelayString = "${pif.messaging.topology-tick-ms:5000}", initialDelay = 5_000)
    synchronized void tick() {
        Instant now = clock.instant();
        if (now.isBefore(nextAttempt)) return;
        List<String> failed = new ArrayList<>();
        for (Declarable declarable : declarables) {
            try {
                switch (declarable) {
                    case Exchange exchange -> admin.declareExchange(exchange);
                    case Queue queue -> admin.declareQueue(queue);
                    case Binding binding -> admin.declareBinding(binding);
                    default -> { }
                }
            } catch (RuntimeException failure) {
                failed.add(describe(declarable));
            }
        }
        if (failed.isEmpty()) {
            if (!Boolean.TRUE.equals(healthy)) log.info("Task queue topology declared, including its workflow binding");
            healthy = true;
            delay = retryMin;
            nextAttempt = now.plus(refresh);
        } else {
            log.warn("Could not declare {}; retrying in {} ms (Workflow Service declares its exchange)",
                    String.join(", ", failed), delay.toMillis());
            healthy = false;
            nextAttempt = now.plus(delay);
            Duration doubled = delay.multipliedBy(2);
            delay = doubled.compareTo(retryMax) > 0 ? retryMax : doubled;
        }
    }

    private static String describe(Declarable declarable) {
        return switch (declarable) {
            case Binding b -> "binding " + b.getDestination() + " <- " + b.getExchange() + " (" + b.getRoutingKey() + ")";
            case Queue q -> "queue " + q.getName();
            case Exchange e -> "exchange " + e.getName();
            default -> declarable.toString();
        };
    }
}
