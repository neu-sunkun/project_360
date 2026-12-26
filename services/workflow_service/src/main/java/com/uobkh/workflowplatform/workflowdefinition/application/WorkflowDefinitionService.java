package com.uobkh.workflowplatform.workflowdefinition.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditAction;
import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditType;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.CopyWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.PublishedReusableVersionResponse;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.UpdateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.ValidationIssueResponse;
import com.uobkh.workflowplatform.workflowdefinition.api.ValidationResponse;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowDefinitionResponse;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowDetailResponse;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowVersionResponse;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDefinitionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDependencyEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowStatus;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDependencyRepository;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowVersionRepository;
import com.uobkh.workflowplatform.workflowexecution.api.CaseWorkflowVersionResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class WorkflowDefinitionService {
    private static final int MAX_CASE_WORKFLOW_DEPTH = 64;

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.simple.JdbcClient authoringJdbc;

    private final WorkflowDefinitionRepository definitionRepository;
    private final WorkflowVersionRepository versionRepository;
    private final WorkflowDependencyRepository dependencyRepository;
    private final BlankBpmnFactory blankBpmnFactory;
    private final WorkflowBpmnService bpmnService;
    private final WorkflowValidationService validationService;
    private final FlowableWorkflowAdapter flowableAdapter;
    private final DefinitionAuditService auditService;
    private final Clock clock;
    private final WorkflowDependencyReview review;

    public WorkflowDefinitionService(WorkflowDefinitionRepository definitionRepository,
                                     WorkflowVersionRepository versionRepository,
                                     WorkflowDependencyRepository dependencyRepository,
                                     BlankBpmnFactory blankBpmnFactory,
                                     WorkflowBpmnService bpmnService,
                                     WorkflowValidationService validationService,
                                     FlowableWorkflowAdapter flowableAdapter,
                                     DefinitionAuditService auditService,
                                     Clock clock, WorkflowDependencyReview review) {
        this.definitionRepository = definitionRepository;
        this.versionRepository = versionRepository;
        this.dependencyRepository = dependencyRepository;
        this.blankBpmnFactory = blankBpmnFactory;
        this.bpmnService = bpmnService;
        this.validationService = validationService;
        this.flowableAdapter = flowableAdapter;
        this.auditService = auditService;
        this.clock = clock;
        this.review = review;
    }

    @Transactional
    public WorkflowDetailResponse create(CreateWorkflowRequest request, String actor) {
        UUID definitionId = UUID.randomUUID();
        String key = request.key() == null ? generatedKey(request.name(), definitionId) : request.key();
        com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions.requirePublicKey(key);
        if (definitionRepository.existsByKey(key)) {
            throw new ApiException(HttpStatus.CONFLICT, "WORKFLOW_KEY_EXISTS",
                    "Workflow key " + key + " already exists");
        }
        Instant now = clock.instant();
        WorkflowDefinitionEntity definition = new WorkflowDefinitionEntity(definitionId, key,
                request.name(), request.description(), request.workflowType(), actor, now);
        WorkflowVersionEntity draft = new WorkflowVersionEntity(UUID.randomUUID(), definitionId, 1,
                blankBpmnFactory.create(key, request.name()), actor, now);
        definitionRepository.save(definition);
        versionRepository.save(draft);
        versionRepository.flush();
        auditService.record(DefinitionAuditType.WORKFLOW, definitionId, definition.getKey(), 1,
                DefinitionAuditAction.CREATED, actor, "Workflow definition created",
                Map.of("name", definition.getName(), "workflowType", definition.getWorkflowType().name(),
                        "contentSha256", DefinitionAuditService.contentSha256(draft.getBpmnXml())));
        return new WorkflowDetailResponse(toResponse(definition), toResponse(draft));
    }

    @Transactional
    public WorkflowDetailResponse copy(UUID sourceId, CopyWorkflowRequest request, String actor) {
        WorkflowDefinitionEntity source = definition(sourceId);
        WorkflowVersionEntity sourceVersion = versionRepository
                .findByWorkflowDefinitionIdAndStatus(sourceId, WorkflowVersionStatus.DRAFT)
                .orElseGet(() -> {
                    if (source.getLatestPublishedVersion() == null) {
                        throw WorkflowExceptions.invalidState("Workflow has no version that can be copied");
                    }
                    return version(sourceId, source.getLatestPublishedVersion());
                });

        String name = request.name().trim();
        String key = copyKey(source.getKey());
        Instant now = clock.instant();
        UUID definitionId = UUID.randomUUID();
        WorkflowDefinitionEntity copy = new WorkflowDefinitionEntity(definitionId, key, name,
                source.getDescription(), source.getWorkflowType(), actor, now);
        WorkflowVersionEntity draft = new WorkflowVersionEntity(UUID.randomUUID(), definitionId, 1,
                bpmnService.copyForDefinition(sourceVersion.getBpmnXml(), key, name), actor, now);
        definitionRepository.save(copy);
        versionRepository.save(draft);
        versionRepository.flush();
        auditService.record(DefinitionAuditType.WORKFLOW, definitionId, copy.getKey(), 1,
                DefinitionAuditAction.COPIED, actor, "Workflow definition copied",
                Map.of("name", copy.getName(), "sourceDefinitionId", sourceId.toString(),
                        "sourceDefinitionKey", source.getKey(), "sourceVersion", sourceVersion.getVersion(),
                        "contentSha256", DefinitionAuditService.contentSha256(draft.getBpmnXml())));
        return new WorkflowDetailResponse(toResponse(copy), toResponse(draft));
    }

    @Transactional(readOnly = true)
    public List<WorkflowDefinitionResponse> list(WorkflowType type, WorkflowStatus status) {
        List<WorkflowDefinitionEntity> definitions;
        if (type != null && status != null) {
            definitions = definitionRepository.findAllByWorkflowTypeAndStatus(type, status);
        } else if (type != null) {
            definitions = definitionRepository.findAllByWorkflowType(type);
        } else if (status != null) {
            definitions = definitionRepository.findAllByStatus(status);
        } else {
            definitions = definitionRepository.findAll();
        }
        return definitions.stream().map(this::toResponse)
                .sorted(Comparator.comparingInt((WorkflowDefinitionResponse d) -> d.needsReview() ? 0 : d.latestDraftVersion()!=null ? 1 : 2)
                        .thenComparing(WorkflowDefinitionResponse::updatedAt,Comparator.reverseOrder()).thenComparing(WorkflowDefinitionResponse::id))
                .toList();
    }

    @Transactional(readOnly = true)
    public WorkflowDetailResponse get(UUID id) {
        WorkflowDefinitionEntity definition = definition(id);
        WorkflowVersionResponse draft = versionRepository
                .findByWorkflowDefinitionIdAndStatus(id, WorkflowVersionStatus.DRAFT)
                .map(this::toResponse)
                .orElse(null);
        return new WorkflowDetailResponse(toResponse(definition), draft);
    }

    @Transactional
    public WorkflowDefinitionResponse update(UUID id, UpdateWorkflowRequest request, String actor) {
        WorkflowDefinitionEntity definition = lockedDefinition(id);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("previousName", definition.getName());
        details.put("newName", request.name());
        details.put("previousDescription", definition.getDescription());
        details.put("newDescription", request.description());
        definition.updateMetadata(request.name(), request.description(), actor, clock.instant());
        auditService.record(DefinitionAuditType.WORKFLOW, id, definition.getKey(),
                definition.getLatestDraftVersion(), DefinitionAuditAction.METADATA_UPDATED, actor,
                "Workflow metadata updated", details);
        return toResponse(definition);
    }

    @Transactional
    public void delete(UUID id) {
        delete(id, "system");
    }

    @Transactional
    public void delete(UUID id, String actor) {
        WorkflowDefinitionEntity definition = lockedDefinition(id);
        if(authoringJdbc.sql("SELECT count(*) FROM application.authoring_draft WHERE definition_type='WORKFLOW' AND definition_id=:id").param("id",id).query(Long.class).single()>0)
            throw new ApiException(HttpStatus.CONFLICT,"AUTHORING_HISTORY_PROTECTED","Archive your personal draft instead; saved authoring history must remain accessible");
        if (definition.getLatestPublishedVersion() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "PUBLISHED_WORKFLOW_DELETE_NOT_ALLOWED",
                    "Published workflows cannot be deleted because runtime history and pinned references must remain valid");
        }
        auditService.record(DefinitionAuditType.WORKFLOW, id, definition.getKey(),
                definition.getLatestDraftVersion(), DefinitionAuditAction.DELETED, actor,
                "Draft workflow definition deleted", Map.of("name", definition.getName()));
        versionRepository.deleteAllByWorkflowDefinitionId(id);
        definitionRepository.delete(definition);
    }

    @Transactional
    public WorkflowVersionResponse createDraft(UUID id, String actor) {
        WorkflowDefinitionEntity definition = lockedDefinition(id);
        var existing = versionRepository.findByWorkflowDefinitionIdAndStatus(id, WorkflowVersionStatus.DRAFT);
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }
        Integer publishedVersion = definition.getLatestPublishedVersion();
        if (publishedVersion == null) {
            throw WorkflowExceptions.invalidState("Workflow has no source version for a new draft");
        }
        WorkflowVersionEntity published = version(id, publishedVersion);
        int nextVersion = publishedVersion + 1;
        Instant now = clock.instant();
        WorkflowVersionEntity draft = new WorkflowVersionEntity(UUID.randomUUID(), id, nextVersion,
                published.getBpmnXml(), actor, now);
        versionRepository.save(draft);
        definition.beginDraft(nextVersion, actor, now);
        auditService.record(DefinitionAuditType.WORKFLOW, id, definition.getKey(), nextVersion,
                DefinitionAuditAction.DRAFT_CREATED, actor, "Workflow draft created",
                Map.of("sourceVersion", publishedVersion,
                        "contentSha256", DefinitionAuditService.contentSha256(draft.getBpmnXml())));
        return toResponse(draft);
    }

    @Transactional(readOnly = true)
    public WorkflowVersionResponse getDraft(UUID id) {
        definition(id);
        return versionRepository.findByWorkflowDefinitionIdAndStatus(id, WorkflowVersionStatus.DRAFT)
                .map(this::toResponse)
                .orElseThrow(() -> WorkflowExceptions.noDraft(id));
    }

    @Transactional
    public WorkflowVersionResponse saveDraft(UUID id, SaveDraftRequest request) {
        return saveDraft(id, request, "system");
    }

    @Transactional
    public WorkflowVersionResponse saveDraft(UUID id, SaveDraftRequest request, String actor) {
        WorkflowDefinitionEntity definition = lockedDefinition(id);
        WorkflowVersionEntity draft = draft(id);
        if (draft.getLockVersion() != request.lockVersion()) {
            throw new ApiException(HttpStatus.CONFLICT, "DRAFT_CONCURRENTLY_MODIFIED",
                    "The draft was changed by another session; reload before saving");
        }
        review.claim(id);
        draft.updateDraft(request.bpmnXml());
        versionRepository.flush();
        auditService.record(DefinitionAuditType.WORKFLOW, id, definition.getKey(), draft.getVersion(),
                DefinitionAuditAction.DRAFT_SAVED, actor, "Workflow draft saved",
                Map.of("contentSha256", DefinitionAuditService.contentSha256(request.bpmnXml()),
                        "lockVersion", draft.getLockVersion()));
        review.reconcile(id);
        return toResponse(draft);
    }

    @Transactional(readOnly = true)
    public ValidationResponse validate(UUID id) {
        WorkflowDefinitionEntity definition = definition(id);
        WorkflowValidationService.ValidationResult result = validationService.validate(definition, draft(id));
        return new ValidationResponse(result.valid(), result.issues().stream()
                .map(issue -> new ValidationIssueResponse(issue.code(), issue.message(), issue.elementId()))
                .toList());
    }

    @Transactional
    public WorkflowVersionResponse publish(UUID id, String actor) {
        return publish(id,actor,null);
    }

    @Transactional
    public WorkflowVersionResponse publish(UUID id, String actor, WorkflowDependencyReview.PublishRequest request) {
        WorkflowDefinitionEntity definition = lockedDefinition(id);
        WorkflowVersionEntity draft = draft(id);
        WorkflowValidationService.ValidationResult validation = validationService.validate(definition, draft);
        if (!validation.valid()) {
            String message = validation.issues().stream()
                    .map(ValidationIssue::message)
                    .collect(java.util.stream.Collectors.joining("; "));
            throw WorkflowExceptions.validation(message);
        }

        review.checkPublish(id,draft,request);
        FlowableWorkflowAdapter.DeploymentResult deployed = flowableAdapter.deploy(
                definition.getKey(), draft.getVersion(), validation.preparedBpmn().executableXml());
        Instant now = clock.instant();
        draft.publish(deployed.deploymentId(), deployed.processDefinitionId(), actor, now);
        definition.published(draft.getVersion(), actor, now);
        List<WorkflowDependencyEntity> dependencies = validation.preparedBpmn().reusableReferences().stream()
                .map(reference -> new WorkflowDependencyEntity(UUID.randomUUID(), definition.getId(),
                        draft.getVersion(), reference.callActivityElementId(), reference.childWorkflowDefinitionId(),
                        reference.childWorkflowVersion(), now))
                .toList();
        dependencyRepository.saveAll(dependencies);
        versionRepository.flush();
        if (definition.getWorkflowType()==WorkflowType.REUSABLE) review.capturePublication("REUSABLE",id,draft.getVersion());
        auditService.record(DefinitionAuditType.WORKFLOW, id, definition.getKey(), draft.getVersion(),
                DefinitionAuditAction.PUBLISHED, actor, "Workflow version published",
                Map.of("flowableProcessDefinitionId", deployed.processDefinitionId(),
                        "contentSha256", DefinitionAuditService.contentSha256(draft.getBpmnXml())));
        return toResponse(draft);
    }

    @Transactional(readOnly = true)
    public List<WorkflowVersionResponse> versions(UUID id) {
        definition(id);
        return versionRepository.findAllByWorkflowDefinitionIdOrderByVersionDesc(id).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public WorkflowVersionResponse versionResponse(UUID id, int version) {
        definition(id);
        return toResponse(version(id, version));
    }

    @Transactional(readOnly = true)
    public CaseWorkflowVersionResponse caseVersion(String processDefinitionId, UUID definitionId, int version) {
        var root = versionRepository.findByFlowableProcessDefinitionId(processDefinitionId)
                .filter(this::isDeployedVersion)
                .orElseThrow(() -> WorkflowExceptions.versionNotFound(definitionId, version));
        record Pin(UUID definitionId, int version) { }
        record Reference(Pin pin, int depth) { }
        var rootPin = new Pin(root.getWorkflowDefinitionId(), root.getVersion());
        var requested = new Pin(definitionId, version);
        var queue = new ArrayDeque<Reference>();
        var seen = new HashSet<Pin>();
        queue.add(new Reference(rootPin, 0));
        seen.add(rootPin);
        while (!queue.isEmpty()) {
            var reference = queue.remove();
            var pin = reference.pin();
            var current = pin.equals(rootPin) ? root : versionRepository
                    .findByWorkflowDefinitionIdAndVersion(pin.definitionId(), pin.version())
                    .filter(this::isDeployedVersion).orElse(null);
            if (current == null) continue;
            if (pin.equals(requested)) return new CaseWorkflowVersionResponse(current.getBpmnXml());
            if (reference.depth() == MAX_CASE_WORKFLOW_DEPTH) continue;
            for (var binding : dependencyRepository.findAllByParentWorkflowDefinitionIdAndParentWorkflowVersion(
                    pin.definitionId(), pin.version())) {
                var child = new Pin(binding.getChildWorkflowDefinitionId(), binding.getChildWorkflowVersion());
                if (seen.add(child)) queue.add(new Reference(child, reference.depth() + 1));
            }
        }
        throw WorkflowExceptions.versionNotFound(definitionId, version);
    }

    private boolean isDeployedVersion(WorkflowVersionEntity version) {
        return version.getStatus() == WorkflowVersionStatus.PUBLISHED && version.getFlowableProcessDefinitionId() != null;
    }

    @Transactional(readOnly = true)
    public List<PublishedReusableVersionResponse> publishedReusableVersions() {
        return definitionRepository.findAllByWorkflowType(WorkflowType.REUSABLE).stream()
                .flatMap(definition -> versionRepository
                        .findAllByWorkflowDefinitionIdOrderByVersionDesc(definition.getId()).stream()
                        .filter(version -> version.getStatus() == WorkflowVersionStatus.PUBLISHED)
                        .map(version -> new PublishedReusableVersionResponse(definition.getId(), definition.getKey(),
                                definition.getName(), version.getVersion(), version.getFlowableProcessDefinitionId())))
                .toList();
    }

    private WorkflowDefinitionEntity definition(UUID id) {
        return definitionRepository.findById(id).orElseThrow(() -> WorkflowExceptions.notFound(id));
    }

    private WorkflowDefinitionEntity lockedDefinition(UUID id) {
        return definitionRepository.findLockedById(id).orElseThrow(() -> WorkflowExceptions.notFound(id));
    }

    private WorkflowVersionEntity draft(UUID id) {
        return versionRepository.findByWorkflowDefinitionIdAndStatus(id, WorkflowVersionStatus.DRAFT)
                .orElseThrow(() -> WorkflowExceptions.noDraft(id));
    }

    private WorkflowVersionEntity version(UUID id, int version) {
        return versionRepository.findByWorkflowDefinitionIdAndVersion(id, version)
                .orElseThrow(() -> WorkflowExceptions.versionNotFound(id, version));
    }

    private static String generatedKey(String name, UUID definitionId) {
        String base = Normalizer.normalize(name.trim(), Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^A-Za-z0-9]+", "_")
                .replaceAll("^_+|_+$", "")
                .toLowerCase(Locale.ROOT);
        if (base.isEmpty()) base = "workflow";
        if (!base.matches("^[a-z].*")) base = "workflow_" + base;
        if (base.length() > 87) base = base.substring(0, 87);
        return base + "_" + definitionId.toString().replace("-", "");
    }

    private String copyKey(String sourceKey) {
        com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions.requirePublicKey(sourceKey);
        String suffix = "Copy" + UUID.randomUUID().toString().replace("-", "");
        String base = sourceKey.substring(0, Math.min(sourceKey.length(), 120 - suffix.length()));
        return base + suffix;
    }

    private WorkflowDefinitionResponse toResponse(WorkflowDefinitionEntity entity) {
        return new WorkflowDefinitionResponse(entity.getId(), entity.getKey(), entity.getName(),
                entity.getDescription(), entity.getWorkflowType(), entity.getStatus(),
                entity.getLatestDraftVersion(), entity.getLatestPublishedVersion(), entity.getCreatedAt(),
                entity.getUpdatedAt(), entity.getLockVersion(),review.needsReview(entity.getId(),entity.getLatestDraftVersion()));
    }

    private WorkflowVersionResponse toResponse(WorkflowVersionEntity entity) {
        return new WorkflowVersionResponse(entity.getId(), entity.getWorkflowDefinitionId(), entity.getVersion(),
                entity.getBpmnXml(), entity.getStatus(), entity.getCreatedAt(), entity.getCreatedBy(),
                entity.getPublishedAt(), entity.getPublishedBy(), entity.getFlowableDeploymentId(),
                entity.getFlowableProcessDefinitionId(), entity.getLockVersion());
    }
}
