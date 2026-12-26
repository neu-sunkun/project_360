package com.uobkh.workflowplatform.decisiondefinition.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "decision_definition", schema = "application")
public class DecisionDefinitionEntity {
    @Id private UUID id;
    @Column(name = "decision_key", nullable = false, unique = true, length = 120) private String key;
    @Column(nullable = false, length = 200) private String name;
    @Column(length = 2000) private String description;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private DecisionStatus status;
    @Column(name = "latest_draft_version") private Integer latestDraftVersion;
    @Column(name = "latest_published_version") private Integer latestPublishedVersion;
    @Column(name = "created_by", nullable = false, length = 120) private String createdBy;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_by", nullable = false, length = 120) private String updatedBy;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version @Column(name = "lock_version", nullable = false) private long lockVersion;

    protected DecisionDefinitionEntity() { }

    public DecisionDefinitionEntity(UUID id, String key, String name, String description, String actor, Instant now) {
        this.id = id; this.key = key; this.name = name; this.description = description;
        this.status = DecisionStatus.DRAFT; this.latestDraftVersion = 1;
        this.createdBy = actor; this.createdAt = now; this.updatedBy = actor; this.updatedAt = now;
    }

    public void beginDraft(int version, String actor, Instant now) {
        latestDraftVersion = version; status = DecisionStatus.DRAFT; updatedBy = actor; updatedAt = now;
    }

    public void published(int version, String actor, Instant now) {
        latestPublishedVersion = version; latestDraftVersion = null; status = DecisionStatus.PUBLISHED;
        updatedBy = actor; updatedAt = now;
    }

    public UUID getId() { return id; }
    public String getKey() { return key; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public DecisionStatus getStatus() { return status; }
    public Integer getLatestDraftVersion() { return latestDraftVersion; }
    public Integer getLatestPublishedVersion() { return latestPublishedVersion; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getLockVersion() { return lockVersion; }
}
