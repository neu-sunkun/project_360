package com.uobkh.caseapi.configuration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.configuration.ConfigurationAuthoringAccess.Actor;
import com.uobkh.caseapi.configuration.ConfigurationAuthoringDtos.Content;
import com.uobkh.caseapi.configuration.ConfigurationAuthoringDtos.NumberingScheme;
import com.uobkh.caseapi.configuration.ConfigurationAuthoringDtos.PublishRequest;
import com.uobkh.caseapi.configuration.ConfigurationAuthoringDtos.Snapshot;
import com.uobkh.caseapi.configuration.ConfigurationDtos.CreateRequestTypeRequest;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers(disabledWithoutDocker = true)
class ConfigurationAuthoringPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18.6-alpine3.23");
    private static final Actor OWNER = new Actor("editor-and-publisher", true, true);
    private static final Actor OTHER = new Actor("another-editor", true, false);
    private static final Actor PUBLISHER = new Actor("publisher", false, true);
    private static final LocalDate START = LocalDate.of(2026, 11, 10);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T03:00:00Z"), ZoneOffset.UTC);
    private static JdbcTemplate jdbc;
    private static TransactionTemplate transaction;
    private static ConfigurationService configuration;
    private static ConfigurationAuthoringService authoring;

    @BeforeAll
    static void configure() throws Exception {
        var migrationDataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(migrationDataSource).defaultSchema("case_application")
                .schemas("case_application").target("10").load().migrate();
        String url = POSTGRES.getJdbcUrl() + (POSTGRES.getJdbcUrl().contains("?") ? "&" : "?")
                + "currentSchema=case_application";
        var dataSource = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        WorkflowServiceClient workflows = mock(WorkflowServiceClient.class);
        when(workflows.publishedMainWorkflows()).thenReturn(List.of(
                new WorkflowServiceClient.WorkflowCatalogItem("first", "first", "First workflow", 1),
                new WorkflowServiceClient.WorkflowCatalogItem("next", "next", "Next workflow", 1)));
        var json = new ObjectMapper().findAndRegisterModules();
        configuration = new ConfigurationService(jdbc, workflows, json, CLOCK);
        authoring = new ConfigurationAuthoringService(jdbc, configuration, workflows, json, CLOCK);
        long legacy = jdbc.queryForObject("""
                INSERT INTO request_type(code,name,workflow_definition_key,created_by,created_at,updated_by,updated_at)
                VALUES('LEGACY','Original','first','existing-operator',now(),'existing-operator',now()) RETURNING id
                """, Long.class);
        jdbc.update("""
                INSERT INTO numbering_scheme(request_type_id,version_number,prefix,effective_from,created_by,created_at)
                VALUES(?,1,'CA',?,'existing-operator',now())
                """, legacy, START.minusDays(1));
        var command = new ProcessBuilder(java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                "com.uobkh.caseapi.tools.MigrateApplication");
        command.environment().put("DB_URL", POSTGRES.getJdbcUrl());
        command.environment().put("DB_USERNAME", POSTGRES.getUsername());
        command.environment().put("DB_PASSWORD", POSTGRES.getPassword());
        command.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        Process migration = command.start();
        try {
            assertThat(migration.waitFor(45, TimeUnit.SECONDS)).as("standalone migration completes").isTrue();
            assertThat(migration.exitValue()).as("standalone migration succeeds").isZero();
        } finally {
            if (migration.isAlive()) migration.destroyForcibly();
        }
    }

    @Test
    void validatesAndPublishesOnlyTheSelectedSubmittedRevision() {
        var initial = tx(() -> authoring.open(OWNER, "NEW", new Content("NEW", null, null, null, null, List.of())));
        assertThat(configuration.list()).noneMatch(item -> item.code().equals("NEW"));
        assertThat(authoring.validate(OWNER, initial.draft().id(), initial.draft().revision()).valid()).isFalse();
        assertThatThrownBy(() -> authoring.get(PUBLISHER, initial.draft().id()))
                .isInstanceOf(ApiException.class).hasMessageContaining("not found");
        assertThatThrownBy(() -> tx(() -> authoring.publish(PUBLISHER, initial.draft().id(), publication(initial))))
                .isInstanceOf(ApiException.class).hasMessageContaining("not found");
        var saved = tx(() -> authoring.save(OWNER, initial.draft().id(), initial.draft().revision(), content("NEW")));
        assertThatThrownBy(() -> tx(() -> authoring.save(OWNER, initial.draft().id(), initial.draft().revision(), content("NEW"))))
                .isInstanceOf(ApiException.class).hasMessageContaining("changed");
        var submitted = tx(() -> authoring.submit(OWNER, saved.draft().id(), saved.draft().revision(), "Ready to review"));
        assertThat(authoring.candidates(PUBLISHER, 0, 25).items()).contains(submitted.draft());
        assertThatThrownBy(() -> authoring.preview(PUBLISHER, saved.draft().id(), saved.draft().revision()))
                .isInstanceOf(ApiException.class).hasMessageContaining("not found");
        assertThat(authoring.history(PUBLISHER, submitted.draft().id(), 0, 25).items())
                .extracting(ConfigurationAuthoringDtos.RevisionSummary::state).containsExactly("SUBMITTED");
        assertThatThrownBy(() -> tx(() -> authoring.save(OWNER, submitted.draft().id(), submitted.draft().revision(), content("NEW"))))
                .isInstanceOf(ApiException.class).hasMessageContaining("read-only");
        assertThatThrownBy(() -> tx(() -> authoring.publish(OWNER, submitted.draft().id(), publication(submitted))))
                .isInstanceOf(ApiException.class).hasMessageContaining("cannot publish their own");
        assertThatThrownBy(() -> tx(() -> authoring.publish(PUBLISHER, submitted.draft().id(),
                new PublishRequest(submitted.draft().revision(), "0".repeat(64), 0, "Wrong hash"))))
                .isInstanceOf(ApiException.class).hasMessageContaining("selected content");
        var preview = authoring.preview(PUBLISHER, submitted.draft().id(), submitted.draft().revision());
        assertThat(preview.canPublish()).isTrue();
        assertThat(preview.content()).isEqualTo(content("NEW"));
        var published = tx(() -> authoring.publish(PUBLISHER, submitted.draft().id(), publication(preview)));
        assertThat(published.draft().publishedVersion()).isEqualTo(1);
        assertThat(published.staleBase()).isFalse();
        assertThat(configuration.list()).anyMatch(item -> item.code().equals("NEW"));
        assertThatThrownBy(() -> jdbc.update("UPDATE configuration_authoring_revision SET content='altered' WHERE draft_id=?",
                initial.draft().id())).isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM configuration_authoring_publication WHERE resource_key='NEW'"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    @Test
    void upgradesLegacyDataAndKeepsCompetingDraftHistoryAfterStaleRestart() {
        var first = tx(() -> authoring.open(OWNER, "LEGACY", null));
        var other = tx(() -> authoring.open(OTHER, "LEGACY", null));
        var otherSubmitted = tx(() -> authoring.submit(OTHER, other.draft().id(), other.draft().revision(), "Competing submission"));
        assertThat(first.draft().baseVersion()).isEqualTo(1);
        assertThat(first.content().numberingScheme().prefix()).isEqualTo("CA");
        assertThat(jdbc.queryForObject("SELECT actor FROM configuration_authoring_publication WHERE resource_key='LEGACY' AND version=1", String.class))
                .isEqualTo("existing-operator");
        var update = new Content("LEGACY", "Revised", "Description", "next", new NumberingScheme("BA", START, null), List.of());
        var saved = tx(() -> authoring.save(OWNER, first.draft().id(), first.draft().revision(), update));
        var submitted = tx(() -> authoring.submit(OWNER, saved.draft().id(), saved.draft().revision(), "Change workflow and prefix"));
        var legacy = configuration.list().stream().filter(item -> item.code().equals("LEGACY")).findFirst().orElseThrow();
        assertThat(legacy.workflowDefinitionKey()).isEqualTo("first");
        assertThat(legacy.numberingSchemes()).hasSize(1);
        tx(() -> authoring.publish(PUBLISHER, submitted.draft().id(), publication(submitted)));
        var applied = configuration.get(legacy.id());
        assertThat(applied.workflowDefinitionKey()).isEqualTo("next");
        assertThat(applied.name()).isEqualTo("Revised");
        assertThat(applied.numberingSchemes()).hasSize(2);
        assertThat(applied.numberingSchemes().getLast().effectiveTo()).isEqualTo(START.minusDays(1));
        assertThat(applied.numberingSchemes().getLast().id()).isEqualTo(legacy.numberingSchemes().getFirst().id());
        var outdated = authoring.preview(PUBLISHER, otherSubmitted.draft().id(), otherSubmitted.draft().revision());
        assertThat(outdated.staleBase()).isTrue();
        assertThat(outdated.canPublish()).isFalse();
        assertThatThrownBy(() -> tx(() -> authoring.publish(PUBLISHER, outdated.draft().id(), publication(outdated))))
                .isInstanceOf(ApiException.class).hasMessageContaining("newer configuration");
        var restarted = tx(() -> authoring.restart(OTHER, otherSubmitted.draft().id(), otherSubmitted.draft().revision(), 2));
        assertThat(restarted.content()).isEqualTo(update);
        assertThatThrownBy(() -> authoring.preview(PUBLISHER, otherSubmitted.draft().id(), otherSubmitted.draft().revision()))
                .isInstanceOf(ApiException.class).hasMessageContaining("not found");
        assertThat(authoring.preview(OTHER, other.draft().id(), other.draft().revision()).content()).isEqualTo(other.content());
        var archived = tx(() -> authoring.archive(OTHER, restarted.draft().id(), restarted.draft().revision(), "Finished review"));
        assertThat(archived.draft().state()).isEqualTo("DISCARDED");
        assertThat(authoring.history(OTHER, archived.draft().id(), 0, 25).totalElements()).isEqualTo(4);
    }

    @Test
    void editingPublishedConfigurationKeepsSeparatePersonalDraftsAndImmutablePublication() {
        var created = tx(() -> authoring.open(OWNER, "PERSONAL", content("PERSONAL")));
        var submitted = tx(() -> authoring.submit(OWNER, created.draft().id(), created.draft().revision(), "Ready"));
        var published = tx(() -> authoring.publish(PUBLISHER, submitted.draft().id(), publication(submitted)));
        String originalPublication = jdbc.queryForObject(
                "SELECT content FROM configuration_authoring_publication WHERE resource_key='PERSONAL' AND version=1", String.class);

        var first = tx(() -> authoring.open(OWNER, "PERSONAL", null));
        var second = tx(() -> authoring.open(OTHER, "PERSONAL", null));
        assertThat(first.draft().id()).isNotEqualTo(published.draft().id()).isNotEqualTo(second.draft().id());
        assertThat(first.draft().baseVersion()).isEqualTo(1);
        assertThat(second.draft().baseVersion()).isEqualTo(1);
        assertThat(first.content()).isEqualTo(content("PERSONAL"));
        assertThat(tx(() -> authoring.open(OWNER, "PERSONAL", null))).isEqualTo(first);
        assertThatThrownBy(() -> authoring.get(OTHER, first.draft().id()))
                .isInstanceOf(ApiException.class).hasMessageContaining("not found");
        assertThatThrownBy(() -> tx(() -> authoring.save(OTHER, first.draft().id(), first.draft().revision(), content("PERSONAL"))))
                .isInstanceOf(ApiException.class).hasMessageContaining("not found");

        var edited = new Content("PERSONAL", "Personal changes", null, "next", first.content().numberingScheme(), List.of());
        tx(() -> authoring.save(OWNER, first.draft().id(), first.draft().revision(), edited));
        assertThat(authoring.get(OTHER, second.draft().id()).content()).isEqualTo(content("PERSONAL"));
        assertThat(authoring.get(OWNER, published.draft().id()).content()).isEqualTo(content("PERSONAL"));
        assertThat(configuration.list().stream().filter(item -> item.code().equals("PERSONAL")).findFirst().orElseThrow().name())
                .isEqualTo("New configuration");
        assertThat(jdbc.queryForObject(
                "SELECT content FROM configuration_authoring_publication WHERE resource_key='PERSONAL' AND version=1", String.class))
                .isEqualTo(originalPublication);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM configuration_authoring_publication WHERE resource_key='PERSONAL'", Long.class)).isEqualTo(1L);
        assertThatThrownBy(() -> tx(() -> authoring.save(OWNER, published.draft().id(), published.draft().revision(), edited)))
                .isInstanceOf(ApiException.class).hasMessageContaining("read-only");
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE configuration_authoring_publication SET content='altered' WHERE resource_key='PERSONAL' AND version=1"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");

        var archived = tx(() -> authoring.archive(OTHER, second.draft().id(), second.draft().revision(), "Start again"));
        var restarted = tx(() -> authoring.open(OTHER, "PERSONAL", null));
        assertThat(restarted.draft().id()).isNotEqualTo(archived.draft().id());
        assertThat(restarted.content()).isEqualTo(content("PERSONAL"));
    }

    @Test
    void concurrentOpensKeepOneDraftPerOwner() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> tx(() -> authoring.open(OWNER, "RACE", content("RACE"))));
            var second = pool.submit(() -> tx(() -> authoring.open(OWNER, "RACE", content("RACE"))));
            assertThat(first.get(15, TimeUnit.SECONDS).draft().id()).isEqualTo(second.get(15, TimeUnit.SECONDS).draft().id());
        }
    }

    @Test
    void nullPayloadFieldsKeepTheOperationalListAndAreFilledWhenOpeningOrRestarting() {
        var type = tx(() -> configuration.create(new CreateRequestTypeRequest("FIELDS", "Fields", null, "first",
                "CF", START, null, "Initial configuration", List.of("amount")), "existing-operator"));
        var empty = tx(() -> configuration.create(new CreateRequestTypeRequest("EMPTY_FIELDS", "Empty fields", null,
                "first", "EF", START, null, "Initial configuration", null), "existing-operator"));
        assertThat(empty.payloadFields()).isEmpty();
        assertThat(configuration.get(empty.id()).payloadFields()).isEmpty();
        var draft = tx(() -> authoring.open(OWNER, "FIELDS", null));
        assertThat(draft.content().payloadFields()).containsExactly("amount");
        var invalid = new Content("FIELDS", "Fields", null, "first", draft.content().numberingScheme(),
                List.of("bad-name", "amount", "amount", "caseId", "__reusableOverrides"));
        var invalidDraft = tx(() -> authoring.save(OWNER, draft.draft().id(), draft.draft().revision(), invalid));
        assertThat(authoring.validate(OWNER, invalidDraft.draft().id(), invalidDraft.draft().revision()).errors())
                .hasSize(3);
        var legacy = new Content("FIELDS", "Renamed", null, "first", draft.content().numberingScheme(), null);
        var saved = tx(() -> authoring.save(OWNER, invalidDraft.draft().id(), invalidDraft.draft().revision(), legacy));
        var reopened = tx(() -> authoring.open(OWNER, "FIELDS", null));
        assertThat(reopened.content().payloadFields()).containsExactly("amount");
        assertThat(reopened.contentSha256()).isEqualTo(saved.contentSha256());
        assertThat(authoring.get(OWNER, saved.draft().id()).content().payloadFields()).containsExactly("amount");
        assertThat(authoring.preview(OWNER, saved.draft().id(), saved.draft().revision()).content().payloadFields()).isNull();
        var submitted = tx(() -> authoring.submit(OWNER, saved.draft().id(), saved.draft().revision(), "Rename"));
        assertThat(authoring.get(PUBLISHER, submitted.draft().id()).content().payloadFields()).isNull();
        tx(() -> authoring.publish(PUBLISHER, submitted.draft().id(), publication(submitted)));
        assertThat(configuration.get(type.id()).payloadFields()).containsExactly("amount");
        var opened = tx(() -> authoring.open(OTHER, "FIELDS", null));
        assertThat(opened.content().payloadFields()).containsExactly("amount");
        var restarted = tx(() -> authoring.restart(OTHER, opened.draft().id(), opened.draft().revision(), 2));
        assertThat(restarted.content().payloadFields()).containsExactly("amount");
        var clearedContent = new Content("FIELDS", "Renamed", null, "first", draft.content().numberingScheme(), List.of());
        var cleared = tx(() -> authoring.save(OTHER, restarted.draft().id(), restarted.draft().revision(), clearedContent));
        var resubmitted = tx(() -> authoring.submit(OTHER, cleared.draft().id(), cleared.draft().revision(), "Clear fields"));
        tx(() -> authoring.publish(PUBLISHER, resubmitted.draft().id(), publication(resubmitted)));
        assertThat(configuration.get(type.id()).payloadFields()).isEmpty();
        assertThat(configuration.auditHistory(type.id(), 0, 25).items()).anyMatch(event ->
                event.action().equals("PAYLOAD_FIELDS_CHANGED") && event.details().get("newPayloadFields").equals(List.of()));
    }

    private static Content content(String code) {
        return new Content(code, "New configuration", null, "first", new NumberingScheme("CA", START, null), List.of());
    }

    private static PublishRequest publication(Snapshot snapshot) {
        return new PublishRequest(snapshot.draft().revision(), snapshot.contentSha256(), snapshot.draft().baseVersion(), "Approved");
    }

    private static <T> T tx(Supplier<T> action) {
        return transaction.execute(status -> action.get());
    }
}
