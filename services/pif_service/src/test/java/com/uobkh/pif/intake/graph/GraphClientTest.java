package com.uobkh.pif.intake.graph;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** GraphClient against a local stand-in for Graph and the token endpoint; synthetic ids only. */
class GraphClientTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicInteger tokens = new AtomicInteger(), throttled = new AtomicInteger();
    private HttpServer server;
    private GraphClient client;
    private String base;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/login/", exchange -> {
            tokens.incrementAndGet();
            reply(exchange, 200, Map.of("access_token", "synthetic-token", "expires_in", 3600));
        });
        server.createContext("/graph/", exchange -> {
            if (!"Bearer synthetic-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                reply(exchange, 401, Map.of());
                return;
            }
            String path = exchange.getRequestURI().getRawPath();
            if (path.endsWith("/messages/delta")) {
                reply(exchange, 200, Map.of("value", java.util.List.of(
                        Map.of("id", "a", "receivedDateTime", "2026-11-10T01:00:00Z"),
                        Map.of("id", "gone", "@removed", Map.of("reason", "deleted"))),
                        "@odata.nextLink", base + "/graph/page2"));
            } else if (path.equals("/graph/page2")) {
                reply(exchange, 200, Map.of("value", java.util.List.of(Map.of("id", "b")), "@odata.deltaLink",
                        base + "/graph/cursor"));
            } else if (path.equals("/graph/cursor")) {
                reply(exchange, 410, Map.of());
            } else if (path.equals("/graph/elsewhere")) {
                reply(exchange, 200, Map.of("value", java.util.List.of(), "@odata.nextLink", "http://evil.example/x"));
            } else if (path.endsWith("/missing/$value")) {
                reply(exchange, 404, Map.of());
            } else if (path.endsWith("/$value")) {
                if (throttled.getAndIncrement() == 0) {
                    exchange.getResponseHeaders().set("Retry-After", "0");
                    reply(exchange, 429, Map.of());
                    return;
                }
                byte[] mime = "From: a@example.com\r\n\r\nbody".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, mime.length);
                exchange.getResponseBody().write(mime);
                exchange.close();
            } else {
                reply(exchange, 404, Map.of());
            }
        });
        server.start();
        Path secret = Files.createTempFile("graph-secret", ".txt");
        Files.writeString(secret, "synthetic-client-secret");
        var settings = new GraphProperties("10000000-0000-0000-0000-000000000001", "client", secret.toString(),
                "orders@example.com", "", "", "", Duration.ofMinutes(5), Duration.ofSeconds(2), 10, 5,
                Duration.ofMinutes(2), Duration.ofMinutes(4230), base + "/graph", base + "/login", Duration.ofSeconds(2),
                Duration.ofSeconds(5));
        client = new GraphClient(settings, json, Clock.systemUTC());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void followsDeltaPagesSkipsRemovalsAndReportsAnExpiredCursor() {
        var first = client.delta(null);
        assertThat(first.created()).extracting(GraphClient.Arrival::id).containsExactly("a");
        assertThat(first.created().getFirst().receivedAt()).isNotNull();
        var second = client.delta(first.nextLink());
        assertThat(second.created()).extracting(GraphClient.Arrival::id).containsExactly("b");
        assertThat(second.deltaLink()).isEqualTo(base + "/graph/cursor");
        assertThatThrownBy(() -> client.delta(second.deltaLink())).isInstanceOf(GraphClient.DeltaExpired.class);
        // The token is fetched once and reused.
        assertThat(tokens.get()).isEqualTo(1);
    }

    @Test
    void neverFollowsALinkToAnotherOrigin() {
        var page = client.delta(base + "/graph/elsewhere");
        assertThatThrownBy(() -> client.delta(page.nextLink())).isInstanceOf(GraphClient.GraphUnavailable.class)
                .hasMessageContaining("another origin");
    }

    @Test
    void fetchesMimeRetryingAThrottleAndReportsAMissingMessage() {
        assertThat(client.mime("message+1/x")).hasValueSatisfying(mime ->
                assertThat(new String(mime, StandardCharsets.UTF_8)).contains("body"));
        assertThat(throttled.get()).isEqualTo(2);
        assertThat(client.mime("missing")).isEmpty();
    }

    private void reply(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = json.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, status == 410 || status == 404 || status == 429 || status == 401 ? -1 : bytes.length);
        if (status == 200) exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
