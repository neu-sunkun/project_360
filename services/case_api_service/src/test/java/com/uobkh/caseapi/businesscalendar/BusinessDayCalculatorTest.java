package com.uobkh.caseapi.businesscalendar;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessDayCalculatorTest {
    private final BusinessDayCalculator calculator = new BusinessDayCalculator();

    @Test
    void excludesWeekendsAndPublishedHolidayExceptions() {
        LocalDate start = LocalDate.of(2026, 12, 24);
        Map<LocalDate, BusinessDayCalculator.DayRule> exceptions = Map.of(
                LocalDate.of(2026, 12, 25), new BusinessDayCalculator.DayRule(false, "Christmas Day"));

        BusinessDayCalculator.Result result = calculator.addBusinessDays(start, 2,
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY), exceptions);

        assertThat(result.date()).isEqualTo(LocalDate.of(2026, 12, 29));
        assertThat(result.excludedDates()).extracting(BusinessCalendarDtos.ExcludedDate::date)
                .containsExactly(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 26),
                        LocalDate.of(2026, 12, 27));
    }

    @Test
    void workingDayOverrideCanOpenAWeekend() {
        LocalDate saturday = LocalDate.of(2026, 9, 26);
        Map<LocalDate, BusinessDayCalculator.DayRule> exceptions = Map.of(
                saturday, new BusinessDayCalculator.DayRule(true, "Replacement working day"));

        BusinessDayCalculator.Result result = calculator.addBusinessDays(
                LocalDate.of(2026, 9, 25), 1, Set.of(DayOfWeek.MONDAY), exceptions);

        assertThat(result.date()).isEqualTo(saturday);
        assertThat(result.excludedDates()).isEmpty();
    }

    @Test
    void zeroBusinessDaysKeepsTheStartDate() {
        BusinessDayCalculator.Result result = calculator.addBusinessDays(
                LocalDate.of(2026, 9, 27), 0, Set.of(DayOfWeek.MONDAY), Map.of());

        assertThat(result.date()).isEqualTo(LocalDate.of(2026, 9, 27));
    }
}
