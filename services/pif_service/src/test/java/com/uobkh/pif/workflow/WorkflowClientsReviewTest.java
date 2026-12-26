package com.uobkh.pif.workflow;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.config.PifProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Delegated completion uses the generic task-operation contract and never the public task API. */
class WorkflowClientsReviewTest {
    private static final UUID ORDER = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
    private static final String KEY = "k".repeat(40);

    private HttpServer server;
    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicReference<String> key = new AtomicReference<>();
    private final AtomicReference<String> actorHeader = new AtomicReference<>();
    private final AtomicReference<String> upgrade = new AtomicReference<>();
    private final AtomicReference<String> proof = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String occurrenceTaskId = "t1";
    private volatile long occurrenceRevision = 1;
    private volatile String reply = "{\"outcome\":\"COMPLETED\",\"taskId\":\"t1\"}";

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            key.set(exchange.getRequestHeaders().getFirst("X-Workflow-Service-Key"));
            actorHeader.set(exchange.getRequestHeaders().getFirst("X-Actor"));
            upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            proof.set(exchange.getRequestHeaders().getFirst("X-Workbench-User-Proof"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = (exchange.getRequestMethod().equals("GET")
                    ? "{\"taskId\":\"" + occurrenceTaskId + "\",\"processInstanceId\":\"proc-1\",\"taskDefinitionKey\":\"verifyOrder\",\"revision\":" + occurrenceRevision + ",\"caseReference\":\"41\",\"caseNumber\":\"C-1\",\"assignee\":\"test-assignee\"}"
                    : reply).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private WorkflowClients clients(String keyFile) {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        PifProperties properties = new PifProperties(null, null, null,
                new PifProperties.Workflow(url, url, "PIF_ORDER", "verifyOrder", "correctOrder", "resolveSendTimeout", "resolveReturnTimeout",
                        "Activity_pifEitherApproval", "Activity_pifEamApproval", "Activity_pifClientApproval",
                        Duration.ofSeconds(1), Duration.ofSeconds(2)),
                null, null, null, null);
        ServiceTokens tokens = new ServiceTokens(new ServiceTokens.Settings(false, "", "", false, Duration.ofSeconds(1)),
                JsonMapper.builder().build(), Clock.systemUTC());
        return new WorkflowClients(properties, tokens, keyFile);
    }

    @Test
    void caseCreationSendsApplicationName() {
        reply = "{\"caseId\":41,\"created\":true}";
        clients("").createExternalCase(ORDER.toString(), "PIF_ORDER", Map.of(), KEY);
        assertThat(JsonMapper.builder().build().readTree(body.get()).path("applicationName").asString())
                .isEqualTo("PIF");
    }

    @Test
    void authorizeForwardsProofHeader(@TempDir Path dir) throws Exception {
        var workflow = clients(Files.writeString(dir.resolve("review.key"), KEY).toString());
        var decision = workflow.prepareDecision("verifyOrder", "proc-1", 41L, Map.of("pifDecision", "SUBMIT"), "test-assignee");
        workflow.deliverDecision(decision);
        var expected = JsonMapper.builder().build().readTree(body.get()).deepCopy();
        ((tools.jackson.databind.node.ObjectNode) expected).remove("variables");
        assertThat(proof.get()).isNull();

        reply = "{\"authorized\":true,\"commandId\":\"" + decision.commandId()
                + "\",\"revision\":" + decision.revision() + "}";
        workflow.authorize(decision, "Bearer synthetic.proof.token");
        assertThat(path.get()).isEqualTo("POST /api/v1/internal/task-operations/authorize");
        assertThat(key.get()).isEqualTo(KEY);
        assertThat(proof.get()).isEqualTo("Bearer synthetic.proof.token");
        assertThat(upgrade.get()).isNull();
        assertThat(JsonMapper.builder().build().readTree(body.get())).isEqualTo(expected);
    }

    @Test
    void authorizeRefusesASuccessResponseForADifferentCommand(@TempDir Path dir) throws Exception {
        var workflow = clients(Files.writeString(dir.resolve("review.key"), KEY).toString());
        var decision = workflow.prepareDecision("verifyOrder", "proc-1", 41L, Map.of(), "test-assignee");
        reply = "{\"authorized\":true,\"commandId\":\"another-command\",\"revision\":1}";

        assertThatThrownBy(() -> workflow.authorize(decision, "Bearer synthetic.proof.token"))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.code()).isEqualTo("WORKFLOW_UNAVAILABLE"));
    }

    @Test
    void authorizeRefusalMapsMessage(@TempDir Path dir) throws Exception {
        var workflow = clients(Files.writeString(dir.resolve("review.key"), KEY).toString());
        var decision = workflow.prepareDecision("verifyOrder", "proc-1", 41L, Map.of(), "test-assignee");
        var refusals = java.util.List.of(
                new Refusal(403, "USER_PROOF_MISMATCH", "You can't act for another user."),
                new Refusal(403, "SERVICE_NOT_ALLOWED", "This action isn't available here."),
                new Refusal(403, "CASE_HANDLED_EXTERNALLY", "This action could not be completed."),
                new Refusal(400, "INVALID_APPLICATION_NAME", "This action could not be completed."),
                new Refusal(403, "TASK_ROLE_REQUIRED", "You don't have the role for this step."),
                new Refusal(403, "TASK_ROLE_UNAVAILABLE", "This step's role is not available; contact an admin."),
                new Refusal(403, "TASK_NOT_ASSIGNEE", "This task is assigned to someone else."),
                new Refusal(403, "TASK_NOT_CANDIDATE", "This task is assigned to someone else."),
                new Refusal(403, "TASK_SELF_APPROVAL_FORBIDDEN", "You can't approve your own case."),
                new Refusal(403, "COMMAND_NOT_AUTHORIZED", "This action could not be completed."),
                new Refusal(409, "TASK_REVISION_CONFLICT", "This case changed. Refresh and try again."),
                new Refusal(409, "TASK_OCCURRENCE_CONFLICT", "This case changed. Refresh and try again."),
                new Refusal(403, "UNRECOGNIZED_CODE", "This action could not be completed."));
        for (Refusal refusal : refusals) {
            status = refusal.status();
            reply = "{\"code\":\"" + refusal.code() + "\",\"message\":\"Raw upstream response\"}";
            assertThatThrownBy(() -> workflow.authorize(decision, "Bearer synthetic.proof.token"))
                    .isInstanceOfSatisfying(ApiException.class, error -> {
                        assertThat(error.status().value()).isEqualTo(refusal.status());
                        assertThat(error.code()).isEqualTo(refusal.code());
                        assertThat(error.getMessage()).isEqualTo(refusal.message());
                    });
        }
    }

    @Test
    void workflowUnauthorizedResponsesNeverEndTheUserSession(@TempDir Path dir) throws Exception {
        var workflow = clients(Files.writeString(dir.resolve("review.key"), KEY).toString());
        var decision = workflow.prepareDecision("verifyOrder", "proc-1", 41L, Map.of(), "test-assignee");
        status = 401;
        for (var refusal : java.util.List.of(
                new Refusal(409, "USER_PROOF_EXPIRED", "This took too long. Please submit again."),
                new Refusal(409, "USER_PROOF_REPLAYED", "Please submit again."),
                new Refusal(502, "WORKFLOW_UNAVAILABLE", "Workflow Service could not authorize this action. Please try again."))) {
            String upstreamCode = refusal.status() == 502 ? "SERVICE_AUTHENTICATION_REQUIRED" : refusal.code();
            reply = "{\"code\":\"" + upstreamCode + "\"}";

            assertThatThrownBy(() -> workflow.authorize(decision, "Bearer synthetic.proof.token"))
                    .isInstanceOfSatisfying(ApiException.class, error -> {
                        assertThat(error.status().value()).isEqualTo(refusal.status());
                        assertThat(error.code()).isEqualTo(refusal.code());
                        assertThat(error.getMessage()).isEqualTo(refusal.message());
                    });
        }
    }

    private record Refusal(int status, String code, String message) { }

    @Test
    void sendsTheDecisionToThePrivateRouteWithTheRouteKeyAndNoActorHeader(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("review.key"), KEY);
        var workflow = clients(file.toString());
        var decision = workflow.prepareDecision("verifyOrder", "proc-1", 41L,
                Map.of("pifDecision", "RETURN", "pifOrderVersion", 4, "pifReturnNote", "Wrong tenor"), "test-assignee");
        var recorded = workflow.deliverDecision(decision);

        assertThat(recorded).isEqualTo(WorkflowClients.Recorded.COMPLETED);
        assertThat(path.get()).isEqualTo("POST /api/v1/internal/task-operations/complete");
        assertThat(key.get()).isEqualTo(KEY);
        assertThat(actorHeader.get()).isNull();
        JsonNode sent = JsonMapper.builder().build().readTree(body.get());
        assertThat(sent.path("caseReference").asString()).isEqualTo("41");
        assertThat(sent.path("variables").path("pifOrderVersion").asInt()).isEqualTo(4);
        assertThat(sent.path("variables").path("pifDecision").asString()).isEqualTo("RETURN");
        assertThat(sent.path("variables").path("pifReturnNote").asString()).isEqualTo("Wrong tenor");
        assertThat(sent.path("humanActor").asString()).isEqualTo("test-assignee");
    }

    @Test
    void aRepeatTheWorkflowAlreadyHasIsReportedAndARefusalIsAClientError(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("review.key"), KEY);
        var workflow = clients(file.toString());
        var decision = workflow.prepareDecision("verifyOrder", "proc-1", 41L,
                Map.of("pifDecision", "SUBMIT", "pifOrderVersion", 1), "test-assignee");
        reply = "{\"outcome\":\"ALREADY_COMPLETED\"}";
        assertThat(workflow.deliverDecision(decision)).isEqualTo(WorkflowClients.Recorded.ALREADY_COMPLETED);

        status = 409;
        reply = "{\"code\":\"PIF_REVIEW_NOT_WAITING\"}";
        assertThatThrownBy(() -> workflow.deliverDecision(decision))
                .isInstanceOf(HttpClientErrorException.class);
    }

    @Test
    void theSameDecisionOnALaterOccurrenceOfTheTaskIsANewCommand(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("review.key"), KEY);
        Map<String, Object> retry = Map.of("pifOpsOutcome", "RETRY", "pifOpsNote", "Broker was down");
        var first = clients(file.toString()).prepareDecision("resolveSendTimeout", "proc-1", 41L, retry, "ops@uobkh.com");
        var again = clients(file.toString()).prepareDecision("resolveSendTimeout", "proc-1", 41L, retry, "ops@uobkh.com");
        occurrenceTaskId = "t2"; // The send was retried and timed out again.
        var later = clients(file.toString()).prepareDecision("resolveSendTimeout", "proc-1", 41L, retry, "ops@uobkh.com");

        assertThat(again.commandId()).as("a repeat on the same occurrence").isEqualTo(first.commandId());
        assertThat(later.commandId()).isNotEqualTo(first.commandId());
        assertThat(later.taskKey()).isEqualTo("resolveSendTimeout");
    }

    @Test
    void newRevisionOfTheSameTaskHasANewAuthorizationCommand(@TempDir Path dir) throws Exception {
        var workflow = clients(Files.writeString(dir.resolve("review.key"), KEY).toString());
        var before = workflow.prepareDecision("verifyOrder", "proc-1", 41L, Map.of(), "test-assignee");
        occurrenceRevision++;
        var after = workflow.prepareDecision("verifyOrder", "proc-1", 41L, Map.of(), "test-assignee");

        assertThat(after.taskId()).isEqualTo(before.taskId());
        assertThat(after.commandId()).isNotEqualTo(before.commandId());
    }

    @Test
    void onlyTheAssignedTesterCanPrepareTheSharedDevApproval(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("review.key"), KEY);
        var workflow = clients(file.toString());
        Map<String, Object> approval = Map.of("pifApproval", "APPROVED");

        assertThatThrownBy(() -> workflow.prepareAssignedDecision("Activity_pifEitherApproval", "proc-1", 41L,
                approval, "other-actor")).isInstanceOfSatisfying(ApiException.class, exception -> {
            assertThat(exception.status().value()).isEqualTo(403);
            assertThat(exception.code()).isEqualTo("APPROVAL_NOT_GRANTED");
        });
        assertThat(path.get()).isEqualTo("GET /api/v1/internal/task-operations/occurrence");
        assertThat(workflow.prepareAssignedDecision("Activity_pifEitherApproval", "proc-1", 41L, approval,
                "test-assignee").actor()).isEqualTo("test-assignee");
    }

    @Test
    void withoutServiceAuthOrAKeyNothingIsSent() {
        assertThatThrownBy(() -> clients("").prepareDecision("verifyOrder", "proc-1", 41L,
                Map.of("pifDecision", "SUBMIT", "pifOrderVersion", 1), "a@b.com"))
                .isInstanceOf(ServiceTokens.ServiceUnavailable.class);
        assertThat(path.get()).isNull();
    }
}
