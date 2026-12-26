package com.uobkh.caseapi.casehandling;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class CaseCreatedDatePostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18.6-alpine3.23");

    @Test
    void filtersWholeSingaporeDaysWithConsistentCountsPagingAndLiteralText() {
        var migrationDataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(migrationDataSource).defaultSchema("case_application")
                .schemas("case_application").locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl()
                + (POSTGRES.getJdbcUrl().contains("?") ? "&" : "?") + "currentSchema=case_application",
                POSTGRES.getUsername(), POSTGRES.getPassword()));
        Timestamp reference = Timestamp.from(Instant.parse("2026-10-01T00:00:00Z"));
        long requestTypeId = jdbc.queryForObject("""
                INSERT INTO request_type(code, name, workflow_definition_key, created_by, created_at, updated_by, updated_at)
                VALUES ('DATE_SEARCH', 'Customer request', 'dateFilter', 'tester', ?, 'tester', ?) RETURNING id
                """, Long.class, reference, reference);
        long schemeId = jdbc.queryForObject("""
                INSERT INTO numbering_scheme(request_type_id, version_number, prefix, effective_from, created_by, created_at)
                VALUES (?, 1, 'DATE', DATE '2026-01-01', 'tester', ?) RETURNING id
                """, Long.class, requestTypeId, reference);
        String[] instants = { "2026-10-10T15:59:59.999999Z", "2026-10-10T16:00:00Z", "2026-10-11T04:00:00Z",
                "2026-10-11T15:59:59.999999Z", "2026-10-11T16:00:00Z" };
        for (int index = 0; index < instants.length; index++) {
            Timestamp created = Timestamp.from(Instant.parse(instants[index]));
            String number = index == 2 ? "DATE_%_003" : "DATE-00" + (index + 1);
            long caseId = jdbc.queryForObject("""
                    INSERT INTO business_case(case_number, request_type_id, numbering_scheme_id, numbering_scheme_version,
                        status, created_by, created_at, updated_at)
                    VALUES (?, ?, ?, 1, 'COMPLETED', 'tester', ?, ?) RETURNING id
                    """, Long.class, number, requestTypeId, schemeId, created, created);
            jdbc.update("""
                    INSERT INTO case_workflow(case_id, workflow_definition_key, workflow_status, updated_at)
                    VALUES (?, 'dateFilter', 'COMPLETED', ?)
                    """, caseId, created);
        }
        var service = new CaseService(jdbc, null, null, new ObjectMapper(), null, null);
        var access = org.mockito.Mockito.mock(com.uobkh.caseapi.access.CaseAccess.class);
        org.mockito.Mockito.when(access.scope()).thenReturn(new com.uobkh.caseapi.access.CaseAccess.Scope("fixture-admin", true, java.util.Set.of()));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "access", access);
        LocalDate day = LocalDate.of(2026, 10, 11);
        var first = service.list(0, 2, "", day, day);
        assertThat(first.items()).extracting(CaseDtos.CaseResponse::caseNumber).containsExactly("DATE-004", "DATE_%_003");
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.last()).isFalse();
        var second = service.list(1, 2, "Customer", day, day);
        assertThat(second.items()).extracting(CaseDtos.CaseResponse::caseNumber).containsExactly("DATE-002");
        assertThat(second.totalElements()).isEqualTo(3);
        assertThat(second.last()).isTrue();
        var literal = service.list(0, 25, "%", day, day);
        assertThat(literal.items()).extracting(CaseDtos.CaseResponse::caseNumber).containsExactly("DATE_%_003");
        assertThat(literal.totalElements()).isEqualTo(1);
        assertThat(service.list(0, 25, "", day.plusDays(1), null).items())
                .extracting(CaseDtos.CaseResponse::caseNumber).containsExactly("DATE-005");
        assertThat(service.list(0, 25, "", null, day.minusDays(1)).items())
                .extracting(CaseDtos.CaseResponse::caseNumber).containsExactly("DATE-001");
        assertThat(service.list(0, 25, "", day.plusDays(2), null).totalElements()).isZero();
        assertThat(service.list(0, 25).totalElements()).isEqualTo(5);
    }
}
