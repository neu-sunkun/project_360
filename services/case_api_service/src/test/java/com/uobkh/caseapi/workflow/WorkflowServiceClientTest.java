package com.uobkh.caseapi.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowServiceClientTest {

    private static final String CASE_KEY = "synthetic-case-service-key-1234567890";
    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path directory;
    private HttpServer server;

    private WorkflowServiceClient clientWithKey() throws IOException {
        var credential = directory.resolve("case.key");
        java.nio.file.Files.writeString(credential, CASE_KEY);
        var client = new WorkflowServiceClient("http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(2));
        org.springframework.test.util.ReflectionTestUtils.setField(client, "caseKeyFile", credential.toString());
        return client;
    }

    @Test void scopedProjectionUsesPrivatePathsAndServiceCredential() throws Exception {
        AtomicReference<String> key = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/case-workflows/catalog", exchange -> {
            key.set(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] body = "[]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        var client = clientWithKey();
        assertThat(client.publishedMainWorkflows()).isEmpty();
        assertThat(key.get()).isEqualTo(CASE_KEY);
    }

    @Test void pagesFailedCaseExecutionsThroughInternalWorkflowRoute() throws Exception {
        AtomicReference<String> query = new AtomicReference<>(), key = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/case-workflows/failed", exchange -> {
            query.set(exchange.getRequestURI().getQuery());
            key.set(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] response = "{\"items\":[{\"processInstanceId\":\"process\",\"origin\":\"CASE\",\"originReference\":\"42\"}],\"totalPages\":3}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        var client = clientWithKey();
        var result = client.failedCaseExecutions(1);
        assertThat(query.get()).contains("origin=CASE", "status=FAILED", "page=1", "size=10");
        assertThat(key.get()).isEqualTo(CASE_KEY);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.items().getFirst().originReference()).isEqualTo("42");
    }

    @Test void retriesFailureThroughAuthenticatedCaseEndpointWithSavedCorrelation() throws Exception {
        AtomicReference<String> body = new AtomicReference<>(), credential = new AtomicReference<>(), key = new AtomicReference<>();
        java.util.UUID failure = java.util.UUID.randomUUID();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/case-workflows/failures/" + failure + "/restart", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            credential.set(exchange.getRequestHeaders().getFirst("X-Execution-Recovery-Key"));
            key.set(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] response = "{\"processInstanceId\":\"recovered-case\",\"workflowKey\":\"caseFlow\",\"workflowVersion\":3,\"status\":\"WAITING\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        var client = clientWithKey();
        var result = client.restartFailure(failure, "caseFlow", "CA-202610-0000042", 42,
                Map.of("amount", 3001, "caseId", 42), "supervisor", "test-only-internal-credential");
        assertThat(result.processInstanceId()).isEqualTo("recovered-case");
        JsonNode request = new ObjectMapper().readTree(body.get());
        assertThat(request.path("caseId").asText()).isEqualTo("42");
        assertThat(request.path("workflowKey").asText()).isEqualTo("caseFlow");
        assertThat(request.path("businessKey").asText()).isEqualTo("CA-202610-0000042");
        assertThat(request.path("variables").path("amount").asInt()).isEqualTo(3001);
        assertThat(credential.get()).isEqualTo("test-only-internal-credential");
        assertThat(key.get()).isEqualTo(CASE_KEY);
        assertThat(body.get()).doesNotContain("test-only-internal-credential");
    }

    @Test void loadsRuntimeAndActiveTasksThroughInternalWorkflowRoutes() throws Exception {
        java.util.List<String> paths = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.List<String> keys = new java.util.concurrent.CopyOnWriteArrayList<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/case-workflows/proc-1/tasks", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            keys.add(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] response = "[{\"id\":\"task-parent\",\"name\":\"Review\",\"taskDefinitionKey\":\"review\",\"processInstanceId\":\"proc-1\",\"assignee\":\"alice\",\"candidateGroups\":[]}]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.createContext("/api/v1/internal/case-workflows/child-1/tasks", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            keys.add(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] response = "[{\"id\":\"task-child\",\"name\":\"Approve\",\"taskDefinitionKey\":\"approve\",\"processInstanceId\":\"child-1\",\"assignee\":\"bob\",\"candidateGroups\":[]}]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.createContext("/api/v1/internal/case-workflows/proc-1", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            keys.add(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] response = """
                    {"status":"WAITING","currentActivities":[],"childProcesses":[
                      {"processInstanceId":"child-1","status":"WAITING"},
                      {"processInstanceId":"child-done","status":"COMPLETED"}
                    ],"variables":{"amount":100}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        var runtime = clientWithKey().runtime("proc-1");
        assertThat(runtime.status()).isEqualTo("WAITING");
        assertThat(runtime.activeTasks()).extracting(WorkflowServiceClient.TaskSnapshot::id)
                .containsExactly("task-parent", "task-child");
        assertThat(paths).containsExactly(
                "/api/v1/internal/case-workflows/proc-1",
                "/api/v1/internal/case-workflows/proc-1/tasks",
                "/api/v1/internal/case-workflows/child-1/tasks");
        assertThat(keys).containsOnly(CASE_KEY);
    }

    @Test void failsWithoutServiceCredentialAndNeverFallsBackToPublicRoutes() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean called = new java.util.concurrent.atomic.AtomicBoolean(false);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            called.set(true);
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        var missing = directory.resolve("missing.key");
        var blank = directory.resolve("blank.key");
        java.nio.file.Files.writeString(blank, "   \n");
        var tooShort = directory.resolve("short.key");
        java.nio.file.Files.writeString(tooShort, "short-secret-value");
        var client = new WorkflowServiceClient("http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(2));
        for (String path : java.util.List.of("", missing.toString(), blank.toString(), tooShort.toString())) {
            org.springframework.test.util.ReflectionTestUtils.setField(client, "caseKeyFile", path);
            assertThatThrownBy(client::publishedMainWorkflows)
                    .isInstanceOf(WorkflowServiceClient.WorkflowServiceUnavailableException.class)
                    .hasMessage("Case service credential unavailable")
                    .hasMessageNotContaining("short-secret-value")
                    .hasMessageNotContaining(missing.toString());
        }
        assertThat(called.get()).isFalse();
    }

    @Test void jwtCredentialFailureTranslatesToUnavailableAcrossAllClientOperations() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean called = new java.util.concurrent.atomic.AtomicBoolean(false);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            called.set(true);
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        var jwt = org.mockito.Mockito.mock(com.uobkh.caseapi.access.ServiceJwt.class);
        org.mockito.Mockito.when(jwt.enabled()).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalStateException("Service token exchange unavailable"))
                .when(jwt).forward(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        var client = new WorkflowServiceClient("http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(2));
        org.springframework.test.util.ReflectionTestUtils.setField(client, "serviceJwt", jwt);

        assertThatThrownBy(client::publishedMainWorkflows)
                .isInstanceOf(WorkflowServiceClient.WorkflowServiceUnavailableException.class)
                .hasMessage("Case service credential unavailable");
        assertThatThrownBy(() -> client.start("caseFlow", "CASE-1", 1L, Map.of()))
                .isInstanceOf(WorkflowServiceClient.WorkflowServiceUnavailableException.class)
                .hasMessage("Case service credential unavailable");
        assertThatThrownBy(() -> client.restartFailure(java.util.UUID.randomUUID(), "caseFlow", "CASE-1", 1L,
                Map.of(), "supervisor", "recovery-key"))
                .isInstanceOf(WorkflowServiceClient.WorkflowServiceUnavailableException.class)
                .hasMessage("Case service credential unavailable");
        assertThatThrownBy(() -> client.failedCaseExecutions(0))
                .isInstanceOf(WorkflowServiceClient.WorkflowServiceUnavailableException.class)
                .hasMessage("Case service credential unavailable");
        assertThatThrownBy(() -> client.runtime("proc-1"))
                .isInstanceOf(WorkflowServiceClient.WorkflowServiceUnavailableException.class)
                .hasMessage("Case service credential unavailable");
        assertThat(called.get()).isFalse();
    }

    @Test void credentialFailuresReturn503AtHttpBoundaryForBothKeyFileAndJwtModes() throws Exception {
        var client = new WorkflowServiceClient("http://127.0.0.1:1", Duration.ofSeconds(1), Duration.ofSeconds(1));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                        new com.uobkh.caseapi.configuration.ConfigurationController(
                                org.mockito.Mockito.mock(com.uobkh.caseapi.configuration.ConfigurationService.class),
                                client,
                                org.mockito.Mockito.mock(com.uobkh.caseapi.configuration.ConfigurationAuthoringAccess.class)))
                .setControllerAdvice(new com.uobkh.caseapi.common.GlobalExceptionHandler())
                .build();

        org.springframework.test.util.ReflectionTestUtils.setField(client, "caseKeyFile", "");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/workflow-catalog/main"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isServiceUnavailable())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("WORKFLOW_SERVICE_UNAVAILABLE"));

        var jwt = org.mockito.Mockito.mock(com.uobkh.caseapi.access.ServiceJwt.class);
        org.mockito.Mockito.when(jwt.enabled()).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalStateException("Service token exchange unavailable"))
                .when(jwt).forward(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        org.springframework.test.util.ReflectionTestUtils.setField(client, "serviceJwt", jwt);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/workflow-catalog/main"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isServiceUnavailable())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("WORKFLOW_SERVICE_UNAVAILABLE"));
    }

    @Test void jwtUserContextErrorsMapTo401And403InsteadOf503() throws Exception {
        var client = new WorkflowServiceClient("http://127.0.0.1:1", Duration.ofSeconds(1), Duration.ofSeconds(1));
        var jwt = org.mockito.Mockito.mock(com.uobkh.caseapi.access.ServiceJwt.class);
        org.mockito.Mockito.when(jwt.enabled()).thenReturn(true);
        org.springframework.test.util.ReflectionTestUtils.setField(client, "serviceJwt", jwt);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                        new com.uobkh.caseapi.configuration.ConfigurationController(
                                org.mockito.Mockito.mock(com.uobkh.caseapi.configuration.ConfigurationService.class),
                                client,
                                org.mockito.Mockito.mock(com.uobkh.caseapi.configuration.ConfigurationAuthoringAccess.class)))
                .setControllerAdvice(new com.uobkh.caseapi.common.GlobalExceptionHandler())
                .build();

        org.mockito.Mockito.doThrow(new IllegalStateException("Complete user and session context required"))
                .when(jwt).forward(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/workflow-catalog/main"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("CASE_IDENTITY_REQUIRED"));

        org.mockito.Mockito.doThrow(new IllegalStateException("Operator user context required"))
                .when(jwt).forward(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/workflow-catalog/main"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("OPERATOR_CONTEXT_REQUIRED"));
    }

    @Test void validateTransportFailsFastAtStartupWithoutValidCredential() throws Exception {
        var missing = directory.resolve("startup-missing.key");
        var shortKey = directory.resolve("startup-short.key");
        java.nio.file.Files.writeString(shortKey, "too-short-key");
        var validKey = directory.resolve("startup-valid.key");
        java.nio.file.Files.writeString(validKey, CASE_KEY);

        var client = new WorkflowServiceClient("https://workflow.invalid", Duration.ofSeconds(1), Duration.ofSeconds(1));
        for (String bad : java.util.List.of("", missing.toString(), shortKey.toString())) {
            org.springframework.test.util.ReflectionTestUtils.setField(client, "caseKeyFile", bad);
            assertThatThrownBy(client::validateTransport)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("execution-recovery.case-key-file");
        }
        org.springframework.test.util.ReflectionTestUtils.setField(client, "caseKeyFile", validKey.toString());
        client.validateTransport();

        org.springframework.test.util.ReflectionTestUtils.setField(client, "caseKeyFile", "");
        var jwt = org.mockito.Mockito.mock(com.uobkh.caseapi.access.ServiceJwt.class);
        org.mockito.Mockito.when(jwt.enabled()).thenReturn(true);
        org.springframework.test.util.ReflectionTestUtils.setField(client, "serviceJwt", jwt);
        client.validateTransport();
        org.mockito.Mockito.verify(jwt).validatePeerTarget(java.net.URI.create("https://workflow.invalid"));
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void startsCaseWorkflowWithExplicitOriginMetadata() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>(), key = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/case-workflows/start", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            key.set(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"));
            byte[] response = """
                    {"processInstanceId":"process-1","workflowDefinitionId":"definition-1",
                     "workflowKey":"caseFlow","workflowVersion":3,"status":"RUNNING"}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(201, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();

        WorkflowServiceClient client = clientWithKey();

        WorkflowServiceClient.StartedWorkflow result = client.start(
                "caseFlow", "APP-202609-0000001", 42L, Map.of("caseId", 42L, "caseSource", "pif-service", "caseApplication", "PIF"));

        JsonNode payload = new ObjectMapper().readTree(requiredBody(requestBody));
        assertThat(payload.path("workflowKey").asText()).isEqualTo("caseFlow");
        assertThat(payload.path("businessKey").asText()).isEqualTo("APP-202609-0000001");
        assertThat(payload.path("origin").asText()).isEqualTo("CASE");
        assertThat(payload.path("originReference").asText()).isEqualTo("42");
        assertThat(payload.path("variables").path("caseSource").asText()).isEqualTo("pif-service");
        assertThat(payload.path("variables").path("caseApplication").asText()).isEqualTo("PIF");
        assertThat(key.get()).isEqualTo(CASE_KEY);
        assertThat(result.processInstanceId()).isEqualTo("process-1");
    }

    private String requiredBody(AtomicReference<String> requestBody) throws IOException {
        String body = requestBody.get();
        if (body == null) throw new IOException("Workflow start request was not received");
        return body;
    }

    @Test
    void preservesTheControlledReasonAndTraceWithoutEmbeddingRawHttpJson() throws Exception {
        var client = failureClient(400, """
                {"status":400,"code":"DECISION_NO_MATCH",
                 "message":"No rule matched decision 'Amount' version 2 at workflow step 'Determine route'. Missing workflow variables: amount.",
                 "traceId":"acf4dab2-3eea-4220-a9b1-684805876577","details":["secret-value"]}
                """);
        assertThatThrownBy(() -> client.start("caseFlow", "CASE-1", 1, Map.of()))
                .hasMessageContaining("The case remains pending start", "No rule matched decision 'Amount'",
                        "DECISION_NO_MATCH", "Reference: acf4dab2-3eea-4220-a9b1-684805876577")
                .hasMessageNotContaining("secret-value").hasMessageNotContaining("{\"");
    }

    @Test
    void hidesUnexpectedMessagesAndRetainsTheDiagnosticReference() throws Exception {
        var client = failureClient(500, """
                {"status":500,"code":"INTERNAL_ERROR","message":"secret-value stack trace",
                 "traceId":"acf4dab2-3eea-4220-a9b1-684805876577","details":[]}
                """);
        assertThatThrownBy(() -> client.start("caseFlow", "CASE-1", 1, Map.of()))
                .hasMessageContaining("HTTP 500", "Reference: acf4dab2-3eea-4220-a9b1-684805876577")
                .hasMessageNotContaining("secret-value").hasMessageNotContaining("stack trace");
    }

    @Test
    void hidesUnstructuredErrorBodies() throws Exception {
        var client = failureClient(502, "<html>secret-value upstream response</html>");
        assertThatThrownBy(() -> client.start("caseFlow", "CASE-1", 1, Map.of()))
                .hasMessageContaining("HTTP 502", "pending start").hasMessageNotContaining("secret-value");
    }

    private WorkflowServiceClient failureClient(int status, String body) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/case-workflows/start", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, response.length);
            try (var out = exchange.getResponseBody()) { out.write(response); }
        });
        server.start();
        return clientWithKey();
    }
}
