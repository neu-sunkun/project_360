package com.uobkh.pif.messaging;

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

/** Loads the shipped YAML into Boot's real Rabbit client without opening a broker connection. */
class RabbitTlsConfigurationTest {
    private final ApplicationContextRunner contexts = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(RabbitAutoConfiguration.class));

    @Test
    void localDefaultsKeepTheExistingPlainConnection() {
        contexts.run(context -> {
            assertThat(context).hasNotFailed();
            var client = context.getBean(CachingConnectionFactory.class).getRabbitConnectionFactory();
            assertThat(client.isSSL()).isFalse();
            assertThat(client.getHost()).isEqualTo("localhost");
            assertThat(client.getPort()).isEqualTo(5672);
            assertThat(client.getVirtualHost()).isEqualTo("/");
        });
    }

    @Test
    void tlsEnvironmentSettingsReachTheClientWithCertificateAndHostnameChecks() {
        contexts.withPropertyValues("RABBITMQ_TLS=true", "RABBITMQ_HOST=broker.example.com",
                "RABBITMQ_PORT=5671", "RABBITMQ_VHOST=pif-fixture").run(context -> {
            assertThat(context).hasNotFailed();
            var client = context.getBean(CachingConnectionFactory.class).getRabbitConnectionFactory();
            assertThat(client.isSSL()).isTrue();
            assertThat(client.getHost()).isEqualTo("broker.example.com");
            assertThat(client.getPort()).isEqualTo(5671);
            assertThat(client.getVirtualHost()).isEqualTo("pif-fixture");
            var ssl = context.getBean(RabbitProperties.class).getSsl();
            assertThat(ssl.isValidateServerCertificate()).isTrue();
            assertThat(ssl.isVerifyHostname()).isTrue();
            assertThat(ssl.getTrustStore()).isNull(); // Use JVM public trust roots.
            try (var socket = (SSLSocket) client.getSocketFactory().createSocket()) {
                client.getSocketConfigurator().configure(socket);
                assertThat(socket.getSSLParameters().getEndpointIdentificationAlgorithm()).isEqualTo("HTTPS");
            }
        });
    }

    @Test
    void nativeAmqpsAddressesEnableTlsEvenWhenTheHostPortSwitchIsFalse() {
        contexts.withPropertyValues("RABBITMQ_TLS=false").withInitializer(context -> context.getEnvironment()
                .getPropertySources().addFirst(new SystemEnvironmentPropertySource("fixture-env",
                        Map.of("SPRING_RABBITMQ_ADDRESSES", "amqps://broker.example.com:5671"))))
                .run(context -> {
            assertThat(context).hasNotFailed();
            var client = context.getBean(CachingConnectionFactory.class).getRabbitConnectionFactory();
            assertThat(client.isSSL()).isTrue();
            var properties = context.getBean(RabbitProperties.class);
            assertThat(properties.determineAddresses()).containsExactly("broker.example.com:5671");
            assertThat(properties.getSsl().isValidateServerCertificate()).isTrue();
            try (var socket = (SSLSocket) client.getSocketFactory().createSocket()) {
                client.getSocketConfigurator().configure(socket);
                assertThat(socket.getSSLParameters().getEndpointIdentificationAlgorithm()).isEqualTo("HTTPS");
            }
        });
    }
}
