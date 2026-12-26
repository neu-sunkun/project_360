package com.uobkh.workflowplatform.decisiondefinition.infrastructure;

import com.uobkh.workflowplatform.decisiondefinition.domain.DecisionVersionEntity;
import com.uobkh.workflowplatform.decisiondefinition.domain.DecisionVersionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DecisionVersionRepository extends JpaRepository<DecisionVersionEntity, UUID> {
    Optional<DecisionVersionEntity> findByDecisionDefinitionIdAndStatus(UUID id, DecisionVersionStatus status);
    Optional<DecisionVersionEntity> findByDecisionDefinitionIdAndVersion(UUID id, int version);
    List<DecisionVersionEntity> findAllByDecisionDefinitionIdOrderByVersionDesc(UUID id);
    Optional<DecisionVersionEntity> findByFlowableDecisionKey(String key);
    long deleteAllByDecisionDefinitionId(UUID id);
}
