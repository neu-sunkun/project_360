package com.uobkh.workflowplatform.workflowdefinition.infrastructure;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDefinitionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowStatus;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkflowDefinitionRepository extends JpaRepository<WorkflowDefinitionEntity, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select d from WorkflowDefinitionEntity d where d.id = :id")
    Optional<WorkflowDefinitionEntity> findLockedById(@org.springframework.data.repository.query.Param("id") UUID id);
    boolean existsByKey(String key);
    Optional<WorkflowDefinitionEntity> findByKey(String key);
    List<WorkflowDefinitionEntity> findAllByWorkflowType(WorkflowType workflowType);
    List<WorkflowDefinitionEntity> findAllByStatus(WorkflowStatus status);
    List<WorkflowDefinitionEntity> findAllByWorkflowTypeAndStatus(WorkflowType workflowType, WorkflowStatus status);
}

