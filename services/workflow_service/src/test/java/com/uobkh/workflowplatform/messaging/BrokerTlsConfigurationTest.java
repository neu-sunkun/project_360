package com.uobkh.workflowplatform.messaging;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.boot.amqp.autoconfigure.RabbitAutoConfiguration;
import org.springframework.boot.amqp.autoconfigure.RabbitProperties;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import javax.net.ssl.SSLSocket;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Loads the shipped YAML and Boot's real client configuration without connecting to an external broker. */
class BrokerTlsConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(RabbitAutoConfiguration.class));

    @Test
    void existingDevDefaultsKeepThePlaintextPrimaryClient() {
        context.run(application -> {
            assertThat(application).hasNotFailed();
            var client = application.getBean(CachingConnectionFactory.class).getRabbitConnectionFactory();
            assertThat(client.isSSL()).isFalse();
            assertThat(client.getHost()).isEqualTo("localhost");
            assertThat(client.getPort()).isEqualTo(5672);
            assertThat(client.getVirtualHost()).isEqualTo("/");
        });
    }

    @Test
    void tlsEnvironmentSwitchConfiguresVerifiedTlsOnTheActualClient() {
        context.withPropertyValues("RABBITMQ_TLS=true", "RABBITMQ_HOST=broker.example.com",
                "RABBITMQ_PORT=5671", "RABBITMQ_VHOST=workflow-test").run(application -> {
            assertThat(application).hasNotFailed();
            var factory = application.getBean(CachingConnectionFactory.class);
            var client = factory.getRabbitConnectionFactory();
            assertThat(client.getHost()).isEqualTo("broker.example.com");
            assertThat(client.getPort()).isEqualTo(5671);
            assertThat(client.getVirtualHost()).isEqualTo("workflow-test");
            assertVerifiedTls(factory, application.getBean(RabbitProperties.class));
        });
    }

    @Test
    void nativeAmqpsAddressEnablesVerifiedTlsEvenWhenTheLocalSwitchIsFalse() {
        context.withInitializer(application -> application.getEnvironment().getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("fixture-env", Map.of("SPRING_RABBITMQ_ADDRESSES",
                        "amqps://broker.example.com:5671"))))
                .withPropertyValues("RABBITMQ_TLS=false").run(application -> {
            assertThat(application).hasNotFailed();
            var properties = application.getBean(RabbitProperties.class);
            assertThat(properties.determineHost()).isEqualTo("broker.example.com");
            assertThat(properties.determinePort()).isEqualTo(5671);
            assertVerifiedTls(application.getBean(CachingConnectionFactory.class), properties);
        });
    }

    @Test
    void nativeAmqpSchemeTakesPrecedenceOverTheTlsFlag() {
        context.withInitializer(application -> application.getEnvironment().getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("fixture-env", Map.of("SPRING_RABBITMQ_ADDRESSES",
                        "amqp://broker.example.com:5672"))))
                .withPropertyValues("RABBITMQ_TLS=true").run(application -> {
            assertThat(application).hasNotFailed();
            assertThat(application.getBean(CachingConnectionFactory.class).getRabbitConnectionFactory().isSSL()).isFalse();
        });
    }

    private static void assertVerifiedTls(CachingConnectionFactory factory, RabbitProperties properties) throws Exception {
        var client = factory.getRabbitConnectionFactory();
        assertThat(client.isSSL()).isTrue();
        assertThat(properties.getSsl().isValidateServerCertificate()).isTrue();
        assertThat(properties.getSsl().isVerifyHostname()).isTrue();
        try (var socket = (SSLSocket) client.getSocketFactory().createSocket()) {
            client.getSocketConfigurator().configure(socket);
            assertThat(socket.getSSLParameters().getEndpointIdentificationAlgorithm()).isEqualTo("HTTPS");
        }
    }
}
