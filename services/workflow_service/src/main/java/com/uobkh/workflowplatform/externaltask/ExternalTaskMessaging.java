package com.uobkh.workflowplatform.externaltask;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ topology for external tasks, on the notification broker (spring.rabbitmq), when both messaging.enabled and
 * external-tasks.enabled are true. Workflow Service owns both exchanges: workers bind their own queues to
 * workflow.tasks by topic prefix (pif-service: pif.#) and publish results to workflow.task-results.
 *
 * <p>Declaration errors (a broker user without the workflow.* permissions yet) are logged instead of failing the
 * connection, which the email outbox shares: a missing permission must never stop notifications.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression(ExternalTaskMessaging.ENABLED)
class ExternalTaskMessaging {
    static final String ENABLED = "'${messaging.enabled:false}' == 'true' and '${external-tasks.enabled:false}' == 'true'";

    @Bean
    Declarables externalTaskTopology(
            @Value("${external-tasks.request-exchange:workflow.tasks}") String requestExchange,
            @Value("${external-tasks.result-exchange:workflow.task-results}") String resultExchange,
            @Value("${external-tasks.result-routing-key:workflow.task-result.v1}") String resultRoutingKey,
            @Value("${external-tasks.result-queue:workflow.task-results.v1}") String resultQueue,
            @Value("${external-tasks.dead-letter-exchange:workflow.task-results.dlx}") String deadLetterExchange,
            @Value("${external-tasks.dead-letter-queue:workflow.task-results.v1.dlq}") String deadLetterQueue) {
        Queue results = QueueBuilder.durable(resultQueue).quorum()
                .deadLetterExchange(deadLetterExchange).deadLetterRoutingKey(deadLetterQueue).build();
        Queue deadLetters = QueueBuilder.durable(deadLetterQueue).quorum().build();
        return new Declarables(
                new TopicExchange(requestExchange, true, false),
                new DirectExchange(resultExchange, true, false),
                new DirectExchange(deadLetterExchange, true, false),
                results, deadLetters,
                new Binding(resultQueue, Binding.DestinationType.QUEUE, resultExchange, resultRoutingKey, null),
                new Binding(deadLetterQueue, Binding.DestinationType.QUEUE, deadLetterExchange, deadLetterQueue, null));
    }

    @Bean
    RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setIgnoreDeclarationExceptions(true);
        return admin;
    }
}
