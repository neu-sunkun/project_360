package com.uobkh.workflowplatform.workflowdefinition.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.definitionaudit.*;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.decisiondefinition.infrastructure.DecisionDefinitionRepository;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.domain.*;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.*;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.*;

@Service
public class WorkflowDependencyReview {
    private final WorkflowDefinitionRepository definitions;
    private final WorkflowVersionRepository versions;
    private final DecisionDefinitionRepository decisions;
    private final com.uobkh.workflowplatform.decisiondefinition.infrastructure.DecisionVersionRepository decisionVersions;
    private final DependencyBindings bindings;
    private final JdbcClient jdbc;
    private final DefinitionAuditService audit;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private org.springframework.context.ApplicationEventPublisher events;
    public WorkflowDependencyReview(WorkflowDefinitionRepository definitions, WorkflowVersionRepository versions,
            DecisionDefinitionRepository decisions, DependencyBindings bindings, JdbcClient jdbc,
            DefinitionAuditService audit, Clock clock, com.uobkh.workflowplatform.decisiondefinition.infrastructure.DecisionVersionRepository decisionVersions) {
        this.definitions=definitions; this.versions=versions; this.decisions=decisions;
        this.bindings=bindings; this.jdbc=jdbc; this.audit=audit; this.clock=clock;
        this.decisionVersions=decisionVersions;
    }
    public record Update(String elementId, String kind, UUID dependencyId, String name, int previousVersion, int targetVersion) { }
    public record Snapshot(long revision, WorkflowVersionResponse draft, List<Update> updates) { }
    public record ReviewRequest(@NotBlank String bpmnXml, @PositiveOrZero long lockVersion,
            @PositiveOrZero long reviewRevision, boolean applyUpdates) { }
    public record PublishRequest(@PositiveOrZero long lockVersion, @PositiveOrZero long reviewRevision) { }

    public void capturePublication(String kind, UUID id, int version) {
        jdbc.sql("INSERT INTO application.workflow_dependency_publication(id,dependency_kind,dependency_id,published_version,created_at,available_at) VALUES(:event,:kind,:id,:version,:now,:now)")
                .param("event",UUID.randomUUID()).param("kind",kind).param("id",id).param("version",version)
                .param("now",Timestamp.from(clock.instant())).update();
        if(events!=null)events.publishEvent(new com.uobkh.workflowplatform.live.WorkflowWakeups.Work("dependencies"));
    }

    /** Every writer takes the definition lock first; no browser-session lock is held. */
    @Transactional
    public void reconcile(UUID id) {
        var definition=definitions.findLockedById(id).orElse(null);
        if (definition==null || definition.getStatus()==WorkflowStatus.ARCHIVED) return;
        reconcileLocked(definition);
    }
    @Transactional
    public void reconcilePublication(UUID id,String kind,UUID dependencyId,int publishedVersion,java.time.Instant publishedAt) {
        var definition=definitions.findLockedById(id).orElse(null);
        if(definition==null || definition.getStatus()==WorkflowStatus.ARCHIVED) return;
        var source=versions.findByWorkflowDefinitionIdAndStatus(id,WorkflowVersionStatus.DRAFT).orElseGet(()->
                definition.getLatestPublishedVersion()==null?null:versions.findByWorkflowDefinitionIdAndVersion(id,definition.getLatestPublishedVersion()).orElse(null));
        if(source==null) return;
        List<DependencyBindings.Binding> pins;
        try { pins=bindings.read(source.getBpmnXml()); }
        catch(ApiException invalidDraft) { if(source.getStatus()==WorkflowVersionStatus.DRAFT) return; throw invalidDraft; }
        if(pins.stream().noneMatch(pin->pin.kind().equals(kind) && pin.dependencyId().equals(dependencyId) && pin.version()<publishedVersion
                && (source.getStatus()==WorkflowVersionStatus.DRAFT || !acknowledged(id,source.getVersion(),pin,publishedVersion)))) return;
        reconcileLocked(definition);
    }
    private void reconcileLocked(WorkflowDefinitionEntity definition) {
        UUID id=definition.getId();
        var draft=versions.findByWorkflowDefinitionIdAndStatus(id,WorkflowVersionStatus.DRAFT).orElse(null);
        var source=draft!=null ? draft : definition.getLatestPublishedVersion()==null ? null :
                versions.findByWorkflowDefinitionIdAndVersion(id,definition.getLatestPublishedVersion()).orElse(null);
        if (source==null) return;
        List<DependencyBindings.Binding> pins;
        try { pins=bindings.read(source.getBpmnXml()); }
        catch(ApiException invalidDraft) { if(draft!=null) return; throw invalidDraft; }
        Map<DependencyBindings.Binding,Target> newer=new LinkedHashMap<>();
        for (var pin:pins) {
            Target target=target(pin);
            // A new definition may deliberately start with a historical published pin.
            boolean deliberateInitialPin=definition.getLatestPublishedVersion()==null && target!=null
                    && target.publishedAt()!=null && !target.publishedAt().isAfter(source.getCreatedAt());
            if (target!=null && target.version()>pin.version() && !deliberateInitialPin) newer.put(pin,target);
        }
        if (draft==null && newer.isEmpty()) return;
        boolean automatic=draft==null;
        if (draft==null) {
            draft=new WorkflowVersionEntity(UUID.randomUUID(),id,source.getVersion()+1,source.getBpmnXml(),"dependency-update",clock.instant());
            draft=versions.saveAndFlush(draft);
            definition.beginDraft(draft.getVersion(),"dependency-update",clock.instant());
            audit.record(DefinitionAuditType.WORKFLOW,id,definition.getKey(),draft.getVersion(),DefinitionAuditAction.DRAFT_CREATED,
                    "dependency-update","Draft prepared for dependency review",Map.of("sourceVersion",source.getVersion()));
        }
        ensureState(id,draft.getVersion(),!automatic);
        boolean editing=jdbc.sql("SELECT author_editing FROM application.workflow_review_state WHERE workflow_definition_id=:id")
                .param("id",id).query(Boolean.class).single();
        boolean changed=false;
        Map<DependencyBindings.Binding,Integer> patches=new LinkedHashMap<>();
        var existing=allUpdates(id,draft.getVersion());
        for (var entry:newer.entrySet()) {
            var pin=entry.getKey(); var target=entry.getValue();
            var seen=existing.stream().filter(u->same(u,pin)).findFirst().orElse(null);
            if (seen!=null && seen.targetVersion()>=target.version()) continue; // includes deliberately deferred pins
            if (seen==null) {
                jdbc.sql("INSERT INTO application.workflow_dependency_review(workflow_definition_id,draft_version,element_id,dependency_kind,dependency_id,dependency_name,previous_version,target_version,pending) VALUES(:id,:version,:element,:kind,:dep,:name,:previous,:target,TRUE)")
                        .param("id",id).param("version",draft.getVersion()).param("element",pin.elementId()).param("kind",pin.kind())
                        .param("dep",pin.dependencyId()).param("name",target.name()).param("previous",pin.version()).param("target",target.version()).update();
            } else {
                jdbc.sql("UPDATE application.workflow_dependency_review SET target_version=:target,dependency_name=:name,pending=TRUE WHERE workflow_definition_id=:id AND draft_version=:version AND element_id=:element AND dependency_kind=:kind AND dependency_id=:dep")
                        .param("id",id).param("version",draft.getVersion()).param("element",pin.elementId()).param("kind",pin.kind())
                        .param("dep",pin.dependencyId()).param("name",target.name()).param("target",target.version()).update();
            }
            if (!editing) patches.put(pin,target.version());
            changed=true;
        }
        // Removed/rebound elements no longer need a review, even if an earlier publication queued them.
        for (var update:pending(id,draft.getVersion())) {
            if (pins.stream().noneMatch(pin->same(update,pin))) {
                clear(id,draft.getVersion(),update); changed=true;
            }
        }
        if (!patches.isEmpty()) {
            draft.updateDraft(bindings.patch(draft.getBpmnXml(),patches));
            audit.record(DefinitionAuditType.WORKFLOW,id,definition.getKey(),draft.getVersion(),DefinitionAuditAction.DRAFT_SAVED,
                    "dependency-update","Published dependency versions selected in prepared draft",
                    Map.of("dependencyUpdateCount",patches.size(),"contentSha256",DefinitionAuditService.contentSha256(draft.getBpmnXml())));
        }
        versions.flush();
        if (changed) {
            bump(id);
            if (!pending(id,draft.getVersion()).isEmpty()) {
                jdbc.sql("INSERT INTO application.workflow_review_alert(id,workflow_definition_id,workflow_name,draft_version,review_revision,created_at,available_at) VALUES(:event,:id,:name,:version,:revision,:now,:now)")
                        .param("event",UUID.randomUUID()).param("id",id).param("name",definition.getName()).param("version",draft.getVersion())
                        .param("revision",revision(id)).param("now",Timestamp.from(clock.instant())).update();
            }
        }
    }
    private record Target(int version,String name,java.time.Instant publishedAt) { }
    /** Read current published targets for an independent personal working copy. */
    public List<Update> newerForXml(String xml) {
        var result=new ArrayList<Update>();
        for(var pin:bindings.read(xml)) {
            var latest=target(pin);
            if(latest!=null&&latest.version()>pin.version())result.add(new Update(pin.elementId(),pin.kind(),pin.dependencyId(),latest.name(),pin.version(),latest.version()));
        }
        return List.copyOf(result);
    }
    /** Called under the definition lock; shares the existing monotonic alert sequence. */
    public void capturePersonalAlert(UUID id,String name,int draftVersion) {
        ensureState(id,draftVersion,false);bump(id);
        jdbc.sql("INSERT INTO application.workflow_review_alert(id,workflow_definition_id,workflow_name,draft_version,review_revision,created_at,available_at,personal_signal) VALUES(:event,:id,:name,:version,:revision,:now,:now,TRUE)")
                .param("event",UUID.randomUUID()).param("id",id).param("name",name).param("version",draftVersion)
                .param("revision",revision(id)).param("now",Timestamp.from(clock.instant())).update();
    }
    /** Preserve a personal author's exact Keep decisions in the canonical published-version evidence. */
    public void acknowledgePersonalPublication(UUID id,WorkflowVersionEntity draft,Map<String,Integer> acknowledgements) {
        var pins=bindings.read(draft.getBpmnXml());
        var targets=new LinkedHashMap<DependencyBindings.Binding,Target>();
        for(var pin:pins) {
            var latest=target(pin);
            if(latest!=null)targets.put(pin,latest);
            if(latest!=null&&latest.version()>pin.version()&&acknowledgements.getOrDefault(pin.kind()+"|"+pin.elementId()+"|"+pin.dependencyId(),0)<latest.version())
                throw conflict("A dependency changed after submission; the editor must review and resubmit");
        }
        jdbc.sql("UPDATE application.workflow_dependency_review SET pending=FALSE WHERE workflow_definition_id=:id AND draft_version=:version")
                .param("id",id).param("version",draft.getVersion()).update();
        for(var pin:pins) {
            var latest=targets.get(pin);if(latest==null||latest.version()<=pin.version())continue;
            int updated=jdbc.sql("UPDATE application.workflow_dependency_review SET target_version=:target,previous_version=:previous,dependency_name=:name,pending=FALSE WHERE workflow_definition_id=:id AND draft_version=:version AND element_id=:element AND dependency_kind=:kind AND dependency_id=:dependency")
                    .param("target",latest.version()).param("previous",pin.version()).param("name",latest.name()).param("id",id).param("version",draft.getVersion()).param("element",pin.elementId()).param("kind",pin.kind()).param("dependency",pin.dependencyId()).update();
            if(updated==0)jdbc.sql("INSERT INTO application.workflow_dependency_review(workflow_definition_id,draft_version,element_id,dependency_kind,dependency_id,dependency_name,previous_version,target_version,pending) VALUES(:id,:version,:element,:kind,:dependency,:name,:previous,:target,FALSE)")
                    .param("id",id).param("version",draft.getVersion()).param("element",pin.elementId()).param("kind",pin.kind()).param("dependency",pin.dependencyId()).param("name",latest.name()).param("previous",pin.version()).param("target",latest.version()).update();
        }
    }
    private Target target(DependencyBindings.Binding pin) {
        if(pin.kind().startsWith("EMAIL_"))return jdbc.sql("SELECT published_version,template_key,published_at FROM application.workflow_email_template_publication WHERE dependency_id=:id")
                .param("id",pin.dependencyId()).query((rs,n)->new Target(rs.getInt(1),rs.getString(2),rs.getTimestamp(3).toInstant())).optional().orElse(null);
        if (pin.kind().equals("DMN")) return decisions.findById(pin.dependencyId())
                .filter(d->d.getLatestPublishedVersion()!=null).flatMap(d->decisionVersions.findByDecisionDefinitionIdAndVersion(d.getId(),d.getLatestPublishedVersion())
                        .map(v->new Target(v.getVersion(),d.getName(),v.getPublishedAt()))).orElse(null);
        return definitions.findById(pin.dependencyId()).filter(d->d.getWorkflowType()==WorkflowType.REUSABLE && d.getLatestPublishedVersion()!=null)
                .flatMap(d->versions.findByWorkflowDefinitionIdAndVersion(d.getId(),d.getLatestPublishedVersion())
                        .map(v->new Target(v.getVersion(),d.getName(),v.getPublishedAt()))).orElse(null);
    }
    @Transactional
    public Snapshot open(UUID id) {
        var definition=locked(id);
        if(definition.getLatestDraftVersion()!=null) reconcileLocked(definition);
        claim(id);
        return snapshot(id);
    }
    @Transactional(readOnly=true)
    public Snapshot snapshot(UUID id) {
        if (!definitions.existsById(id)) throw WorkflowExceptions.notFound(id);
        var draft=versions.findByWorkflowDefinitionIdAndStatus(id,WorkflowVersionStatus.DRAFT).orElse(null);
        return new Snapshot(revision(id),draft==null?null:response(draft),draft==null?List.of():pending(id,draft.getVersion()));
    }
    @Transactional
    public Snapshot review(UUID id,ReviewRequest request,String actor) {
        var definition=locked(id);
        reconcileLocked(definition);
        var draft=versions.findByWorkflowDefinitionIdAndStatus(id,WorkflowVersionStatus.DRAFT).orElseThrow(()->WorkflowExceptions.noDraft(id));
        if (draft.getLockVersion()!=request.lockVersion() || revision(id)!=request.reviewRevision())
            throw conflict("The draft or its dependency updates changed. Refresh the updates before reviewing; your editor content has been preserved.");
        var updates=pending(id,draft.getVersion());
        var pins=bindings.read(request.bpmnXml());
        Map<DependencyBindings.Binding,Integer> patches=new LinkedHashMap<>();
        for (var update:updates) {
            pins.stream().filter(p->same(update,p) && p.version()<update.targetVersion()).findFirst()
                    .ifPresent(pin->{if(request.applyUpdates()) patches.put(pin,update.targetVersion());});
            clear(id,draft.getVersion(),update);
        }
        draft.updateDraft(bindings.patch(request.bpmnXml(),patches));
        claim(id); bump(id); versions.flush();
        audit.record(DefinitionAuditType.WORKFLOW,id,definition.getKey(),draft.getVersion(),DefinitionAuditAction.DRAFT_SAVED,actor,
                request.applyUpdates()?"Dependency updates applied and reviewed":"Selected dependency versions retained for this draft",
                Map.of("reviewRevision",revision(id),"dependencyUpdateCount",updates.size(),"updates",updates,"applyUpdates",request.applyUpdates(),"contentSha256",DefinitionAuditService.contentSha256(draft.getBpmnXml())));
        return snapshot(id);
    }
    public void claim(UUID id) {
        versions.findByWorkflowDefinitionIdAndStatus(id,WorkflowVersionStatus.DRAFT).ifPresent(draft->{
            ensureState(id,draft.getVersion(),true);
            jdbc.sql("UPDATE application.workflow_review_state SET author_editing=TRUE WHERE workflow_definition_id=:id").param("id",id).update();
        });
    }
    public void checkPublish(UUID id,WorkflowVersionEntity draft,PublishRequest request) {
        reconcileLocked(locked(id));
        if (request!=null && (request.lockVersion()!=draft.getLockVersion() || request.reviewRevision()!=revision(id)))
            throw conflict("The draft or dependency review changed. Save and review the current draft before publishing.");
        if (!pending(id,draft.getVersion()).isEmpty()) throw conflict("Review the pending dependency updates before publishing. You may apply them or keep the selected versions.");
        // Retain the observed version boundary for a deliberately historical initial pin.
        // Replayed events use these version acknowledgements, never cross-server clock ordering.
        for(var pin:bindings.read(draft.getBpmnXml())) {
            var target=target(pin);
            if(target==null || target.version()<=pin.version() || acknowledged(id,draft.getVersion(),pin,target.version())) continue;
            if(draft.getVersion()!=1 || target.publishedAt()==null || target.publishedAt().isAfter(draft.getCreatedAt())) continue;
            var seen=allUpdates(id,draft.getVersion()).stream().filter(u->same(u,pin)).findFirst().orElse(null);
            if(seen==null) jdbc.sql("INSERT INTO application.workflow_dependency_review(workflow_definition_id,draft_version,element_id,dependency_kind,dependency_id,dependency_name,previous_version,target_version,pending) VALUES(:id,:version,:element,:kind,:dep,:name,:previous,:target,FALSE)")
                    .param("id",id).param("version",draft.getVersion()).param("element",pin.elementId()).param("kind",pin.kind()).param("dep",pin.dependencyId())
                    .param("name",target.name()).param("previous",pin.version()).param("target",target.version()).update();
        }
    }
    private boolean acknowledged(UUID id,int version,DependencyBindings.Binding pin,int target) {
        return jdbc.sql("SELECT COUNT(*) FROM application.workflow_dependency_review WHERE workflow_definition_id=:id AND draft_version=:version AND element_id=:element AND dependency_kind=:kind AND dependency_id=:dep AND pending=FALSE AND target_version>=:target")
                .param("id",id).param("version",version).param("element",pin.elementId()).param("kind",pin.kind()).param("dep",pin.dependencyId()).param("target",target).query(Long.class).single()>0;
    }
    public boolean needsReview(UUID id,Integer draft) { return draft!=null && !pending(id,draft).isEmpty(); }
    private void ensureState(UUID id,int version,boolean editing) {
        var state=jdbc.sql("SELECT draft_version FROM application.workflow_review_state WHERE workflow_definition_id=:id").param("id",id).query(Integer.class).optional();
        if (state.isEmpty()) jdbc.sql("INSERT INTO application.workflow_review_state(workflow_definition_id,draft_version,author_editing) VALUES(:id,:version,:editing)")
                .param("id",id).param("version",version).param("editing",editing).update();
        else if(state.get()!=version) jdbc.sql("UPDATE application.workflow_review_state SET draft_version=:version,author_editing=:editing,revision=revision+1 WHERE workflow_definition_id=:id")
                .param("id",id).param("version",version).param("editing",editing).update();
    }
    private WorkflowDefinitionEntity locked(UUID id) { return definitions.findLockedById(id).orElseThrow(()->WorkflowExceptions.notFound(id)); }
    private long revision(UUID id) { return jdbc.sql("SELECT revision FROM application.workflow_review_state WHERE workflow_definition_id=:id").param("id",id).query(Long.class).optional().orElse(0L); }
    private void bump(UUID id) { jdbc.sql("UPDATE application.workflow_review_state SET revision=revision+1 WHERE workflow_definition_id=:id").param("id",id).update(); }
    private List<Update> allUpdates(UUID id,int version) { return updates(id,version,false); }
    private List<Update> pending(UUID id,int version) { return updates(id,version,true); }
    private List<Update> updates(UUID id,int version,boolean onlyPending) {
        return jdbc.sql("SELECT * FROM application.workflow_dependency_review WHERE workflow_definition_id=:id AND draft_version=:version"+(onlyPending?" AND pending=TRUE":"")+" ORDER BY dependency_kind,element_id")
                .param("id",id).param("version",version).query((rs,n)->new Update(rs.getString("element_id"),rs.getString("dependency_kind"),rs.getObject("dependency_id",UUID.class),rs.getString("dependency_name"),rs.getInt("previous_version"),rs.getInt("target_version"))).list();
    }
    private void clear(UUID id,int version,Update update) {
        jdbc.sql("UPDATE application.workflow_dependency_review SET pending=FALSE WHERE workflow_definition_id=:id AND draft_version=:version AND element_id=:element AND dependency_kind=:kind AND dependency_id=:dep")
                .param("id",id).param("version",version).param("element",update.elementId()).param("kind",update.kind()).param("dep",update.dependencyId()).update();
    }
    private boolean same(Update u,DependencyBindings.Binding p) { return u.elementId().equals(p.elementId()) && u.kind().equals(p.kind()) && u.dependencyId().equals(p.dependencyId()); }
    private ApiException conflict(String message) { return new ApiException(HttpStatus.CONFLICT,"DEPENDENCY_REVIEW_CHANGED",message); }
    private WorkflowVersionResponse response(WorkflowVersionEntity e) { return new WorkflowVersionResponse(e.getId(),e.getWorkflowDefinitionId(),e.getVersion(),e.getBpmnXml(),e.getStatus(),e.getCreatedAt(),e.getCreatedBy(),e.getPublishedAt(),e.getPublishedBy(),e.getFlowableDeploymentId(),e.getFlowableProcessDefinitionId(),e.getLockVersion()); }
}
