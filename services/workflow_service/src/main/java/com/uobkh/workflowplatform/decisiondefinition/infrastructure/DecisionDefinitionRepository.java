package com.uobkh.workflowplatform.decisiondefinition.infrastructure;

import com.uobkh.workflowplatform.decisiondefinition.domain.DecisionDefinitionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface DecisionDefinitionRepository extends JpaRepository<DecisionDefinitionEntity, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select d from DecisionDefinitionEntity d where d.id = :id")
    Optional<DecisionDefinitionEntity> findLockedById(@org.springframework.data.repository.query.Param("id") UUID id);
    boolean existsByKey(String key);
    Optional<DecisionDefinitionEntity> findByKey(String key);
}
