package com.uobkh.pif.messaging;

import com.uobkh.pif.config.PifProperties;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

/**
 * This service's own queue for workflow task requests, with a dead-letter queue. The {@code workflow.tasks}
 * exchange belongs to Workflow Service: this service only binds to it, so the binding fails until Workflow Service has
 * declared the exchange. {@link TaskTopologyKeeper} keeps re-declaring it (with backoff, then periodically), so the
 * start order does not matter and a broker restart under a live connection heals itself.
 */
@Configuration
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="pif.workers.enabled",havingValue="true",matchIfMissing=true)
class RabbitTopology {
    @Bean
    Declarables pifTaskTopology(PifProperties properties) {
        PifProperties.Messaging messaging = properties.messaging();
        DirectExchange deadLetterExchange =
                ExchangeBuilder.directExchange(messaging.deadLetterExchange()).durable(true).build();
        Queue taskQueue = QueueBuilder.durable(messaging.taskQueue()).quorum()
                .withArgument("x-delivery-limit", 5)
                .deadLetterExchange(messaging.deadLetterExchange())
                .deadLetterRoutingKey(messaging.deadLetterQueue())
                .build();
        Queue deadLetterQueue = QueueBuilder.durable(messaging.deadLetterQueue()).quorum().build();
        return new Declarables(deadLetterExchange, taskQueue, deadLetterQueue,
                new Binding(messaging.taskQueue(), Binding.DestinationType.QUEUE, messaging.taskExchange(),
                        messaging.taskBinding(), null),
                new Binding(messaging.deadLetterQueue(), Binding.DestinationType.QUEUE,
                        messaging.deadLetterExchange(), messaging.deadLetterQueue(), null));
    }

    /** Re-declares the topology above until it all succeeds, and periodically after (see {@link TaskTopologyKeeper}). */
    @Bean
    TaskTopologyKeeper taskTopologyKeeper(Declarables pifTaskTopology, ConnectionFactory connectionFactory, Clock clock,
                                          @Value("${pif.messaging.topology-retry-min-ms:5000}") long retryMinMs,
                                          @Value("${pif.messaging.topology-retry-max-ms:60000}") long retryMaxMs,
                                          @Value("${pif.messaging.topology-refresh-ms:60000}") long refreshMs) {
        return new TaskTopologyKeeper(pifTaskTopology, connectionFactory, clock, Duration.ofMillis(retryMinMs),
                Duration.ofMillis(retryMaxMs), Duration.ofMillis(refreshMs));
    }

    /** Declaration errors (the binding above, before Workflow Service exists) are logged instead of stopping startup. */
    @Bean
    RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setIgnoreDeclarationExceptions(true);
        return admin;
    }
}
