package com.uobkh.caseapi.businesscalendar;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalculateBusinessDateRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CreateCalendarRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CreateDraftRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.UpdateDraftRequest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class BusinessCalendarPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18.6-alpine3.23");

    @Test
    void previewsConfirmsPublishesCalculatesAndProtectsHistory() throws Exception {
        var migrationDataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(migrationDataSource).defaultSchema("case_application")
                .schemas("case_application").locations("classpath:db/migration").load().migrate();
        String applicationUrl = POSTGRES.getJdbcUrl()
                + (POSTGRES.getJdbcUrl().contains("?") ? "&" : "?") + "currentSchema=case_application";
        var applicationDataSource = new DriverManagerDataSource(
                applicationUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(applicationDataSource);
        Clock clock = Clock.fixed(Instant.parse("2026-09-24T00:00:00Z"), ZoneOffset.UTC);
        BusinessCalendarService service = new BusinessCalendarService(jdbc, new ObjectMapper(), clock,
                new IcsHolidayParser());

        var calendar = service.create(new CreateCalendarRequest("Singapore", null,
                "Asia/Singapore", Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY, DayOfWeek.FRIDAY), LocalDate.of(2026, 1, 1)), "tester");
        assertThat(calendar.code()).isEqualTo("CAL-000001");
        assertThat(calendar.versions()).singleElement()
                .extracting(BusinessCalendarDtos.CalendarVersionResponse::changeReason)
                .isEqualTo("Initial calendar creation");
        var secondCalendar = service.create(new CreateCalendarRequest("Malaysia", null,
                "Asia/Kuala_Lumpur", Set.of(DayOfWeek.MONDAY), LocalDate.of(2026, 1, 1)), "tester");
        assertThat(secondCalendar.code()).isEqualTo("CAL-000002");
        String ics = """
                BEGIN:VCALENDAR
                VERSION:2.0
                PRODID:-//Government Test//EN
                BEGIN:VEVENT
                UID:christmas@example.test
                DTSTART;VALUE=DATE:20261225
                SUMMARY:Christmas Day
                END:VEVENT
                END:VCALENDAR
                """;
        var preview = service.previewImport(calendar.id(), new MockMultipartFile("file", "holidays.ics",
                "text/calendar", ics.getBytes(StandardCharsets.UTF_8)), "Government test", "https://example.test", "tester");
        assertThat(preview.newCount()).isEqualTo(1);
        assertThat(preview.status()).isEqualTo("PREVIEWED");

        var confirmed = service.confirmImport(calendar.id(), preview.id(), false, "tester");
        assertThat(confirmed.status()).isEqualTo("CONFIRMED");
        assertThat(confirmed.items()).singleElement().extracting(item -> item.result()).isEqualTo("IMPORTED");
        var published = service.publish(calendar.id(), "tester");
        assertThat(published.status()).isEqualTo(BusinessCalendarDtos.CalendarVersionStatus.PUBLISHED);

        var calculation = service.calculate(calendar.id(),
                new CalculateBusinessDateRequest(LocalDate.of(2026, 12, 24), 2, null));
        assertThat(calculation.resultDate()).isEqualTo(LocalDate.of(2026, 12, 29));
        assertThat(calculation.resolvedVersion()).isEqualTo(1);
        assertThat(calculation.excludedDates()).extracting(BusinessCalendarDtos.ExcludedDate::date)
                .containsExactly(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 26),
                        LocalDate.of(2026, 12, 27));
        var nextDraft = service.createDraft(calendar.id(),
                new CreateDraftRequest(LocalDate.of(2027, 1, 1), "Prepare the 2027 calendar"), "editor");
        var updatedDraft = service.updateDraft(calendar.id(), new UpdateDraftRequest(LocalDate.of(2027, 2, 1),
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY),
                "Align the effective date with the revised policy"), "editor");
        assertThat(updatedDraft.changeReason()).isEqualTo("Prepare the 2027 calendar");
        assertThat(jdbc.queryForObject("SELECT change_reason FROM business_calendar_version WHERE id=?",
                String.class, nextDraft.id())).isEqualTo("Prepare the 2027 calendar");

        var audit = service.audit(calendar.id(), 0, 25);
        assertThat(audit.totalElements()).isEqualTo(6);
        var editEvent = audit.items().stream().filter(item -> item.action().equals("DRAFT_UPDATED")).findFirst().orElseThrow();
        assertThat(editEvent.details()).containsEntry("reason", "Align the effective date with the revised policy");
        assertThat(editEvent.details().get("before")).isEqualTo(java.util.Map.of(
                "effectiveFrom", "2027-01-01",
                "workingDays", java.util.List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY")));
        assertThat(editEvent.details().get("after")).isEqualTo(java.util.Map.of(
                "effectiveFrom", "2027-02-01",
                "workingDays", java.util.List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY")));

        assertThatThrownBy(() -> jdbc.update("UPDATE business_calendar_version SET change_reason='changed' WHERE id=?",
                published.id())).isInstanceOf(DataAccessException.class);
        Long auditId = jdbc.queryForObject("SELECT MIN(id) FROM business_calendar_audit WHERE calendar_id=?",
                Long.class, calendar.id());
        assertThatThrownBy(() -> jdbc.update("DELETE FROM business_calendar_audit WHERE id=?", auditId))
                .isInstanceOf(DataAccessException.class);
    }
}
