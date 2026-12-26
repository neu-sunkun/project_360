package com.uobkh.caseapi.casehandling;

import com.uobkh.caseapi.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.sql.Timestamp;

@Component
public class CaseNumberAllocator {
    private static final DateTimeFormatter PERIOD = DateTimeFormatter.ofPattern("yyyyMM");
    private final JdbcTemplate jdbc;

    public CaseNumberAllocator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String next(long schemeId, String prefix, LocalDate date, Instant now) {
        Long value = jdbc.queryForObject("""
                INSERT INTO case_number_counter(numbering_scheme_id, counter_year, current_value, updated_at)
                VALUES (?, ?, 1, ?)
                ON CONFLICT (numbering_scheme_id, counter_year)
                DO UPDATE SET current_value = case_number_counter.current_value + 1, updated_at = EXCLUDED.updated_at
                RETURNING current_value
                """, Long.class, schemeId, date.getYear(), Timestamp.from(now));
        if (value == null || value > 9_999_999L) {
            throw new ApiException(HttpStatus.CONFLICT, "CASE_NUMBER_SEQUENCE_EXHAUSTED",
                    "The configured case number sequence has been exhausted for this year");
        }
        return prefix + "-" + PERIOD.format(date) + "-" + String.format("%07d", value);
    }
}
