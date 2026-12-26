package com.uobkh.workflowplatform.workflowdefinition.infrastructure;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface WorkflowVersionRepository extends JpaRepository<WorkflowVersionEntity, UUID> {
    List<WorkflowVersionEntity> findAllByWorkflowDefinitionIdOrderByVersionDesc(UUID workflowDefinitionId);
    Optional<WorkflowVersionEntity> findByWorkflowDefinitionIdAndVersion(UUID workflowDefinitionId, int version);
    Optional<WorkflowVersionEntity> findByWorkflowDefinitionIdAndStatus(UUID workflowDefinitionId, WorkflowVersionStatus status);
    Optional<WorkflowVersionEntity> findByFlowableProcessDefinitionId(String processDefinitionId);
    List<WorkflowVersionEntity> findAllByFlowableProcessDefinitionIdIn(Collection<String> processDefinitionIds);
    long deleteAllByWorkflowDefinitionId(UUID workflowDefinitionId);
}
