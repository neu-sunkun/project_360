package com.uobkh.caseapi.casehandling;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.LocalDate;
import java.sql.Timestamp;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class CaseNumberingPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18.6-alpine3.23");

    @Test
    void allocatesAtomicallyPerSchemeAndYearWithoutMonthlyReset() throws Exception {
        var migrationDataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(migrationDataSource).defaultSchema("case_application")
                .schemas("case_application").locations("classpath:db/migration").load().migrate();
        String applicationUrl = POSTGRES.getJdbcUrl()
                + (POSTGRES.getJdbcUrl().contains("?") ? "&" : "?") + "currentSchema=case_application";
        var dataSource = new DriverManagerDataSource(
                applicationUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Instant now = Instant.parse("2026-09-16T00:00:00Z");
        long ca = scheme(jdbc, "CUSTOMER_ACCOUNT", "CA", now);
        long ba = scheme(jdbc, "BUSINESS_ACCOUNT", "BA", now);
        CaseNumberAllocator allocator = new CaseNumberAllocator(jdbc);

        assertThat(allocator.next(ca, "CA", LocalDate.of(2026, 9, 16), now))
                .isEqualTo("CA-202609-0000001");
        assertThat(allocator.next(ca, "CA", LocalDate.of(2026, 10, 1), now))
                .isEqualTo("CA-202610-0000002");
        assertThat(allocator.next(ca, "CA", LocalDate.of(2027, 1, 1), now))
                .isEqualTo("CA-202701-0000001");
        assertThat(allocator.next(ba, "BA", LocalDate.of(2026, 10, 1), now))
                .isEqualTo("BA-202610-0000001");

        try (var executor = Executors.newFixedThreadPool(8)) {
            List<Callable<String>> calls = java.util.stream.IntStream.range(0, 32)
                    .mapToObj(index -> (Callable<String>) () -> allocator.next(ca, "CA",
                            LocalDate.of(2026, 11, 1), now.plusSeconds(index)))
                    .toList();
            List<String> values = executor.invokeAll(calls).stream().map(future -> {
                try { return future.get(); }
                catch (Exception exception) { throw new RuntimeException(exception); }
            }).toList();
            assertThat(new HashSet<>(values)).hasSize(32);
            assertThat(values).allMatch(value -> value.startsWith("CA-202611-"));
        }
    }

    private long scheme(JdbcTemplate jdbc, String code, String prefix, Instant now) {
        Long requestTypeId = jdbc.queryForObject("""
                INSERT INTO case_application.request_type(code, name, workflow_definition_key, active,
                    created_by, created_at, updated_by, updated_at)
                VALUES (?, ?, 'test-workflow', TRUE, 'test', ?, 'test', ?) RETURNING id
                """, Long.class, code, code, Timestamp.from(now), Timestamp.from(now));
        return jdbc.queryForObject("""
                INSERT INTO case_application.numbering_scheme(request_type_id, version_number, prefix,
                    sequence_length, reset_frequency, effective_from, created_by, created_at)
                VALUES (?, 1, ?, 7, 'YEARLY', DATE '2026-01-01', 'test', ?) RETURNING id
                """, Long.class, requestTypeId, prefix, Timestamp.from(now));
    }
}
