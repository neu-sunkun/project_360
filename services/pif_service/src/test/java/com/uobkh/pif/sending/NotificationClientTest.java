package com.uobkh.pif.sending;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.config.PifProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationClientTest {
    private final ServiceTokens tokens = mock(ServiceTokens.class);
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                requests.add(new Request(exchange.getRequestMethod(), path,
                        exchange.getRequestHeaders().getFirst(ServiceTokens.HEADER)));
                String json = switch (path) {
                    case "/api/v1/templates/sample/versions" -> "[{\"version\":1},{\"version\":2}]";
                    case "/api/v1/templates/sample/versions/2" -> "{\"version\":2}";
                    case "/api/v1/recipient-groups/desk" -> "{\"members\":[{\"email\":\"desk@example.com\"}]}";
                    default -> null;
                };
                if (json == null) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void sendsTheScopedHeaderOnlyWithServiceAuthEnabled(boolean enabled) {
        when(tokens.enabled()).thenReturn(enabled);
        String templateHeader = enabled ? "Bearer fake-template-jwt" : null;
        String groupHeader = enabled ? "Bearer fake-group-jwt" : null;
        when(tokens.authorization("notification", "notification.templates.read")).thenReturn(templateHeader);
        when(tokens.authorization("notification", "notification.recipient-groups.read")).thenReturn(groupHeader);
        NotificationClient client = client();

        assertThat(client.latestVersion("sample")).isEqualTo(2);
        assertThat(client.template("sample", 2).version()).isEqualTo(2);
        assertThat(client.groupMembers("desk")).containsExactly(new NotificationClient.Address("desk@example.com", null));
        assertThat(requests).containsExactly(
                new Request("GET", "/api/v1/templates/sample/versions", templateHeader),
                new Request("GET", "/api/v1/templates/sample/versions/2", templateHeader),
                new Request("GET", "/api/v1/recipient-groups/desk", groupHeader));
        if (!enabled) verify(tokens, never()).authorization(anyString(), anyString());
    }

    @Test
    void unavailableTokensUseTheClientFailurePathBeforeMakingAnyRequest() {
        when(tokens.enabled()).thenReturn(true);
        ServiceTokens.ServiceUnavailable unavailable = new ServiceTokens.ServiceUnavailable("Issuer unavailable");
        when(tokens.authorization("notification", "notification.templates.read")).thenThrow(unavailable);
        when(tokens.authorization("notification", "notification.recipient-groups.read")).thenThrow(unavailable);
        NotificationClient client = client();

        assertThatThrownBy(() -> client.latestVersion("sample")).isInstanceOf(RestClientException.class)
                .hasCause(unavailable);
        assertThatThrownBy(() -> client.template("sample", 2)).isInstanceOf(RestClientException.class)
                .hasCause(unavailable);
        assertThatThrownBy(() -> client.groupMembers("desk")).isInstanceOf(RestClientException.class)
                .hasCause(unavailable);
        assertThat(requests).isEmpty();
    }

    @Test
    void authenticatedReadsRejectRedirects() {
        when(tokens.enabled()).thenReturn(true);
        when(tokens.authorization("notification", "notification.templates.read")).thenReturn("Bearer fake-template-jwt");
        server.createContext("/api/v1/templates/redirect/versions", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Location", "/api/v1/templates/sample/versions");
                exchange.sendResponseHeaders(302, -1);
            }
        });

        NotificationClient client = client();
        assertThatThrownBy(() -> client.latestVersion("redirect")).isInstanceOf(RestClientException.class);
        assertThat(requests).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "true, http, false, false",
            "true, https, false, true",
            "true, http, true, true",
            "false, http, false, true"
    })
    void validatesNotificationTransportAtStartup(boolean enabled, String scheme, boolean insecureHttp, boolean starts) {
        new ApplicationContextRunner()
                .withUserConfiguration(Properties.class, NotificationClient.class, ServiceTokens.class)
                .withBean(Clock.class, Clock::systemUTC)
                .withBean(JsonMapper.class, () -> JsonMapper.builder().build())
                .withPropertyValues("pif.service-auth.enabled=" + enabled,
                        "pif.service-auth.insecure-http=" + insecureHttp,
                        "pif.notification.url=" + scheme + "://notification.example.com:8082")
                .run(context -> {
                    if (starts) {
                        assertThat(context).hasSingleBean(NotificationClient.class);
                    } else {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalArgumentException.class)
                                .hasRootCauseMessage("pif.notification.url must be HTTPS when service authentication is enabled"
                                        + " unless pif.service-auth.insecure-http allows HTTP");
                    }
                });
    }

    private NotificationClient client() {
        PifProperties.Notification settings = new PifProperties.Notification(
                "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(1), Duration.ofSeconds(2));
        var serviceAuth = new ServiceTokens.Settings(tokens.enabled(), "", "", true, Duration.ofSeconds(1));
        return new NotificationClient(new PifProperties(null, null, null, null, null, settings, null, null),
                tokens, serviceAuth);
    }

    @EnableConfigurationProperties({PifProperties.class, ServiceTokens.Settings.class})
    static class Properties { }

    private record Request(String method, String path, String authorization) { }
}
