package com.uobkh.workflowplatform.workflowdefinition.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_definition", schema = "application")
public class WorkflowDefinitionEntity {

    @Id
    private UUID id;

    @Column(name = "workflow_key", nullable = false, unique = true, length = 120)
    private String key;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "workflow_type", nullable = false, length = 20)
    private WorkflowType workflowType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WorkflowStatus status;

    @Column(name = "latest_draft_version")
    private Integer latestDraftVersion;

    @Column(name = "latest_published_version")
    private Integer latestPublishedVersion;

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_by", nullable = false, length = 120)
    private String updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "lock_version", nullable = false)
    private long lockVersion;

    protected WorkflowDefinitionEntity() {
    }

    public WorkflowDefinitionEntity(UUID id, String key, String name, String description,
                                    WorkflowType workflowType, String actor, Instant now) {
        this.id = id;
        this.key = key;
        this.name = name;
        this.description = description;
        this.workflowType = workflowType;
        this.status = WorkflowStatus.DRAFT;
        this.latestDraftVersion = 1;
        this.createdBy = actor;
        this.createdAt = now;
        this.updatedBy = actor;
        this.updatedAt = now;
    }

    public void updateMetadata(String name, String description, String actor, Instant now) {
        this.name = name;
        this.description = description;
        this.updatedBy = actor;
        this.updatedAt = now;
    }

    public void beginDraft(int version, String actor, Instant now) {
        this.latestDraftVersion = version;
        this.status = WorkflowStatus.DRAFT;
        this.updatedBy = actor;
        this.updatedAt = now;
    }

    public void published(int version, String actor, Instant now) {
        this.latestPublishedVersion = version;
        this.latestDraftVersion = null;
        this.status = WorkflowStatus.PUBLISHED;
        this.updatedBy = actor;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public String getKey() { return key; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public WorkflowType getWorkflowType() { return workflowType; }
    public WorkflowStatus getStatus() { return status; }
    public Integer getLatestDraftVersion() { return latestDraftVersion; }
    public Integer getLatestPublishedVersion() { return latestPublishedVersion; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public String getUpdatedBy() { return updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getLockVersion() { return lockVersion; }
}

