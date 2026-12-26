package com.uobkh.notification.template.authoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.common.ConfigurationAuditRepository;
import com.uobkh.notification.template.*;
import com.uobkh.notification.template.authoring.TemplateAuthoringAccess.Actor;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static com.uobkh.notification.template.authoring.TemplateAuthoringDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class TemplateAuthoringLifecycleTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");
    static AnnotationConfigApplicationContext context;
    static TemplateAuthoringService authoring;
    static TemplateService published;
    static TemplateDraftService shared;
    static JdbcClient jdbc;

    private final Actor editor = new Actor("editor", true, true);
    private final Actor otherEditor = new Actor("other-editor", true, false);
    private final Actor publisher = new Actor("publisher", false, true);

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Transactions { }

    @BeforeAll
    static void openDatabase() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).defaultSchema("notification").schemas("notification")
                .locations("classpath:db/migration").load().migrate();
        source.setSchema("notification");
        jdbc = JdbcClient.create(source);
        context = new AnnotationConfigApplicationContext();
        context.register(Transactions.class, TemplateAuthoringService.class, TemplateAuthoringRepository.class, TemplateService.class, TemplateRenderer.class,
                TemplateRepository.class, TemplateDraftRepository.class, TemplateDraftService.class, ConfigurationAuditRepository.class);
        context.registerBean(DataSource.class, () -> source);
        context.registerBean(JdbcClient.class, () -> jdbc);
        context.registerBean(Clock.class, Clock::systemUTC);
        context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
        context.registerBean(JdbcTransactionManager.class, () -> new JdbcTransactionManager(source));
        context.refresh();
        authoring = context.getBean(TemplateAuthoringService.class);
        published = context.getBean(TemplateService.class);
        shared = context.getBean(TemplateDraftService.class);
    }

    @AfterAll
    static void closeDatabase() { if (context != null) context.close(); }

    @Test
    void protectsPrivateDraftsAndPublishesOnlyAnIndependentlyReviewedImmutableSubmission() {
        String key = key();
        Snapshot draft = authoring.open(editor, new OpenRequest(key, new Content(key, null, "", "{{#unfinished}}", null), false));
        UUID id = draft.draft().id();
        assertThat(authoring.open(editor, new OpenRequest(key, null, false)).draft().id()).isEqualTo(id);
        assertThat(authoring.open(otherEditor, new OpenRequest(key, null, false)).draft().id()).isNotEqualTo(id);
        assertThat(authoring.mine(editor, 0, 25).items()).anyMatch(row -> row.id().equals(id));
        assertThat(authoring.validate(editor, id, draft.draft().revision()).valid()).isFalse();
        assertThat(authoring.candidates(publisher, 0, 100).items()).noneMatch(row -> row.id().equals(id));
        denied(404, () -> authoring.get(otherEditor, id));
        denied(404, () -> authoring.preview(publisher, id, draft.draft().revision()));
        denied(404, () -> authoring.publish(publisher, id, publishRequest(draft)));
        denied(403, () -> authoring.save(publisher, id, new SaveRequest(1, content(key, "Unauthorized"))));
        denied(400, () -> authoring.submit(editor, id, new Command(1, "Ready")));

        Snapshot saved = authoring.save(editor, id, new SaveRequest(1, content(key, "Saved subject")));
        denied(409, () -> authoring.save(editor, id, new SaveRequest(1, content(key, "Stale tab"))));
        Snapshot submitted = authoring.submit(editor, id, new Command(saved.draft().revision(), "Review version 1"));
        assertThat(authoring.candidates(publisher, 0, 100).items()).anyMatch(row -> row.id().equals(id));
        assertThat(authoring.history(publisher, id, 0, 25).items()).extracting(RevisionSummary::state).containsExactly("SUBMITTED");
        denied(404, () -> authoring.preview(publisher, id, 1));
        Snapshot exact = authoring.preview(publisher, id, submitted.draft().revision());
        assertThat(exact.content()).isEqualTo(saved.content());
        assertThat(exact.canPublish()).isTrue();
        assertThat(authoring.preview(editor, id, submitted.draft().revision()).canPublish()).isFalse();
        denied(409, () -> authoring.save(editor, id, new SaveRequest(submitted.draft().revision(), content(key, "Cannot edit"))));
        denied(403, () -> authoring.publish(editor, id, publishRequest(exact)));
        denied(409, () -> authoring.publish(publisher, id, new PublishRequest(exact.draft().revision(), "0".repeat(64), 0, "Wrong hash")));
        assertThat(published.list()).noneMatch(row -> row.key().equals(key));

        Snapshot result = authoring.publish(publisher, id, publishRequest(exact));
        assertThat(result.draft().state()).isEqualTo("PUBLISHED");
        assertThat(published.resolve(key, null).subject()).isEqualTo("Saved subject");
        assertThat(published.resolve(key, 1).createdBy()).isEqualTo(publisher.actor());
        assertThat(authoring.preview(publisher, id, submitted.draft().revision()).canPublish()).isFalse();
        assertThat(jdbc.sql("SELECT submitted_revision FROM notification_template_authoring_publication WHERE draft_id=:id")
                .param("id", id).query(Long.class).single()).isEqualTo(submitted.draft().revision());
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM notification_template_authoring_revision WHERE draft_id=:id AND revision=1")
                .param("id", id).update()).isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("UPDATE notification_template_authoring_publication SET publisher_actor='wrong' WHERE draft_id=:id")
                .param("id", id).update()).isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    @Test
    void concurrentPublicationSerializesAndTheStaleOwnerCanRestartWithoutLosingHistory() throws Exception {
        String key = key();
        Snapshot first = submit(editor, key, "First proposal");
        Snapshot second = submit(otherEditor, key, "Second proposal");
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Callable<String>> tasks = List.of(first, second).stream().map(value -> (Callable<String>) () -> {
                start.await(10, TimeUnit.SECONDS);
                try { return authoring.publish(publisher, value.draft().id(), publishRequest(value)).draft().state(); }
                catch (ApiException failure) { return failure.code(); }
            }).toList();
            var results = pool.invokeAll(tasks, 20, TimeUnit.SECONDS);
            assertThat(List.of(results.getFirst().get(), results.getLast().get()))
                    .containsExactlyInAnyOrder("PUBLISHED", "TEMPLATE_DRAFT_CHANGED");
        }
        assertThat(published.versions(key)).hasSize(1);
        Snapshot stale = List.of(first, second).stream().map(value -> authoring.get(publisher, value.draft().id()))
                .filter(Snapshot::staleBase).findFirst().orElseThrow();
        Actor owner = stale.draft().owner().equals(editor.actor()) ? editor : otherEditor;
        UUID id = stale.draft().id();
        Snapshot restarted = authoring.restart(owner, id, new RestartRequest(stale.draft().revision(), 1));
        assertThat(restarted.draft().state()).isEqualTo("DRAFT");
        assertThat(restarted.content().subject()).isEqualTo(published.resolve(key, 1).subject());
        assertThat(authoring.preview(owner, id, stale.draft().revision()).content()).isEqualTo(stale.content());
        denied(404, () -> authoring.preview(publisher, id, stale.draft().revision()));
        Snapshot archived = authoring.archive(owner, id, new Command(restarted.draft().revision(), "Archive old proposal"));
        assertThat(archived.draft().state()).isEqualTo("DISCARDED");
        assertThat(authoring.open(owner, new OpenRequest(key, null, false)).draft().id()).isNotEqualTo(id);
        assertThat(authoring.history(owner, id, 0, 25).items()).extracting(RevisionSummary::action)
                .contains("ARCHIVED", "RESTARTED_FROM_PUBLISHED", "SUBMITTED", "CREATED");
    }

    @Test
    void retainedSharedDraftIncludesIntermediateContributorsAndExcludesPriorLifecycles() {
        String key = key();
        var previous = shared.save(key, new TemplateDtos.SaveDraftRequest(0L, null, null, "Previous", "Body", null), "previous-editor");
        shared.publish(key, new TemplateDtos.PublishDraftRequest(previous.lockVersion()), "old-publisher");
        var created = shared.save(key, new TemplateDtos.SaveDraftRequest(0L, 1, null, "First shared", "Body", null), "creator");
        var intermediate = shared.save(key, new TemplateDtos.SaveDraftRequest(created.lockVersion(), 1, null, "Intermediate", "Body", null), "middle-editor");
        var last = shared.save(key, new TemplateDtos.SaveDraftRequest(intermediate.lockVersion(), 1, null, "Last shared", "Body", null), "last-editor");
        Snapshot fork = authoring.open(editor, new OpenRequest(key, content(key, "Caller replacement"), true));
        assertThat(fork.content().subject()).isEqualTo("Last shared");
        assertThat(fork.contributors()).containsExactlyInAnyOrder(editor.actor(), "creator", "middle-editor", "last-editor");
        assertThat(fork.draft().baseVersion()).isEqualTo(1);
        Snapshot submitted = authoring.submit(editor, fork.draft().id(), new Command(fork.draft().revision(), "Review inherited content"));
        denied(403, () -> authoring.publish(new Actor("middle-editor", false, true), fork.draft().id(), publishRequest(submitted)));
        authoring.publish(publisher, fork.draft().id(), publishRequest(submitted));
        assertThat(shared.get(key)).isEqualTo(last);
        assertThat(published.resolve(key, 1).subject()).isEqualTo("Previous");
        assertThat(published.resolve(key, 2).subject()).isEqualTo("Last shared");
        Snapshot fromLatest = authoring.open(editor, new OpenRequest(key, null, false));
        assertThat(fromLatest.draft().baseVersion()).isEqualTo(2);
        assertThat(fromLatest.contributors()).containsExactly(editor.actor());
    }

    @Test
    void editingPublishedTemplatesKeepsEachOwnersContentSeparateAndRetainsEveryPublishedVersion() {
        String key = key();
        Snapshot initial = submit(editor, key, "Published original");
        authoring.publish(publisher, initial.draft().id(), publishRequest(initial));
        var original = published.resolve(key, 1);

        Snapshot first = authoring.open(editor, new OpenRequest(key, content(key, "Ignored caller content"), false));
        Snapshot second = authoring.open(otherEditor, new OpenRequest(key, null, false));
        assertThat(first.draft().id()).isNotEqualTo(initial.draft().id()).isNotEqualTo(second.draft().id());
        assertThat(first.draft().baseVersion()).isEqualTo(1);
        assertThat(second.content()).isEqualTo(first.content());
        assertThat(first.content().subject()).isEqualTo(original.subject());

        Snapshot saved = authoring.save(editor, first.draft().id(), new SaveRequest(first.draft().revision(), content(key, "Personal changes")));
        Snapshot resumed = authoring.open(editor, new OpenRequest(key, null, false));
        assertThat(resumed.draft().id()).isEqualTo(first.draft().id());
        assertThat(resumed.content()).isEqualTo(saved.content());
        assertThat(authoring.get(otherEditor, second.draft().id()).content().subject()).isEqualTo("Published original");
        denied(404, () -> authoring.get(otherEditor, first.draft().id()));
        denied(404, () -> authoring.save(otherEditor, first.draft().id(), new SaveRequest(saved.draft().revision(), content(key, "Wrong owner"))));
        assertThat(published.resolve(key, 1)).isEqualTo(original);
        assertThat(published.versions(key)).hasSize(1);

        Snapshot submitted = authoring.submit(editor, first.draft().id(), new Command(saved.draft().revision(), "Review personal changes"));
        authoring.publish(publisher, first.draft().id(), publishRequest(submitted));
        assertThat(published.resolve(key, 1)).isEqualTo(original);
        assertThat(published.resolve(key, 2).subject()).isEqualTo("Personal changes");
        Snapshot next = authoring.open(editor, new OpenRequest(key, null, false));
        assertThat(next.draft().id()).isNotEqualTo(first.draft().id());
        assertThat(next.draft().baseVersion()).isEqualTo(2);
        assertThat(next.content().subject()).isEqualTo("Personal changes");
        assertThat(authoring.get(otherEditor, second.draft().id()).staleBase()).isTrue();
    }

    @Test
    void publishedTemplateRowsRejectUpdatesAndDeletesAtTheDatabaseBoundary() {
        String key = key();
        Snapshot initial = submit(editor, key, "Immutable publication");
        authoring.publish(publisher, initial.draft().id(), publishRequest(initial));
        var original = published.resolve(key, 1);
        assertThatThrownBy(() -> jdbc.sql("UPDATE notification_template SET subject_template='Changed' WHERE template_key=:key AND version=1")
                .param("key", key).update()).isInstanceOf(DataAccessException.class).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM notification_template WHERE template_key=:key AND version=1")
                .param("key", key).update()).isInstanceOf(DataAccessException.class).hasMessageContaining("immutable");
        assertThat(published.resolve(key, 1)).isEqualTo(original);
    }

    private Snapshot submit(Actor owner, String key, String subject) {
        Snapshot draft = authoring.open(owner, new OpenRequest(key, content(key, subject), false));
        return authoring.submit(owner, draft.draft().id(), new Command(draft.draft().revision(), "Submit for review"));
    }

    private static PublishRequest publishRequest(Snapshot snapshot) {
        return new PublishRequest(snapshot.draft().revision(), snapshot.contentSha256(), snapshot.draft().baseVersion(), "Approved");
    }

    private static Content content(String key, String subject) { return new Content(key, null, subject, "Body", "<p>Body</p>"); }
    private static String key() { return "test.authoring-" + UUID.randomUUID(); }

    private static void denied(int status, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ApiException.class,
                failure -> assertThat(failure.status().value()).isEqualTo(status));
    }
}
