package com.uobkh.workflowplatform.workflowdefinition.api;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDefinitionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkflowCatalogControllerTest {

    @Test
    void includesPublishedMainVersionWhenDefinitionAlsoHasANewerDraft() {
        WorkflowDefinitionRepository repository = mock(WorkflowDefinitionRepository.class);
        WorkflowDefinitionEntity definition = new WorkflowDefinitionEntity(UUID.randomUUID(), "contract",
                "Contract workflow", null, WorkflowType.MAIN, "test", Instant.now());
        definition.published(3, "test", Instant.now());
        definition.beginDraft(4, "test", Instant.now());
        when(repository.findAllByWorkflowType(WorkflowType.MAIN)).thenReturn(List.of(definition));

        List<WorkflowCatalogItemResponse> result = new WorkflowCatalogController(repository)
                .publishedMainWorkflows();

        assertThat(result).singleElement().satisfies(item -> {
            assertThat(item.workflowKey()).isEqualTo("contract");
            assertThat(item.version()).isEqualTo(3);
        });
    }
}
