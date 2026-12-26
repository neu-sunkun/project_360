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
@Table(name = "workflow_version", schema = "application")
public class WorkflowVersionEntity {

    @Id
    private UUID id;

    @Column(name = "workflow_definition_id", nullable = false)
    private UUID workflowDefinitionId;

    @Column(name = "version_number", nullable = false)
    private int version;

    @Column(name = "bpmn_xml", nullable = false, columnDefinition = "TEXT")
    private String bpmnXml;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WorkflowVersionStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_by", length = 120)
    private String publishedBy;

    @Column(name = "flowable_deployment_id", length = 128)
    private String flowableDeploymentId;

    @Column(name = "flowable_process_definition_id", length = 128)
    private String flowableProcessDefinitionId;

    @Version
    @Column(name = "lock_version", nullable = false)
    private long lockVersion;

    protected WorkflowVersionEntity() {
    }

    public WorkflowVersionEntity(UUID id, UUID workflowDefinitionId, int version, String bpmnXml,
                                 String actor, Instant now) {
        this.id = id;
        this.workflowDefinitionId = workflowDefinitionId;
        this.version = version;
        this.bpmnXml = bpmnXml;
        this.status = WorkflowVersionStatus.DRAFT;
        this.createdAt = now;
        this.createdBy = actor;
    }

    public void updateDraft(String bpmnXml) {
        if (status != WorkflowVersionStatus.DRAFT) {
            throw new IllegalStateException("Published workflow versions are immutable");
        }
        this.bpmnXml = bpmnXml;
    }

    public void publish(String deploymentId, String processDefinitionId, String actor, Instant now) {
        if (status != WorkflowVersionStatus.DRAFT) {
            throw new IllegalStateException("Published workflow versions are immutable");
        }
        status = WorkflowVersionStatus.PUBLISHED;
        flowableDeploymentId = deploymentId;
        flowableProcessDefinitionId = processDefinitionId;
        publishedBy = actor;
        publishedAt = now;
    }

    public void draftAuthor(String actor,Instant createdAt) {
        if(status!=WorkflowVersionStatus.DRAFT)throw new IllegalStateException("Published workflow versions are immutable");
        this.createdBy=actor;this.createdAt=createdAt;
    }

    public UUID getId() { return id; }
    public UUID getWorkflowDefinitionId() { return workflowDefinitionId; }
    public int getVersion() { return version; }
    public String getBpmnXml() { return bpmnXml; }
    public WorkflowVersionStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getPublishedAt() { return publishedAt; }
    public String getPublishedBy() { return publishedBy; }
    public String getFlowableDeploymentId() { return flowableDeploymentId; }
    public String getFlowableProcessDefinitionId() { return flowableProcessDefinitionId; }
    public long getLockVersion() { return lockVersion; }
}
