package com.uobkh.workflowplatform.acceptance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.uobkh.workflowplatform.authoring.AuthoringAccess;
import com.uobkh.workflowplatform.authoring.PersonalDraftService;
import com.uobkh.workflowplatform.authoring.PersonalDraftService.Command;
import com.uobkh.workflowplatform.authoring.SubmissionAlertChannel;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.DependencyPublicationWorker;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDependencyReview;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static com.uobkh.workflowplatform.authoring.PersonalDraftService.Kind.WORKFLOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:submissionAlerts;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class SubmissionAlertAcceptanceTest {
    private static final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private static final AtomicInteger status = new AtomicInteger(404);
    private static HttpServer server;
    private static Path keyFile;
    private static String baseUrl;
    @TempDir static Path tempDirectory;

    @Autowired PersonalDraftService drafts;
    @Autowired WorkflowDefinitionService workflows;
    @Autowired WorkflowDependencyReview review;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager transactions;
    @Autowired DependencyPublicationWorker liveWorker;

    @DynamicPropertySource
    static void notificationChannel(DynamicPropertyRegistry registry) throws Exception {
        var json = new ObjectMapper();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String testKey = UUID.randomUUID().toString();
        keyFile = Files.writeString(tempDirectory.resolve("publisher.key"), testKey);
        server.createContext("/api/notifications/internal/workflow-submissions", exchange -> {
            try (exchange) {
                if (!"POST".equals(exchange.getRequestMethod())
                        || !testKey.equals(exchange.getRequestHeaders().getFirst("X-Case-Notification-Key"))) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                requests.add(json.readTree(exchange.getRequestBody()));
                if (status.get() != 200) {
                    exchange.sendResponseHeaders(status.get(), -1);
                    return;
                }
                byte[] response = json.writeValueAsBytes(Map.of("createdCount", 1));
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        registry.add("case-notifications.enabled", () -> true);
        registry.add("case-notifications.workbench-url", () -> baseUrl);
        registry.add("case-notifications.key-file", keyFile::toString);
    }

    @AfterAll static void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test void submitsOneDurableAlertAfterCommitAndReplaysTheSameEventId() throws Exception {
        var owner = new AuthoringAccess.Actor("entra-submission-owner", true, true);
        String contributor = "entra-submission-contributor";
        String name = "Quarterly approval";
        var workflow = workflows.create(new CreateWorkflowRequest(name, null, WorkflowType.MAIN, null), owner.id());
        UUID definitionId = workflow.definition().id();
        var opened = drafts.open(WORKFLOW, definitionId, owner);
        UUID draftId = opened.draft().id();
        var saved = drafts.save(WORKFLOW, definitionId, owner,
                BpmnFixtures.reusableUserTask(workflow.definition().key(), "Private workflow content"), opened.draft().revision());
        jdbc.sql("INSERT INTO application.authoring_contributor(draft_id,actor) VALUES(:draft,:actor)")
                .param("draft", draftId).param("actor", contributor).update();

        var transaction = new TransactionTemplate(transactions);
        var submission = new Command(saved.draft().revision(), "Private submission note");
        assertThat(intents(draftId)).isZero();
        transaction.executeWithoutResult(tx -> {
            drafts.submit(WORKFLOW, definitionId, owner, submission);
            tx.setRollbackOnly();
            assertThat(intents(draftId)).isEqualTo(1);
        });
        assertThat(intents(draftId)).isZero();

        var submitted = transaction.execute(tx -> {
            var snapshot = drafts.submit(WORKFLOW, definitionId, owner, submission);
            try {
                CompletableFuture.runAsync(liveWorker::tick).get(10, TimeUnit.SECONDS);
            } catch (Exception ex) {
                throw new AssertionError("Could not check delivery before commit", ex);
            }
            assertThat(requests).isEmpty();
            return snapshot;
        });
        assertThatThrownBy(() -> drafts.submit(WORKFLOW, definitionId, owner, submission))
                .hasMessageContaining("Draft changed in another session");
        assertThat(intents(draftId)).isEqualTo(1);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(requests).hasSize(1);
            assertThat(jdbc.sql("SELECT attempts FROM application.authoring_submission_alert WHERE draft_id=:draft")
                    .param("draft", draftId).query(Integer.class).single()).isEqualTo(1);
        });
        Instant retryAt = jdbc.sql("SELECT available_at FROM application.authoring_submission_alert WHERE draft_id=:draft")
                .param("draft", draftId).query((row, index) -> row.getTimestamp(1)).single().toInstant();
        worker(retryAt.minusMillis(1)).tick();
        assertThat(requests).hasSize(1);
        Instant leaseExpiry = retryAt.plusSeconds(30);
        jdbc.sql("UPDATE application.authoring_submission_alert SET lease_token=:token,locked_until=:until WHERE draft_id=:draft")
                .param("token", UUID.randomUUID()).param("until", Timestamp.from(leaseExpiry)).param("draft", draftId).update();
        worker(retryAt.plusMillis(1)).tick();
        assertThat(requests).hasSize(1);
        status.set(503);
        worker(leaseExpiry.plusMillis(1)).tick();
        assertThat(requests).hasSize(2);
        status.set(200);
        worker(leaseExpiry.plusSeconds(5)).tick();
        assertThat(requests).hasSize(3);

        UUID eventId = UUID.fromString(requests.getFirst().path("eventId").asText());
        var expected = json.readTree(json.writeValueAsString(Map.of(
                "eventId", eventId.toString(), "kind", "WORKFLOW", "definitionId", definitionId.toString(),
                "definitionName", name, "draftId", draftId.toString(), "revision", submitted.draft().revision(),
                "excludedActors", List.of(owner.id(), contributor), "createdAt", submitted.draft().updatedAt().toString())));
        assertThat(requests).containsExactly(expected, expected, expected);

        drafts.transition(WORKFLOW, definitionId, owner, new Command(submitted.draft().revision(), "Withdraw"), "WITHDRAWN");
        worker(retryAt.plusSeconds(600)).tick();
        assertThat(intents(draftId)).isEqualTo(1);
        assertThat(requests).hasSize(3);
    }

    private DependencyPublicationWorker worker(Instant now) {
        return new DependencyPublicationWorker(jdbc, review, Clock.fixed(now, ZoneOffset.UTC), json,
                new SubmissionAlertChannel(true, baseUrl, keyFile.toString()));
    }

    private long intents(UUID draftId) {
        return jdbc.sql("SELECT count(*) FROM application.authoring_submission_alert WHERE draft_id=:draft")
                .param("draft", draftId).query(Long.class).single();
    }
}
