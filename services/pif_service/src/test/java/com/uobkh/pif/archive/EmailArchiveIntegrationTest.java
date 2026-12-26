package com.uobkh.pif.archive;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class EmailArchiveIntegrationTest {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");
    private static JdbcClient jdbc;
    private static EmailArchiveRepository repository;
    private final Instant now = Instant.parse("2026-11-12T00:00:00Z");
    private final byte[] raw = {1, 2, 3};
    private final EmailArchiveRepository.Target target = new EmailArchiveRepository.Target("synthetic-archive", "pif/hash.eml", "a".repeat(64), 3);

    @BeforeAll static void migrate() {
        var ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).schemas("pif").defaultSchema("pif").load().migrate();
        ds.setSchema("pif"); jdbc = JdbcClient.create(ds); repository = new EmailArchiveRepository(jdbc);
    }

    @BeforeEach void stage() {
        jdbc.sql("DELETE FROM inbound_email").update();
        jdbc.sql("""
                INSERT INTO inbound_email(message_id, mailbox_ref, from_address, subject, received_at,
                                          raw_mime, text_body, outcome, created_at)
                VALUES ('synthetic-id', 'synthetic-mailbox', 'synthetic@example.com', 'Synthetic', :now,
                        :raw, 'Synthetic body', 'REJECTED', :now)
                """).param("now", java.sql.Timestamp.from(now)).param("raw", raw).update();
    }

    @Test void replicasCannotClaimTheSameEmailConcurrently() {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CountDownLatch(1);
            var a = CompletableFuture.supplyAsync(() -> claimAfter(start), executor);
            var b = CompletableFuture.supplyAsync(() -> claimAfter(start), executor);
            start.countDown();
            assertThat((a.join().isPresent() ? 1 : 0) + (b.join().isPresent() ? 1 : 0)).isEqualTo(1);
        }
    }

    @Test void failureRetainsMimeAndRetryRespectsBackoffAndPinnedDestination() {
        var claim = repository.claim(now, now.plusSeconds(120)).orElseThrow();
        assertThat(repository.pin(claim, target)).isTrue();
        repository.retry(claim, now.plusSeconds(60), "S3_HTTP_503");
        assertThat(repository.claim(now.plusSeconds(59), now.plusSeconds(180))).isEmpty();
        var retry = repository.claim(now.plusSeconds(60), now.plusSeconds(180)).orElseThrow();
        assertThat(retry.raw()).isEqualTo(raw);
        assertThat(retry.target()).isEqualTo(target);
        assertThat(repository.pin(retry, new EmailArchiveRepository.Target("other", "key", "b".repeat(64), 3))).isFalse();
    }

    @Test void staleWorkersCannotRemoveMimeOrOverwriteANewerClaim() {
        var stale = repository.claim(now, now.plusSeconds(10)).orElseThrow();
        repository.pin(stale, target);
        var current = repository.claim(now.plusSeconds(11), now.plusSeconds(120)).orElseThrow();
        assertThat(repository.complete(stale, target, "stale", false, now.plusSeconds(12))).isFalse();
        repository.retry(stale, now.plusSeconds(60), "STALE");
        assertThat(repository.complete(current, target, "verified-version", false, now.plusSeconds(13))).isTrue();
        assertThat(jdbc.sql("SELECT raw_mime IS NULL FROM inbound_email").query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT text_body FROM inbound_email").query(String.class).single()).isEqualTo("Synthetic body");
        assertThat(jdbc.sql("SELECT archive_version_id FROM inbound_email").query(String.class).single()).isEqualTo("verified-version");
    }

    @Test void permanentDatabaseCopyCanBeRetainedWhenRequested() {
        var claim = repository.claim(now, now.plusSeconds(120)).orElseThrow();
        repository.pin(claim, target);
        assertThat(repository.complete(claim, target, null, true, now)).isTrue();
        assertThat(jdbc.sql("SELECT raw_mime FROM inbound_email").query((rs, row) -> rs.getBytes(1)).single()).isEqualTo(raw);
    }

    @Test void databaseRejectsDeletingUnarchivedMime() {
        assertThatThrownBy(() -> jdbc.sql("UPDATE inbound_email SET raw_mime = NULL").update())
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    private Optional<EmailArchiveRepository.Claim> claimAfter(CountDownLatch start) {
        try { start.await(); return repository.claim(now, now.plusSeconds(120)); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
    }
}
