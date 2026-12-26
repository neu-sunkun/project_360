package com.uobkh.workflowplatform.delegation;

import java.util.*;
import org.flowable.engine.HistoryService;
import org.flowable.engine.history.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DelegationExecutionContextTest {
    @Test void resolvesBatchChildrenToNativeCaseRootsWithoutGuessingFromKeys(){
        HistoryService history=mock(HistoryService.class);
        HistoricProcessInstanceQuery query=mock(HistoricProcessInstanceQuery.class);
        var child=mock(HistoricProcessInstance.class);when(child.getId()).thenReturn("child");when(child.getSuperProcessInstanceId()).thenReturn("root");
        var root=mock(HistoricProcessInstance.class);when(root.getId()).thenReturn("root");when(root.getReferenceType()).thenReturn("CASE");when(root.getReferenceId()).thenReturn("123");when(root.getBusinessKey()).thenReturn("FIXTURE-CASE");
        var api=mock(HistoricProcessInstance.class);when(api.getId()).thenReturn("api");when(api.getReferenceType()).thenReturn("API");when(api.getBusinessKey()).thenReturn("FIXTURE-CASE");
        when(history.createHistoricProcessInstanceQuery()).thenReturn(query);when(query.processInstanceIds(anySet())).thenReturn(query);
        when(query.list()).thenReturn(List.of(child,api),List.of(root));
        var result=new DelegationExecutionContext(history).resolveAll(Set.of("child","api","missing"));
        assertThat(result.get("child").rootId()).isEqualTo("root");assertThat(result.get("child").caseNumber()).isEqualTo("FIXTURE-CASE");
        assertThat(result.get("api").caseNumber()).isNull();assertThat(result.get("missing").origin()).isEqualTo("UNKNOWN");
        verify(query).processInstanceIds(Set.of("child","api","missing"));verify(query).processInstanceIds(Set.of("root"));
    }
    @Test void emptyBatchDoesNotQueryHistory(){
        var history=mock(HistoryService.class);
        assertThat(new DelegationExecutionContext(history).resolveAll(Set.of())).isEmpty();verifyNoInteractions(history);
    }
}
