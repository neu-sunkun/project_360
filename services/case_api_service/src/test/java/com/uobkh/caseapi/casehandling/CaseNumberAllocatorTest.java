package com.uobkh.caseapi.casehandling;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.sql.Timestamp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CaseNumberAllocatorTest {

    @Test
    void formatsPrefixYearMonthAndSevenDigitSequence() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Instant now = Instant.parse("2026-09-16T00:00:00Z");
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(42L), eq(2026), eq(Timestamp.from(now))))
                .thenReturn(19L);

        String number = new CaseNumberAllocator(jdbc)
                .next(42L, "CTR", LocalDate.of(2026, 9, 16), now);

        assertThat(number).isEqualTo("CTR-202609-0000019");
        verify(jdbc).queryForObject(anyString(), eq(Long.class), eq(42L), eq(2026), eq(Timestamp.from(now)));
    }

    @Test
    void counterKeyUsesYearNotMonth() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Instant now = Instant.parse("2026-10-01T00:00:00Z");
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(7L), eq(2026), eq(Timestamp.from(now))))
                .thenReturn(2L);

        String number = new CaseNumberAllocator(jdbc)
                .next(7L, "OPS", LocalDate.of(2026, 10, 1), now);

        assertThat(number).isEqualTo("OPS-202610-0000002");
    }
}
