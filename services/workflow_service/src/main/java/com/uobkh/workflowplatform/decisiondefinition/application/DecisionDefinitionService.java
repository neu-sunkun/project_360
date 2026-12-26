package com.uobkh.workflowplatform.decisiondefinition.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditAction;
import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditType;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.decisiondefinition.api.*;
import com.uobkh.workflowplatform.decisiondefinition.domain.*;
import com.uobkh.workflowplatform.decisiondefinition.infrastructure.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
public class DecisionDefinitionService {
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.simple.JdbcClient authoringJdbc;
    private final DecisionDefinitionRepository definitions;
    private final DecisionVersionRepository versions;
    private final BlankDmnFactory blankFactory;
    private final DecisionDmnService dmnService;
    private final FlowableDecisionAdapter flowable;
    private final DefinitionAuditService auditService;
    private final Clock clock;
    private final com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDependencyReview review;

    public DecisionDefinitionService(DecisionDefinitionRepository definitions, DecisionVersionRepository versions,
            BlankDmnFactory blankFactory, DecisionDmnService dmnService, FlowableDecisionAdapter flowable,
            DefinitionAuditService auditService, Clock clock, com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDependencyReview review) {
        this.definitions = definitions; this.versions = versions; this.blankFactory = blankFactory;
        this.dmnService = dmnService; this.flowable = flowable; this.auditService = auditService;
        this.clock = clock;
        this.review = review;
    }

    @Transactional
    public DecisionDetailResponse create(CreateDecisionRequest request, String actor) {
        UUID id = UUID.randomUUID();
        String key = request.key() == null ? generatedKey(request.name(), id) : request.key();
        if (definitions.existsByKey(key)) throw error(HttpStatus.CONFLICT, "DECISION_KEY_EXISTS", "Decision key already exists");
        Instant now = clock.instant();
        var definition = new DecisionDefinitionEntity(id, key, request.name(), request.description(), actor, now);
        var draft = new DecisionVersionEntity(UUID.randomUUID(), id, 1, blankFactory.create(key, request.name()), actor, now);
        definitions.save(definition); versions.save(draft);
        versions.flush();
        auditService.record(DefinitionAuditType.DECISION, id, definition.getKey(), 1,
                DefinitionAuditAction.CREATED, actor, "Decision definition created",
                Map.of("name", definition.getName(),
                        "contentSha256", DefinitionAuditService.contentSha256(draft.getDmnXml())));
        return new DecisionDetailResponse(toResponse(definition), toResponse(draft));
    }

    private static String generatedKey(String name, UUID definitionId) {
        String base = Normalizer.normalize(name.trim(), Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^A-Za-z0-9]+", "_")
                .replaceAll("^_+|_+$", "")
                .toLowerCase(Locale.ROOT);
        if (base.isEmpty()) base = "decision";
        if (!base.matches("^[a-z].*")) base = "decision_" + base;
        if (base.length() > 87) base = base.substring(0, 87);
        return base + "_" + definitionId.toString().replace("-", "");
    }

    @Transactional(readOnly = true)
    public List<DecisionDefinitionResponse> list() {
        return definitions.findAll().stream().sorted(Comparator.comparing(DecisionDefinitionEntity::getUpdatedAt).reversed())
                .map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public DecisionDetailResponse get(UUID id) {
        var definition = definition(id);
        var draft = versions.findByDecisionDefinitionIdAndStatus(id, DecisionVersionStatus.DRAFT).map(this::toResponse).orElse(null);
        return new DecisionDetailResponse(toResponse(definition), draft);
    }

    @Transactional
    public void delete(UUID id) {
        delete(id, "system");
    }

    @Transactional
    public void delete(UUID id, String actor) {
        var definition = locked(id);
        if(authoringJdbc.sql("SELECT count(*) FROM application.authoring_draft WHERE definition_type='DECISION' AND definition_id=:id").param("id",id).query(Long.class).single()>0)
            throw error(HttpStatus.CONFLICT,"AUTHORING_HISTORY_PROTECTED","Archive your personal draft instead; saved authoring history must remain accessible");
        if (definition.getLatestPublishedVersion() != null) {
            throw error(HttpStatus.CONFLICT, "PUBLISHED_DECISION_DELETE_NOT_ALLOWED",
                    "Published decisions cannot be deleted because workflow bindings and evaluation history must remain valid");
        }
        auditService.record(DefinitionAuditType.DECISION, id, definition.getKey(),
                definition.getLatestDraftVersion(), DefinitionAuditAction.DELETED, actor,
                "Draft decision definition deleted", Map.of("name", definition.getName()));
        versions.deleteAllByDecisionDefinitionId(id);
        definitions.delete(definition);
    }

    @Transactional
    public DecisionVersionResponse createDraft(UUID id, String actor) {
        var definition = locked(id);
        var existing = versions.findByDecisionDefinitionIdAndStatus(id, DecisionVersionStatus.DRAFT);
        if (existing.isPresent()) return toResponse(existing.get());
        Integer publishedNumber = definition.getLatestPublishedVersion();
        if (publishedNumber == null) throw error(HttpStatus.CONFLICT, "DECISION_INVALID_STATE", "Decision has no published source version");
        var published = version(id, publishedNumber); int next = publishedNumber + 1; Instant now = clock.instant();
        var draft = new DecisionVersionEntity(UUID.randomUUID(), id, next, published.getDmnXml(), actor, now);
        versions.save(draft); definition.beginDraft(next, actor, now);
        auditService.record(DefinitionAuditType.DECISION, id, definition.getKey(), next,
                DefinitionAuditAction.DRAFT_CREATED, actor, "Decision draft created",
                Map.of("sourceVersion", publishedNumber,
                        "contentSha256", DefinitionAuditService.contentSha256(draft.getDmnXml())));
        return toResponse(draft);
    }

    @Transactional
    public DecisionVersionResponse saveDraft(UUID id, SaveDecisionDraftRequest request) {
        return saveDraft(id, request, "system");
    }

    @Transactional
    public DecisionVersionResponse saveDraft(UUID id, SaveDecisionDraftRequest request, String actor) {
        var definition = locked(id);
        var draft = draft(id);
        if (draft.getLockVersion() != request.lockVersion()) throw error(HttpStatus.CONFLICT, "DECISION_DRAFT_CONCURRENTLY_MODIFIED", "The decision draft changed; reload before saving");
        draft.updateDraft(request.dmnXml()); versions.flush();
        auditService.record(DefinitionAuditType.DECISION, id, definition.getKey(), draft.getVersion(),
                DefinitionAuditAction.DRAFT_SAVED, actor, "Decision draft saved",
                Map.of("contentSha256", DefinitionAuditService.contentSha256(request.dmnXml()),
                        "lockVersion", draft.getLockVersion()));
        return toResponse(draft);
    }

    @Transactional(readOnly = true)
    public DecisionValidationResponse validate(UUID id) {
        var definition = definition(id); var draft = draft(id);
        try {
            PreparedDmn prepared = dmnService.prepare(draft.getDmnXml(), definition.getKey(), draft.getVersion(), definition.getName());
            flowable.validate(prepared.executableXml()); return new DecisionValidationResponse(true, List.of());
        } catch (ApiException exception) {
            return new DecisionValidationResponse(false, List.of(exception.getMessage()));
        }
    }

    @Transactional
    public DecisionVersionResponse publish(UUID id, String actor) {
        var definition = locked(id); var draft = draft(id);
        PreparedDmn prepared = dmnService.prepare(draft.getDmnXml(), definition.getKey(), draft.getVersion(), definition.getName());
        flowable.validate(prepared.executableXml());
        var deployed = flowable.deploy(definition.getKey(), draft.getVersion(), prepared);
        Instant now = clock.instant();
        draft.publish(deployed.deploymentId(), deployed.decisionId(), deployed.decisionKey(), actor, now);
        definition.published(draft.getVersion(), actor, now); versions.flush();
        review.capturePublication("DMN",id,draft.getVersion());
        auditService.record(DefinitionAuditType.DECISION, id, definition.getKey(), draft.getVersion(),
                DefinitionAuditAction.PUBLISHED, actor, "Decision version published",
                Map.of("flowableDecisionKey", deployed.decisionKey(),
                        "contentSha256", DefinitionAuditService.contentSha256(draft.getDmnXml())));
        return toResponse(draft);
    }

    @Transactional(readOnly = true)
    public List<DecisionVersionResponse> versions(UUID id) {
        definition(id); return versions.findAllByDecisionDefinitionIdOrderByVersionDesc(id).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public DecisionVersionResponse versionResponse(UUID id, int version) {
        definition(id); return toResponse(version(id, version));
    }

    @Transactional(readOnly = true)
    public List<PublishedDecisionVersionResponse> publishedVersions() {
        return definitions.findAll().stream().flatMap(def -> versions.findAllByDecisionDefinitionIdOrderByVersionDesc(def.getId()).stream()
                .filter(v -> v.getStatus() == DecisionVersionStatus.PUBLISHED)
                .map(v -> new PublishedDecisionVersionResponse(def.getId(), def.getKey(), def.getName(), v.getVersion()))).toList();
    }

    @Transactional
    public DecisionEvaluationResponse evaluate(EvaluateDecisionRequest request) {
        var definition = definitions.findByKey(request.decisionKey()).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "DECISION_NOT_FOUND", "Decision not found"));
        Integer number = request.decisionVersion() == null ? definition.getLatestPublishedVersion() : request.decisionVersion();
        if (number == null) throw error(HttpStatus.CONFLICT, "DECISION_NOT_PUBLISHED", "Decision is not published");
        var version = version(definition.getId(), number);
        if (version.getStatus() != DecisionVersionStatus.PUBLISHED) throw error(HttpStatus.NOT_FOUND, "DECISION_VERSION_NOT_FOUND", "Published decision version not found");
        return new DecisionEvaluationResponse(definition.getKey(), number, flowable.evaluate(version.getFlowableDecisionKey(), request.variables()));
    }

    private DecisionDefinitionEntity definition(UUID id) { return definitions.findById(id).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "DECISION_NOT_FOUND", "Decision not found")); }
    private DecisionDefinitionEntity locked(UUID id) { return definitions.findLockedById(id).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "DECISION_NOT_FOUND", "Decision not found")); }
    private DecisionVersionEntity draft(UUID id) { return versions.findByDecisionDefinitionIdAndStatus(id, DecisionVersionStatus.DRAFT).orElseThrow(() -> error(HttpStatus.CONFLICT, "DECISION_HAS_NO_DRAFT", "Decision has no editable draft")); }
    private DecisionVersionEntity version(UUID id, int version) { return versions.findByDecisionDefinitionIdAndVersion(id, version).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "DECISION_VERSION_NOT_FOUND", "Decision version not found")); }
    private ApiException error(HttpStatus status, String code, String message) { return new ApiException(status, code, message); }
    private DecisionDefinitionResponse toResponse(DecisionDefinitionEntity e) { return new DecisionDefinitionResponse(e.getId(), e.getKey(), e.getName(), e.getDescription(), e.getStatus(), e.getLatestDraftVersion(), e.getLatestPublishedVersion(), e.getCreatedAt(), e.getUpdatedAt(), e.getLockVersion()); }
    private DecisionVersionResponse toResponse(DecisionVersionEntity e) { return new DecisionVersionResponse(e.getId(), e.getDecisionDefinitionId(), e.getVersion(), e.getDmnXml(), e.getStatus(), e.getCreatedAt(), e.getCreatedBy(), e.getPublishedAt(), e.getPublishedBy(), e.getFlowableDeploymentId(), e.getFlowableDecisionId(), e.getFlowableDecisionKey(), e.getLockVersion()); }
}
