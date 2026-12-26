package com.uobkh.notification.messaging;

import com.uobkh.notification.config.NotificationProperties;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Durable exchange and quorum queue for {@code notification.send.v1}. A rejected message is dead-lettered to
 * {@code notification.send.v1.dlq}, retained for broker-level operational inspection. No application replay API is exposed.
 */
@Configuration
public class RabbitTopology {
    @Bean
    Declarables notificationTopology(NotificationProperties properties) {
        NotificationProperties.Messaging messaging = properties.messaging();
        DirectExchange exchange = ExchangeBuilder.directExchange(messaging.exchange()).durable(true).build();
        DirectExchange deadLetterExchange = ExchangeBuilder.directExchange(messaging.deadLetterExchange()).durable(true).build();
        Queue sendQueue = QueueBuilder.durable(messaging.sendQueue()).quorum()
                .deadLetterExchange(messaging.deadLetterExchange())
                .deadLetterRoutingKey(messaging.deadLetterQueue())
                .build();
        Queue deadLetterQueue = QueueBuilder.durable(messaging.deadLetterQueue()).quorum().build();
        return new Declarables(exchange, deadLetterExchange, sendQueue, deadLetterQueue,
                BindingBuilder.bind(sendQueue).to(exchange).with(messaging.sendRoutingKey()),
                BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(messaging.deadLetterQueue()));
    }
}
