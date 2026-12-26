package com.uobkh.workflowplatform.workflowdefinition.infrastructure;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDependencyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WorkflowDependencyRepository extends JpaRepository<WorkflowDependencyEntity, UUID> {
    List<WorkflowDependencyEntity> findAllByParentWorkflowDefinitionId(UUID parentWorkflowDefinitionId);
    List<WorkflowDependencyEntity> findAllByParentWorkflowDefinitionIdAndParentWorkflowVersion(
            UUID parentWorkflowDefinitionId, int parentWorkflowVersion);
}

