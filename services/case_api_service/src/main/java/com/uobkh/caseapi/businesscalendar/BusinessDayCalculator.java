package com.uobkh.caseapi.businesscalendar;

import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.ExcludedDate;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class BusinessDayCalculator {
    private static final int MAX_SEARCH_DAYS = 100_000;

    Result addBusinessDays(LocalDate startDate, int businessDays, Set<DayOfWeek> workingDays,
                           Map<LocalDate, DayRule> exceptions) {
        if (businessDays == 0) return new Result(startDate, List.of());
        LocalDate current = startDate;
        int remaining = businessDays;
        int inspected = 0;
        List<ExcludedDate> excluded = new ArrayList<>();
        while (remaining > 0) {
            current = current.plusDays(1);
            if (++inspected > MAX_SEARCH_DAYS) {
                throw new IllegalStateException("Could not resolve a business date within the safety limit");
            }
            DayRule exception = exceptions.get(current);
            boolean working = exception != null ? exception.workingDay() : workingDays.contains(current.getDayOfWeek());
            if (working) {
                remaining--;
            } else {
                String reason = exception != null ? exception.name()
                        : current.getDayOfWeek().toString().replace('_', ' ');
                excluded.add(new ExcludedDate(current, reason));
            }
        }
        return new Result(current, excluded);
    }

    record DayRule(boolean workingDay, String name) { }
    record Result(LocalDate date, List<ExcludedDate> excludedDates) { }
}
