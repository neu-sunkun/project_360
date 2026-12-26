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
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static com.uobkh.workflowplatform.authoring.PersonalDraftService.Kind.WORKFLOW;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:submissionAlertDelivery;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "case-notifications.enabled=true",
        "case-notifications.workbench-url=http://127.0.0.1:1",
        "case-notifications.key-file=unused-test-key",
        "logging.level.com.uobkh.workflowplatform.workflowdefinition.application.DependencyPublicationWorker=DEBUG"
})
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class SubmissionAlertDeliveryAcceptanceTest {
    @Autowired PersonalDraftService drafts;
    @Autowired WorkflowDefinitionService workflows;
    @Autowired WorkflowDependencyReview review;
    @MockitoBean DependencyPublicationWorker configuredWorker;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @TempDir Path tempDirectory;

    private final AuthoringAccess.Actor owner = new AuthoringAccess.Actor("entra-alert-owner", true, false);
    private final List<JsonNode> submissions = new CopyOnWriteArrayList<>();
    private final List<JsonNode> reviews = new CopyOnWriteArrayList<>();
    private ToIntFunction<JsonNode> submissionStatus = body -> 200;
    private HttpServer server;
    private Path keyFile;

    @BeforeEach void startIntake() throws Exception {
        jdbc.sql("DELETE FROM application.authoring_submission_alert").update();
        jdbc.sql("DELETE FROM application.workflow_review_alert").update();
        keyFile = Files.writeString(tempDirectory.resolve("publisher.key"), UUID.randomUUID().toString());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/notifications/internal/workflow-submissions", exchange -> {
            try (exchange) {
                var request = json.readTree(exchange.getRequestBody());
                submissions.add(request);
                exchange.sendResponseHeaders(submissionStatus.applyAsInt(request), -1);
            }
        });
        server.createContext("/api/notifications/internal/workflows", exchange -> {
            try (exchange) {
                reviews.add(json.readTree(exchange.getRequestBody()));
                exchange.sendResponseHeaders(200, -1);
            }
        });
        server.start();
    }

    @AfterEach void stopIntake() {
        if (server != null) server.stop(0);
    }

    @ParameterizedTest @ValueSource(ints = {400, 413})
    void permanentErrorLetsTheNextEventThrough(int error) {
        var first = submit("Rejected submission " + error);
        var second = submit("Accepted submission " + error);
        Instant now = second.updatedAt().plusSeconds(1);
        submissionStatus = body -> body.path("draftId").asText().equals(first.id().toString()) ? error : 200;
        var worker = worker(now, baseUrl());
        worker.tick();
        worker.tick();
        worker(now.plusSeconds(600), baseUrl()).tick();
        assertThat(submissions).extracting(body -> body.path("draftId").asText())
                .containsExactly(first.id().toString(), second.id().toString());
        assertThat(state(first.id())).isEqualTo(new DeliveryState(false, true, 1));
        assertThat(state(second.id())).isEqualTo(new DeliveryState(true, false, 0));
    }

    @Test void withdrawnRevisionIsMarkedDoneWithoutDelivery() {
        var draft = submit("Withdrawn before intake");
        drafts.transition(WORKFLOW, draft.definitionId(), owner, new Command(draft.revision(), "Withdraw"), "WITHDRAWN");
        worker(draft.updatedAt().plusSeconds(1), baseUrl()).tick();
        assertThat(submissions).isEmpty();
        assertThat(state(draft.id())).isEqualTo(new DeliveryState(true, false, 0));
    }

    @Test void blankWorkbenchUrlKeepsAnEarlierIntentPending() {
        var draft = submit("Earlier intent before the channel was disabled");
        worker(draft.updatedAt().plusSeconds(1), " ").tick();
        assertThat(submissions).isEmpty();
        assertThat(state(draft.id())).isEqualTo(new DeliveryState(false, false, 0));
    }

    @Test void reviewsAndSubmissionsBothDeliverInOneTick() {
        var draft = submit("Review and submission");
        UUID id = draft.definitionId();
        var now = Timestamp.from(draft.updatedAt());
        jdbc.sql("INSERT INTO application.workflow_review_state(workflow_definition_id,draft_version,revision) VALUES(:id,1,1)")
                .param("id", id).update();
        jdbc.sql("""
                INSERT INTO application.workflow_dependency_review(workflow_definition_id,draft_version,element_id,
                    dependency_kind,dependency_id,dependency_name,previous_version,target_version)
                VALUES(:id,1,'task','DMN',:dependency,'Decision',1,2)
                """).param("id", id).param("dependency", UUID.randomUUID()).update();
        UUID reviewId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO application.workflow_review_alert(id,workflow_definition_id,workflow_name,draft_version,
                    review_revision,created_at,available_at) VALUES(:event,:id,'Review and submission',1,1,:now,:now)
                """).param("event", reviewId).param("id", id).param("now", now).update();

        worker(draft.updatedAt().plusSeconds(1), baseUrl()).tick();
        assertThat(reviews).extracting(body -> body.path("eventId").asText()).containsExactly(reviewId.toString());
        assertThat(submissions).extracting(body -> body.path("draftId").asText()).containsExactly(draft.id().toString());
        assertThat(state(draft.id())).isEqualTo(new DeliveryState(true, false, 0));
    }

    @Test void sendsDefinitionNameWithControlAndFormatCharactersRemoved() {
        var draft = submit("Quarterly\t approval\u202e 😀");
        worker(draft.updatedAt().plusSeconds(1), baseUrl()).tick();
        assertThat(submissions).extracting(body -> body.path("definitionName").asText())
                .containsExactly("Quarterly approval 😀");
    }

    @Test void noEligiblePublishersStillRetriesAfterTwoHoursAndTwentyAttempts(CapturedOutput output) {
        var draft = submit("No eligible publishers");
        submissionStatus = body -> 503;
        Instant now = draft.updatedAt().plusSeconds(1);
        Instant due = now;
        for (int attempt = 0; attempt < 21; attempt++) {
            worker(due, baseUrl()).tick();
            Instant next = jdbc.sql("SELECT available_at FROM application.authoring_submission_alert WHERE draft_id=:draft")
                    .param("draft", draft.id()).query((row, index) -> row.getTimestamp(1)).single().toInstant();
            assertThat(Duration.between(due, next)).isBetween(Duration.ofSeconds(1), Duration.ofHours(1));
            due = next;
        }
        assertThat(due).isAfter(now.plus(Duration.ofHours(2)));
        assertThat(submissions).hasSize(21).extracting(body -> body.path("eventId").asText())
                .containsOnly(submissions.getFirst().path("eventId").asText());
        assertThat(state(draft.id())).isEqualTo(new DeliveryState(false, false, 21));
        var retryLogs = output.getAll().lines().filter(line -> line.contains("Submission alert will retry")).toList();
        assertThat(retryLogs).hasSize(21).allMatch(line -> line.contains("failure=HttpStatus status=503"));
        assertThat(retryLogs.getFirst()).contains("WARN");
        assertThat(retryLogs.subList(1, 21)).allMatch(line -> line.contains("DEBUG"));
        worker(draft.updatedAt().plus(Duration.ofDays(7)).plusSeconds(1), baseUrl()).tick();
        assertThat(submissions).hasSize(21);
        assertThat(state(draft.id())).isEqualTo(new DeliveryState(false, true, 21));
    }

    @ParameterizedTest @ValueSource(ints = {201, 204, 299})
    void deliversOnAnySuccessfulStatus(int status) {
        var draft = submit("Accepted with status " + status);
        submissionStatus = body -> status;
        worker(draft.updatedAt().plusSeconds(1), baseUrl()).tick();
        assertThat(state(draft.id())).isEqualTo(new DeliveryState(true, false, 0));
    }

    @ParameterizedTest @ValueSource(ints = {408, 429})
    void timeoutAndRateLimitRemainPending(int status) {
        var draft = submit("Retryable status " + status);
        submissionStatus = body -> status;
        worker(draft.updatedAt().plusSeconds(1), baseUrl()).tick();
        assertThat(state(draft.id())).isEqualTo(new DeliveryState(false, false, 1));
    }

    @Test void blankCleanedNameFallsBackToUntitled() {
        var draft = submit("\u202e\u200b");
        worker(draft.updatedAt().plusSeconds(1), baseUrl()).tick();
        assertThat(submissions).extracting(body -> body.path("definitionName").asText()).containsExactly("Untitled");
    }

    @Test void capsExcludedActorsAndKeepsTheOwnerFirst() {
        var draft = submit("Many contributors", 105);
        worker(draft.updatedAt().plusSeconds(1), baseUrl()).tick();
        var actors = submissions.getFirst().path("excludedActors");
        assertThat(actors.size()).isEqualTo(100);
        assertThat(actors.get(0).asText()).isEqualTo(owner.id());
        assertThat(actors.get(1).asText()).isEqualTo("contributor-000");
        assertThat(actors.get(99).asText()).isEqualTo("contributor-098");
    }

    @Test void alertOlderThanSevenDaysFailsWithoutHttp() {
        var draft = submit("Expired submission");
        worker(draft.updatedAt().plus(Duration.ofDays(7)).plusSeconds(1), baseUrl()).tick();
        assertThat(submissions).isEmpty();
        assertThat(state(draft.id())).isEqualTo(new DeliveryState(false, true, 0));
    }

    private PersonalDraftService.Draft submit(String name) {
        return submit(name, 0);
    }

    private PersonalDraftService.Draft submit(String name, int contributors) {
        var definition = workflows.create(new CreateWorkflowRequest(name, null, WorkflowType.MAIN, null), owner.id()).definition();
        var opened = drafts.open(WORKFLOW, definition.id(), owner);
        var saved = drafts.save(WORKFLOW, definition.id(), owner,
                BpmnFixtures.reusableUserTask(definition.key(), "Review"), opened.draft().revision());
        for (int index = 0; index < contributors; index++) {
            jdbc.sql("INSERT INTO application.authoring_contributor(draft_id,actor) VALUES(:draft,:actor)")
                    .param("draft", opened.draft().id()).param("actor", "contributor-%03d".formatted(index)).update();
        }
        return drafts.submit(WORKFLOW, definition.id(), owner, new Command(saved.draft().revision(), "Review please")).draft();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private DependencyPublicationWorker worker(Instant now, String url) {
        return new DependencyPublicationWorker(jdbc, review, Clock.fixed(now, ZoneOffset.UTC), json,
                new SubmissionAlertChannel(true, url, keyFile.toString()));
    }

    private DeliveryState state(UUID draftId) {
        return jdbc.sql("SELECT delivered,failed,attempts FROM application.authoring_submission_alert WHERE draft_id=:draft")
                .param("draft", draftId).query((row, index) -> new DeliveryState(row.getBoolean(1), row.getBoolean(2), row.getInt(3))).single();
    }

    private record DeliveryState(boolean delivered, boolean failed, int attempts) { }
}
