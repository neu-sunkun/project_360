package com.workbench.inbox;


import java.nio.file.*;
import java.util.Map;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.context.annotation.*;

@Configuration
@EnableRabbit

public class BrokerConfiguration {
  static final String EXCHANGE = "workbench-inbox";
  static final String COMMAND = "workbench-inbox.notify.v1";

  @Bean
  CachingConnectionFactory inboxConnectionFactory(Settings env) throws Exception {
    String username = env.get("INBOX_RABBITMQ_USERNAME");
    if (!username.matches("[a-z][a-z0-9-]{0,63}"))
      throw new IllegalStateException("An inbox RabbitMQ service user is required");
    if (username.equals(env.get("INBOX_RABBITMQ_WORKFLOW_USER")))
      throw new IllegalStateException("Inbox gateway and Workflow require distinct broker users");
    String password = Files.readString(Path.of(env.get("INBOX_RABBITMQ_PASSWORD_FILE"))).trim();
    if (password.isBlank()) throw new IllegalStateException("An inbox RabbitMQ password file is required");
    var client = new com.rabbitmq.client.ConnectionFactory();
    client.setHost(env.get("INBOX_RABBITMQ_HOST", "localhost"));
    client.setPort(env.number("INBOX_RABBITMQ_PORT", env.flag("INBOX_RABBITMQ_TLS") ? 5671 : 5672));
    client.setVirtualHost(env.get("INBOX_RABBITMQ_VHOST", "/"));
    client.setUsername(username);
    client.setPassword(password);
    client.setConnectionTimeout(5000);
    client.setRequestedHeartbeat(30);
    // Spring owns recovery and listener redeclaration.
    client.setAutomaticRecoveryEnabled(false);
    if (env.flag("INBOX_RABBITMQ_TLS")) {
      client.useSslProtocol(javax.net.ssl.SSLContext.getDefault());
      client.enableHostnameVerification();
    }
    var connection = new CachingConnectionFactory(client);
    connection.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
    connection.setPublisherReturns(true);
    return connection;
  }

  @Bean
  RabbitTemplate inboxRabbitTemplate(CachingConnectionFactory inboxConnectionFactory) {
    var template = new RabbitTemplate(inboxConnectionFactory);
    template.setMandatory(true);
    return template;
  }

  @Bean
  Declarables inboxTopology() {
    return new Declarables(
        new DirectExchange(EXCHANGE, true, false),
        new DirectExchange(EXCHANGE + ".dlx", true, false),
        new Queue(COMMAND, true, false, false, Map.of(
            "x-dead-letter-exchange", EXCHANGE + ".dlx", "x-dead-letter-routing-key", COMMAND)),
        new Queue(COMMAND + ".dlq", true),
        new Binding(COMMAND, Binding.DestinationType.QUEUE, EXCHANGE, COMMAND, null),
        new Binding(COMMAND + ".dlq", Binding.DestinationType.QUEUE, EXCHANGE + ".dlx", COMMAND, null));
  }

  @Bean
  RabbitAdmin inboxRabbitAdmin(CachingConnectionFactory inboxConnectionFactory) {
    return new RabbitAdmin(inboxConnectionFactory);
  }

  @Bean
  SimpleRabbitListenerContainerFactory inboxListenerFactory(
      CachingConnectionFactory inboxConnectionFactory) {
    var factory = new SimpleRabbitListenerContainerFactory();
    factory.setConnectionFactory(inboxConnectionFactory);
    factory.setConcurrentConsumers(1);
    factory.setMaxConcurrentConsumers(4);
    factory.setPrefetchCount(10);
    factory.setDefaultRequeueRejected(false);
    factory.setMissingQueuesFatal(false);
    // Spring AMQP 4 counts retries after the initial attempt: two retries = three attempts.
    factory.setAdviceChain(RetryInterceptorBuilder.stateless().maxRetries(2)
        .backOffOptions(1000, 2, 2000)
        .recoverer((message, cause) -> {
          // Do not log message bodies, recipient data or downstream exception details.
          throw new AmqpRejectAndDontRequeueException("Inbox command rejected after bounded retry");
        }).build());
    factory.setErrorHandler(error -> {
      org.slf4j.LoggerFactory.getLogger(BrokerConfiguration.class)
          .warn("Inbox command rejected; inspect the broker dead-letter queue through operations");
      throw new AmqpRejectAndDontRequeueException("Inbox command rejected");
    });
    return factory;
  }
}
