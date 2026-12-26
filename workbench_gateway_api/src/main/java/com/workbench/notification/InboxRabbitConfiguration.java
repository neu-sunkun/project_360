package com.workbench.notification;

import com.workbench.shared.Env;
import java.nio.file.*;
import java.util.Map;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("'${INBOX_SERVICE_URL:}'.isEmpty() && '${INBOX_RABBITMQ_ENABLED:false}' == 'true'")
public class InboxRabbitConfiguration {
  static final String EXCHANGE = "workbench-inbox";
  static final String COMMAND = "workbench-inbox.notify.v1";

  @Bean
  CachingConnectionFactory inboxConnectionFactory(Env env) throws Exception {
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

}
