package com.uobkh.caseapi.businesscalendar;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class IcsHolidayParserTest {
    private final IcsHolidayParser parser = new IcsHolidayParser();

    @Test
    void parsesAllDayAndMultiDayEvents() throws Exception {
        String ics = """
                BEGIN:VCALENDAR
                VERSION:2.0
                PRODID:-//Calendar Test//EN
                BEGIN:VEVENT
                UID:new-year@example.test
                DTSTART;VALUE=DATE:20270101
                SUMMARY:New Year's Day
                DESCRIPTION:Official public holiday
                END:VEVENT
                BEGIN:VEVENT
                UID:festival@example.test
                DTSTART;VALUE=DATE:20270201
                DTEND;VALUE=DATE:20270203
                SUMMARY:Festival Closure
                END:VEVENT
                END:VCALENDAR
                """;

        var holidays = parser.parse(ics.getBytes(StandardCharsets.UTF_8), ZoneId.of("Asia/Singapore"));

        assertThat(holidays).hasSize(3);
        assertThat(holidays).extracting(IcsHolidayParser.ParsedHoliday::date)
                .containsExactly(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 2, 1),
                        LocalDate.of(2027, 2, 2));
        assertThat(holidays).allMatch(item -> item.error() == null);
    }

    @Test
    void classifiesRecurringEventAsInvalidInsteadOfSilentlyMisreadingIt() throws Exception {
        String ics = """
                BEGIN:VCALENDAR
                VERSION:2.0
                PRODID:-//Calendar Test//EN
                BEGIN:VEVENT
                UID:recurring@example.test
                DTSTART;VALUE=DATE:20270101
                RRULE:FREQ=YEARLY;COUNT=2
                SUMMARY:Recurring Holiday
                END:VEVENT
                END:VCALENDAR
                """;

        var holidays = parser.parse(ics.getBytes(StandardCharsets.UTF_8), ZoneId.of("Asia/Singapore"));

        assertThat(holidays).singleElement().satisfies(item -> {
            assertThat(item.date()).isNull();
            assertThat(item.error()).contains("Recurring events are not imported");
        });
    }

    @Test
    void acceptsGovernmentStyleBlankLinesAndUtf8Bom() throws Exception {
        String ics = """
                \uFEFFBEGIN:VCALENDAR
                VERSION:2.0
                METHOD:PUBLISH
                X-WR-CALNAME:Public Holidays Singapore 2026
                X-WR-TIMEZONE:Asia/Singapore

                BEGIN:VEVENT
                DTSTART;VALUE=DATE:20261225
                DTEND;VALUE=DATE:20261226
                LOCATION:
                UID:20261225-christmas-day@www.mom.gov.sg
                SEQUENCE:0
                DESCRIPTION:
                STATUS:CONFIRMED
                SUMMARY:Christmas Day
                END:VEVENT

                BEGIN:VEVENT
                DTSTART;VALUE=DATE:20260101
                DTEND;VALUE=DATE:20260102
                UID:20260101-new-years-day@www.mom.gov.sg
                SUMMARY:New Year's Day
                END:VEVENT
                END:VCALENDAR
                """;

        var holidays = parser.parse(ics.getBytes(StandardCharsets.UTF_8), ZoneId.of("Asia/Singapore"));

        assertThat(holidays).hasSize(2);
        assertThat(holidays).extracting(IcsHolidayParser.ParsedHoliday::date)
                .containsExactly(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 1, 1));
        assertThat(holidays).extracting(IcsHolidayParser.ParsedHoliday::name)
                .containsExactly("Christmas Day", "New Year's Day");
    }
}
