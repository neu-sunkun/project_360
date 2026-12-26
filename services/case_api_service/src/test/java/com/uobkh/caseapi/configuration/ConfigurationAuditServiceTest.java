package com.uobkh.caseapi.configuration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConfigurationAuditServiceTest {
    @Test
    @SuppressWarnings("unchecked")
    void returnsOneStableAuditPageForTheRequestedConfiguration() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT COUNT(*) FROM request_type WHERE id=?", Integer.class, 7L))
                .thenReturn(1);
        when(jdbc.queryForObject(
                "SELECT COUNT(*) FROM configuration_audit WHERE request_type_id=?", Long.class, 7L))
                .thenReturn(51L);
        when(jdbc.query(any(String.class), any(RowMapper.class), eq(7L), eq(25), eq(25L)))
                .thenReturn(List.of());
        ConfigurationService service = new ConfigurationService(
                jdbc, null, new ObjectMapper(), Clock.systemUTC());

        var result = service.auditHistory(7, 1, 25);

        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(25);
        assertThat(result.totalElements()).isEqualTo(51);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.first()).isFalse();
        assertThat(result.last()).isFalse();
        assertThat(result.items()).isEmpty();
        verify(jdbc).query(contains("ORDER BY changed_at DESC, id DESC"),
                any(RowMapper.class), eq(7L), eq(25), eq(25L));
    }
}
