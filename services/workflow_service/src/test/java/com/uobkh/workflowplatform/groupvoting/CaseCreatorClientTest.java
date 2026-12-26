package com.uobkh.workflowplatform.groupvoting;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.workflowplatform.access.ServiceJwt;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CaseCreatorClientTest {
    private static final String CASE_KEY = "k".repeat(40);
    @TempDir Path directory;
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void sharedKeyModeAlwaysCallsInternalRouteWithCaseKeyAndQueryParams() throws Exception {
        AtomicReference<String> path = new AtomicReference<>(), query = new AtomicReference<>(), keyHeader = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/cases/42", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            query.set(exchange.getRequestURI().getQuery());
            keyHeader.set(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] body = "{\"caseNumber\":\"CA-42\",\"createdBy\":\"service:pif-service\",\"participantView\":true,\"boundWorkflow\":true,\"currentWorkflow\":true}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();

        Path keyFile = Files.writeString(directory.resolve("case.key"), CASE_KEY);
        var client = new CaseCreatorClient("http://127.0.0.1:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(client, "caseKeyFile", keyFile.toString());

        var owner = client.owner("42", "CA-42", "viewer-1", "proc-1");
        assertThat(owner.createdBy()).isEqualTo("service:pif-service");
        assertThat(path.get()).isEqualTo("/api/v1/internal/cases/42");
        assertThat(query.get()).contains("viewer=viewer-1", "process=proc-1");
        assertThat(keyHeader.get()).isEqualTo(CASE_KEY);
    }

    @Test
    void jwtModeCallsInternalRouteWithMintedCreatorReadToken() throws Exception {
        AtomicReference<String> serviceAuth = new AtomicReference<>(), keyHeader = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/cases/42", exchange -> {
            serviceAuth.set(exchange.getRequestHeaders().getFirst(ServiceJwt.HEADER));
            keyHeader.set(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] body = "{\"caseNumber\":\"CA-42\",\"createdBy\":\"local-alice\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        var client = new CaseCreatorClient(baseUrl);
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.authorization("case-api", "case.creator.read")).thenReturn("Bearer creator-token");
        ReflectionTestUtils.setField(client, "serviceJwt", jwt);

        assertThat(client.creator("42", "CA-42")).isEqualTo("local-alice");
        assertThat(serviceAuth.get()).isEqualTo("Bearer creator-token");
        assertThat(keyHeader.get()).isNull();
        verify(jwt).validatePeerTarget(URI.create(baseUrl));
    }

    @Test
    void failsClosedWithoutServiceCredentialAndNeverCallsPublicCaseRoute() throws Exception {
        AtomicBoolean called = new AtomicBoolean(false);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            called.set(true);
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();

        Path missing = directory.resolve("missing.key");
        Path blank = Files.writeString(directory.resolve("blank.key"), "   \n");
        Path tooShort = Files.writeString(directory.resolve("short.key"), "short-secret-value");
        var client = new CaseCreatorClient("http://127.0.0.1:" + server.getAddress().getPort());

        for (String path : List.of("", missing.toString(), blank.toString(), tooShort.toString())) {
            ReflectionTestUtils.setField(client, "caseKeyFile", path);
            assertThatThrownBy(() -> client.creator("42", "CA-42"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Internal case identity trust unavailable")
                    .hasMessageNotContaining("short-secret-value")
                    .hasMessageNotContaining(missing.toString());
        }

        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.authorization("case-api", "case.creator.read"))
                .thenThrow(new IllegalStateException("Service token exchange unavailable"));
        ReflectionTestUtils.setField(client, "serviceJwt", jwt);
        assertThatThrownBy(() -> client.creator("42", "CA-42"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Internal case identity trust unavailable");

        assertThat(called.get()).isFalse();
    }

    @Test
    void validateTransportFailsFastAtStartupWithoutValidCredential() throws Exception {
        Path missing = directory.resolve("startup-missing.key");
        Path shortKey = Files.writeString(directory.resolve("startup-short.key"), "short-key");
        Path validKey = Files.writeString(directory.resolve("startup-valid.key"), CASE_KEY);

        var client = new CaseCreatorClient("https://case-api.invalid");
        for (String bad : List.of("", missing.toString(), shortKey.toString())) {
            ReflectionTestUtils.setField(client, "caseKeyFile", bad);
            assertThatThrownBy(client::validateTransport)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("execution-recovery.case-key-file");
        }
        ReflectionTestUtils.setField(client, "caseKeyFile", validKey.toString());
        client.validateTransport();

        ReflectionTestUtils.setField(client, "caseKeyFile", "");
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        ReflectionTestUtils.setField(client, "serviceJwt", jwt);
        client.validateTransport();
        verify(jwt).validatePeerTarget(URI.create("https://case-api.invalid"));
    }
}
