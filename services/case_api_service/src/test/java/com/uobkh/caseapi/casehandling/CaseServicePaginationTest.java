package com.uobkh.caseapi.casehandling;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.time.LocalDate;
import com.uobkh.caseapi.common.ApiException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

class CaseServicePaginationTest {
    private static CaseService authorizedService(JdbcTemplate jdbc) {
        var service = new CaseService(jdbc, null, null, null, null, null);
        var access = org.mockito.Mockito.mock(com.uobkh.caseapi.access.CaseAccess.class);
        org.mockito.Mockito.when(access.scope()).thenReturn(new com.uobkh.caseapi.access.CaseAccess.Scope("fixture-admin", true, java.util.Set.of()));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "access", access);
        return service;
    }

    @Test
    void rejectsReversedCreatedDateRangesBeforeQueryingTheDatabase() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        assertThatThrownBy(() -> new CaseService(jdbc, null, null, null, null, null)
                .list(0, 25, "", LocalDate.of(2026, 10, 12), LocalDate.of(2026, 10, 11)))
                .isInstanceOf(ApiException.class).hasMessageContaining("start date must be on or before");
        verifyNoInteractions(jdbc);
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchesAllStoredCasesWithLiteralTextAndMatchingPageCount() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        String term = "PI_%'";
        when(jdbc.queryForObject(any(String.class), eq(Long.class), eq(term))).thenReturn(26L);
        when(jdbc.query(any(String.class), any(RowMapper.class), eq(term), eq(25), eq(25L))).thenReturn(List.of());
        var result = authorizedService(jdbc).list(1, 25, "  " + term + "  ");
        assertThat(result.totalElements()).isEqualTo(26);
        assertThat(result.totalPages()).isEqualTo(2);
        verify(jdbc).queryForObject(contains("strpos(lower(concat_ws"), eq(Long.class), eq(term));
        verify(jdbc).query(contains("ORDER BY c.created_at DESC, c.id DESC LIMIT ? OFFSET ?"),
                any(RowMapper.class), eq(term), eq(25), eq(25L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void listsOneStableDatabasePageAndReportsTheFullResultCount() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT COUNT(*) FROM business_case", Long.class)).thenReturn(6_078L);
        when(jdbc.query(any(String.class), any(RowMapper.class), eq(25), eq(25L))).thenReturn(List.of());
        CaseService service = authorizedService(jdbc);

        var result = service.list(1, 25);

        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(25);
        assertThat(result.totalElements()).isEqualTo(6_078);
        assertThat(result.totalPages()).isEqualTo(244);
        assertThat(result.first()).isFalse();
        assertThat(result.last()).isFalse();
        assertThat(result.items()).isEmpty();
        verify(jdbc).query(contains("ORDER BY c.created_at DESC, c.id DESC LIMIT ? OFFSET ?"),
                any(RowMapper.class), eq(25), eq(25L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void keepsTheOriginalArrayListContractForAlreadyLoadedClients() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(any(String.class), any(RowMapper.class))).thenReturn(List.of());
        CaseService service = authorizedService(jdbc);

        assertThat(service.listAll()).isEmpty();

        verify(jdbc).query(contains("ORDER BY c.created_at DESC, c.id DESC"), any(RowMapper.class));
    }
}
