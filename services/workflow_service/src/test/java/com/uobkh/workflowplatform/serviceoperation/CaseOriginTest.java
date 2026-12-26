package com.uobkh.workflowplatform.serviceoperation;

import com.uobkh.workflowplatform.executionhistory.ExecutionContext;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.mockito.ArgumentMatchers.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CaseOriginTest {
    private final ExecutionContextResolver contexts = mock(ExecutionContextResolver.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final CaseOrigin origin = new CaseOrigin(contexts, jdbc);

    @Test void readsOriginFromRootProcess() {
        var context = mock(ExecutionContext.class);
        when(contexts.resolve("child")).thenReturn(context);
        when(context.rootProcessInstanceId()).thenReturn("root");
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<CaseOrigin.Origin>>any(), eq("root")))
                .thenReturn(List.of(new CaseOrigin.Origin("pif-service", "PIF")));
        assertThat(origin.of("child")).isEqualTo(new CaseOrigin.Origin("pif-service", "PIF"));
    }

    @Test void missingVariablesMeanInternal() {
        var context = mock(ExecutionContext.class);
        when(contexts.resolve("root")).thenReturn(context);
        when(context.rootProcessInstanceId()).thenReturn("root");
        assertThat(origin.of("root").external()).isFalse();
    }
}
