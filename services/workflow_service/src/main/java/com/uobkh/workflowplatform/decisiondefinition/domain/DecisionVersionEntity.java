package com.uobkh.workflowplatform.decisiondefinition.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "decision_version", schema = "application")
public class DecisionVersionEntity {
    @Id private UUID id;
    @Column(name = "decision_definition_id", nullable = false) private UUID decisionDefinitionId;
    @Column(name = "version_number", nullable = false) private int version;
    @Column(name = "dmn_xml", nullable = false, columnDefinition = "TEXT") private String dmnXml;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private DecisionVersionStatus status;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "created_by", nullable = false, length = 120) private String createdBy;
    @Column(name = "published_at") private Instant publishedAt;
    @Column(name = "published_by", length = 120) private String publishedBy;
    @Column(name = "flowable_deployment_id", length = 128) private String flowableDeploymentId;
    @Column(name = "flowable_decision_id", length = 128) private String flowableDecisionId;
    @Column(name = "flowable_decision_key", length = 160) private String flowableDecisionKey;
    @Version @Column(name = "lock_version", nullable = false) private long lockVersion;

    protected DecisionVersionEntity() { }

    public DecisionVersionEntity(UUID id, UUID definitionId, int version, String dmnXml, String actor, Instant now) {
        this.id = id; this.decisionDefinitionId = definitionId; this.version = version; this.dmnXml = dmnXml;
        this.status = DecisionVersionStatus.DRAFT; this.createdAt = now; this.createdBy = actor;
    }

    public void updateDraft(String xml) {
        if (status != DecisionVersionStatus.DRAFT) throw new IllegalStateException("Published decision versions are immutable");
        dmnXml = xml;
    }

    public void publish(String deploymentId, String decisionId, String decisionKey, String actor, Instant now) {
        if (status != DecisionVersionStatus.DRAFT) throw new IllegalStateException("Published decision versions are immutable");
        status = DecisionVersionStatus.PUBLISHED; flowableDeploymentId = deploymentId;
        flowableDecisionId = decisionId; flowableDecisionKey = decisionKey; publishedBy = actor; publishedAt = now;
    }

    public UUID getId() { return id; }
    public void draftAuthor(String actor,Instant createdAt) {
        if(status!=DecisionVersionStatus.DRAFT)throw new IllegalStateException("Published decision versions are immutable");
        this.createdBy=actor;this.createdAt=createdAt;
    }
    public UUID getDecisionDefinitionId() { return decisionDefinitionId; }
    public int getVersion() { return version; }
    public String getDmnXml() { return dmnXml; }
    public DecisionVersionStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getPublishedAt() { return publishedAt; }
    public String getPublishedBy() { return publishedBy; }
    public String getFlowableDeploymentId() { return flowableDeploymentId; }
    public String getFlowableDecisionId() { return flowableDecisionId; }
    public String getFlowableDecisionKey() { return flowableDecisionKey; }
    public long getLockVersion() { return lockVersion; }
}
