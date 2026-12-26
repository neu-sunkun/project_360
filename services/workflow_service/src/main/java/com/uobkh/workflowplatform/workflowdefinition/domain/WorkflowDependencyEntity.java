package com.uobkh.workflowplatform.workflowdefinition.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_dependency", schema = "application")
public class WorkflowDependencyEntity {

    @Id
    private UUID id;

    @Column(name = "parent_workflow_definition_id", nullable = false)
    private UUID parentWorkflowDefinitionId;

    @Column(name = "parent_workflow_version", nullable = false)
    private int parentWorkflowVersion;

    @Column(name = "call_activity_element_id", nullable = false, length = 128)
    private String callActivityElementId;

    @Column(name = "child_workflow_definition_id", nullable = false)
    private UUID childWorkflowDefinitionId;

    @Column(name = "child_workflow_version", nullable = false)
    private int childWorkflowVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected WorkflowDependencyEntity() {
    }

    public WorkflowDependencyEntity(UUID id, UUID parentWorkflowDefinitionId, int parentWorkflowVersion,
                                    String callActivityElementId, UUID childWorkflowDefinitionId,
                                    int childWorkflowVersion, Instant createdAt) {
        this.id = id;
        this.parentWorkflowDefinitionId = parentWorkflowDefinitionId;
        this.parentWorkflowVersion = parentWorkflowVersion;
        this.callActivityElementId = callActivityElementId;
        this.childWorkflowDefinitionId = childWorkflowDefinitionId;
        this.childWorkflowVersion = childWorkflowVersion;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getParentWorkflowDefinitionId() { return parentWorkflowDefinitionId; }
    public int getParentWorkflowVersion() { return parentWorkflowVersion; }
    public String getCallActivityElementId() { return callActivityElementId; }
    public UUID getChildWorkflowDefinitionId() { return childWorkflowDefinitionId; }
    public int getChildWorkflowVersion() { return childWorkflowVersion; }
    public Instant getCreatedAt() { return createdAt; }
}

