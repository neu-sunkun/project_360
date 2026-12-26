package com.uobkh.workflowplatform.authoring;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.definitionaudit.*;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.live.WorkflowWakeups;
import com.uobkh.workflowplatform.workflowdefinition.application.*;
import com.uobkh.workflowplatform.workflowdefinition.domain.*;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.*;
import com.uobkh.workflowplatform.decisiondefinition.application.*;
import com.uobkh.workflowplatform.decisiondefinition.domain.*;
import com.uobkh.workflowplatform.decisiondefinition.infrastructure.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Personal working copies are separate from the one canonical system draft and immutable releases. */
@Service
public class PersonalDraftService {
    public enum Kind { WORKFLOW, DECISION }
    public record Draft(UUID id,Kind kind,UUID definitionId,String owner,int baseVersion,UUID sourceVersionId,
            long sourceLockVersion,String content,long revision,String state,String acknowledgements,String requiredUpdates,
            String note,Integer publishedVersion,Instant createdAt,Instant updatedAt) { }
    public record Snapshot(Draft draft,long reviewRevision,List<WorkflowDependencyReview.Update> updates,boolean staleBase,String contentSha256,List<String> authors,int latestPublishedVersion) { }
    public record Revision(long revision,String contentSha256,String state,String action,String actor,Instant occurredAt,String note) { }
    public record Page<T>(List<T> items,int page,int size,long totalElements) { }
    public record Candidate(UUID id,String owner,long revision,int baseVersion,String state,String note,Instant updatedAt,boolean staleBase,boolean needsReview) { }
    public record AwaitingItem(UUID definitionId, String definitionName, String type, int count,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant latestSubmittedAt) { }
    public record AwaitingPublication(List<AwaitingItem> items) { }
    public record Export(String filename,String content,String contentSha256) { }
    public record Summary(UUID definitionId,UUID draftId,long revision,String state,int baseVersion,boolean needsReview,boolean staleBase) { }
    public record Command(long revision,String note) { }
    private final JdbcClient jdbc; private final ObjectMapper json; private final Clock clock;
    private final WorkflowDefinitionRepository workflows;private final WorkflowVersionRepository workflowVersions;
    private final DecisionDefinitionRepository decisions;private final DecisionVersionRepository decisionVersions;
    private final WorkflowValidationService validation;private final FlowableWorkflowAdapter flowable;
    private final DecisionDmnService dmn;private final FlowableDecisionAdapter decisionFlowable;
    private final WorkflowDependencyRepository dependencies;private final WorkflowDependencyReview review;
    private final DependencyBindings bindings;private final DefinitionAuditService audit;
    private final ApplicationEventPublisher events;
    private final SubmissionAlertChannel submissionChannel;
    private final RequiredRoleSubmissionCheck requiredRoles;
    public PersonalDraftService(JdbcClient jdbc,ObjectMapper json,Clock clock,WorkflowDefinitionRepository workflows,
            WorkflowVersionRepository workflowVersions,DecisionDefinitionRepository decisions,DecisionVersionRepository decisionVersions,
            WorkflowValidationService validation,FlowableWorkflowAdapter flowable,DecisionDmnService dmn,FlowableDecisionAdapter decisionFlowable,
            WorkflowDependencyRepository dependencies,WorkflowDependencyReview review,DependencyBindings bindings,DefinitionAuditService audit,
            ApplicationEventPublisher events, SubmissionAlertChannel submissionChannel, RequiredRoleSubmissionCheck requiredRoles) {
        this.jdbc=jdbc;this.json=json;this.clock=clock;this.workflows=workflows;this.workflowVersions=workflowVersions;
        this.decisions=decisions;this.decisionVersions=decisionVersions;this.validation=validation;this.flowable=flowable;
        this.dmn=dmn;this.decisionFlowable=decisionFlowable;this.dependencies=dependencies;this.review=review;this.bindings=bindings;this.audit=audit;
        this.events=events;
        this.submissionChannel = submissionChannel;
        this.requiredRoles = requiredRoles;
    }
    private static final String SUBMITTED_CANDIDATES = "FROM application.authoring_draft WHERE definition_type=:kind AND state='SUBMITTED'";
    private static final RowMapper<Draft> MAPPER=(r,n)->new Draft(r.getObject("id",UUID.class),Kind.valueOf(r.getString("definition_type")),
            r.getObject("definition_id",UUID.class),r.getString("owner_actor"),r.getInt("base_version"),r.getObject("source_version_id",UUID.class),
            r.getLong("source_lock_version"),r.getString("content"),r.getLong("revision"),r.getString("state"),r.getString("acknowledgements"),r.getString("required_updates"),
            r.getString("note"),(Integer)r.getObject("published_version"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());

    @Transactional(readOnly=true)
    public Page<Summary> owned(Kind kind,AuthoringAccess.Actor actor,int page,int size,boolean activeOnly,UUID definition) {
        actor.requireEditor(kind);bounds(page,size);
        String where="definition_type=:kind AND owner_actor=:owner"+(activeOnly?" AND state IN ('DRAFT','SUBMITTED')":"")+(definition==null?"":" AND definition_id=:definition");
        var count=jdbc.sql("SELECT count(*) FROM application.authoring_draft WHERE "+where).param("kind",kind.name()).param("owner",actor.id());
        if(definition!=null)count.param("definition",definition);
        long total=count.query(Long.class).single();
        var query=jdbc.sql("SELECT definition_id,d.id,revision,state,base_version,needs_review,(state IN ('DRAFT','SUBMITTED') AND base_version<>COALESCE(v.latest_published_version,0)) FROM application.authoring_draft d JOIN "+definitionsTable(kind)+" v ON v.id=d.definition_id WHERE "+where+" ORDER BY d.updated_at DESC,d.id LIMIT :size OFFSET :offset")
                .param("kind",kind.name()).param("owner",actor.id()).param("size",size).param("offset",(long)page*size)
                ;
        if(definition!=null)query.param("definition",definition);
        var items=query.query((r,n)->new Summary(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getLong(3),r.getString(4),r.getInt(5),r.getBoolean(6),r.getBoolean(7))).list();
        return new Page<>(items,page,size,total);
    }

    /** Runs in the existing leased publication lane, with at most 100 active drafts per definition. */
    @Transactional
    public void reconcilePublication(UUID definition,String kind,UUID dependency,int version) {
        var entity=workflows.findLockedById(definition).orElse(null);if(entity==null)return;
        var ids=jdbc.sql("SELECT id FROM application.authoring_draft WHERE definition_type='WORKFLOW' AND definition_id=:definition AND state IN ('DRAFT','SUBMITTED') ORDER BY id LIMIT 100")
                .param("definition",definition).query(UUID.class).list();
        boolean affected=false;
        for(UUID id:ids) {
            var draft=load(Kind.WORKFLOW,definition,id);
            boolean matches=updates(draft).stream().anyMatch(u->u.kind().equals(kind)&&u.dependencyId().equals(dependency)&&u.targetVersion()>=version);
            if(matches) {
                affected=true;
                jdbc.sql("UPDATE application.authoring_draft SET needs_review=TRUE WHERE id=:id").param("id",id).update();
            }
        }
        if(!affected)return;
        long seen=jdbc.sql("SELECT count(*) FROM application.authoring_publication_receipt WHERE definition_id=:definition AND dependency_kind=:kind AND dependency_id=:dependency AND published_version=:version")
                .param("definition",definition).param("kind",kind).param("dependency",dependency).param("version",version).query(Long.class).single();
        if(seen>0)return;
        jdbc.sql("INSERT INTO application.authoring_publication_receipt VALUES(:definition,:kind,:dependency,:version)").param("definition",definition).param("kind",kind).param("dependency",dependency).param("version",version).update();
        boolean systemNotice=jdbc.sql("SELECT count(*) FROM application.workflow_dependency_review r JOIN application.workflow_definition d ON d.id=r.workflow_definition_id WHERE r.workflow_definition_id=:definition AND r.draft_version=d.latest_draft_version AND r.pending=TRUE AND r.dependency_kind=:kind AND r.dependency_id=:dependency AND r.target_version>=:version")
                .param("definition",definition).param("kind",kind).param("dependency",dependency).param("version",version).query(Long.class).single()>0;
        // A system preparation for this same publication already captured the shared workflow notice.
        if(!systemNotice)review.capturePersonalAlert(definition,entity.getName(),latest(Kind.WORKFLOW,definition)+1);
        audit.record(DefinitionAuditType.WORKFLOW,definition,entity.getKey(),null,DefinitionAuditAction.DRAFT_SAVED,"dependency-update","Personal drafts require dependency review",
                Map.of("event","DEPENDENCY_REVIEW_REQUIRED","dependencyKind",kind,"dependencyId",dependency.toString(),"publishedVersion",version));
    }
    @Transactional(readOnly=true)
    public boolean hasPending(UUID definition) {
        return jdbc.sql("SELECT count(*) FROM application.authoring_draft WHERE definition_type='WORKFLOW' AND definition_id=:id AND state IN ('DRAFT','SUBMITTED') AND needs_review=TRUE")
                .param("id",definition).query(Long.class).single()>0;
    }

    @Transactional(readOnly=true)
    public Snapshot mine(Kind kind,UUID definition,AuthoringAccess.Actor actor) {
        actor.requireEditor(kind);int published=latest(kind,definition);
        var found=active(kind,definition,actor.id());return found==null?new Snapshot(null,0,List.of(),false,"",List.of(),published):snapshot(found);
    }
    @Transactional
    public Snapshot open(Kind kind,UUID definition,AuthoringAccess.Actor actor) {
        actor.requireEditor(kind);lock(kind,definition);
        var existing=active(kind,definition,actor.id());if(existing!=null)return snapshot(existing);
        long count=jdbc.sql("SELECT count(*) FROM application.authoring_draft WHERE definition_type=:kind AND definition_id=:definition AND state IN ('DRAFT','SUBMITTED')")
                .param("kind",kind.name()).param("definition",definition).query(Long.class).single();
        if(count>=100)throw conflict("This definition already has 100 active personal drafts; archive finished work first");
        UUID id=UUID.randomUUID();UUID source;long sourceLock;String content;String inherited=null;
        int base=latest(kind,definition);List<WorkflowDependencyReview.Update> required=List.of();
        if(kind==Kind.WORKFLOW) {
            var version=workflowVersions.findByWorkflowDefinitionIdAndStatus(definition,WorkflowVersionStatus.DRAFT)
                    .orElseGet(()->workflowVersions.findByWorkflowDefinitionIdAndVersion(definition,base).orElseThrow(()->missing()));
            source=version.getId();sourceLock=version.getLockVersion();content=version.getBpmnXml();
            if(version.getStatus()==WorkflowVersionStatus.DRAFT) { if(version.getLockVersion()>0)inherited=version.getCreatedBy();required=review.snapshot(definition).updates(); }
        } else {
            var version=decisionVersions.findByDecisionDefinitionIdAndStatus(definition,DecisionVersionStatus.DRAFT)
                    .orElseGet(()->decisionVersions.findByDecisionDefinitionIdAndVersion(definition,base).orElseThrow(()->missing()));
            source=version.getId();sourceLock=version.getLockVersion();content=version.getDmnXml();
            if(version.getStatus()==DecisionVersionStatus.DRAFT&&version.getLockVersion()>0)inherited=version.getCreatedBy();
        }
        Instant now=clock.instant();
        jdbc.sql("INSERT INTO application.authoring_draft(id,definition_type,definition_id,owner_actor,base_version,source_version_id,source_lock_version,content,revision,state,acknowledgements,required_updates,note,created_at,updated_at) VALUES(:id,:kind,:definition,:owner,:base,:source,:sourceLock,:content,1,'DRAFT','{}',:required,'',:now,:now)")
                .param("id",id).param("kind",kind.name()).param("definition",definition).param("owner",actor.id()).param("base",base)
                .param("source",source).param("sourceLock",sourceLock).param("content",content).param("required",write(required)).param("now",Timestamp.from(now)).update();
        contributor(id,actor.id());
        // Preserve edited legacy authorship. Creating an untouched baseline is not authorship of a peer's personal work.
        if(inherited!=null&&!inherited.equals(actor.id())&&inherited.startsWith("entra-"))contributor(id,inherited);
        var draft=load(kind,definition,id);capture(draft,actor.id(),"CREATED");return snapshot(draft);
    }
    @Transactional
    public Snapshot save(Kind kind,UUID definition,AuthoringAccess.Actor actor,String content,long expected) {
        var draft=editable(kind,definition,actor,expected);checkContent(content);
        return snapshot(change(draft,content,"DRAFT",draft.baseVersion(),draft.acknowledgements(),draft.requiredUpdates(),draft.note(),null,actor.id(),"SAVED"));
    }
    @Transactional(readOnly=true)
    public Draft currentForTest(UUID definition,UUID id,AuthoringAccess.Actor actor) {
        actor.requirePublisher(Kind.WORKFLOW);var draft=load(Kind.WORKFLOW,definition,id);readable(draft,actor);return draft;
    }
    @Transactional
    public Snapshot review(Kind kind,UUID definition,AuthoringAccess.Actor actor,String content,long expected,long reviewRevision,boolean apply) {
        var draft=editable(kind,definition,actor,expected);checkContent(content);
        var current=snapshot(draft);if(current.reviewRevision()!=reviewRevision)throw conflict("Dependency updates changed; refresh the review banner. Your canvas is preserved");
        var acknowledgements=acknowledgements(draft);var patches=new LinkedHashMap<DependencyBindings.Binding,Integer>();
        for(var update:current.updates()) {
            acknowledgements.put(key(update),update.targetVersion());
            if(apply)for(var pin:bindings.read(content))if(key(pin).equals(key(update))&&pin.version()<update.targetVersion())patches.put(pin,update.targetVersion());
        }
        String next=apply?bindings.patch(content,patches):content;
        return snapshot(change(draft,next,"DRAFT",draft.baseVersion(),write(acknowledgements),draft.requiredUpdates(),draft.note(),null,actor.id(),apply?"DEPENDENCIES_APPLIED":"DEPENDENCIES_KEPT"));
    }
    @Transactional(readOnly=true)
    public List<String> validate(Kind kind,UUID definition,AuthoringAccess.Actor actor) {
        actor.requireEditor(kind);var draft=active(kind,definition,actor.id());if(draft==null)throw missing();return validate(draft);
    }
    private List<String> validate(Draft draft) {
        if(draft.kind()==Kind.WORKFLOW) {
            var definition=workflows.findById(draft.definitionId()).orElseThrow(()->missing());
            return validation.validate(definition,new WorkflowVersionEntity(draft.id(),draft.definitionId(),latest(draft.kind(),draft.definitionId())+1,draft.content(),draft.owner(),clock.instant()))
                    .issues().stream().map(i->i.code()+": "+i.message()).toList();
        }
        try {var definition=decisions.findById(draft.definitionId()).orElseThrow(()->missing());
            var prepared=dmn.prepare(draft.content(),definition.getKey(),latest(draft.kind(),draft.definitionId())+1,definition.getName());
            decisionFlowable.validate(prepared.executableXml());return List.of();
        }catch(ApiException e){return List.of(e.getMessage());}
    }
    @Transactional
    public Snapshot submit(Kind kind,UUID definition,AuthoringAccess.Actor actor,Command command) {
        var draft=editable(kind,definition,actor,command.revision());note(command.note());
        ready(draft);
        if (kind == Kind.WORKFLOW) requiredRoles.validate(draft.content());
        var submitted = snapshot(change(draft,draft.content(),"SUBMITTED",draft.baseVersion(),draft.acknowledgements(),draft.requiredUpdates(),command.note(),null,actor.id(),"SUBMITTED"));
        if (submissionChannel.configured()) captureSubmissionAlert(submitted);
        return submitted;
    }
    private void captureSubmissionAlert(Snapshot submitted) {
        var draft = submitted.draft();
        var excludedActors = new ArrayList<String>(100);
        excludedActors.add(draft.owner());
        submitted.authors().stream().filter(actor -> !actor.equals(draft.owner())).limit(99).forEach(excludedActors::add);
        String name = jdbc.sql("SELECT name FROM " + definitionsTable(draft.kind()) + " WHERE id=:definition")
                .param("definition", draft.definitionId()).query(String.class).single();
        name = name.replaceAll("[\\p{Cc}\\p{Cf}]", "");
        if (name.length() > 200) {
            name = name.substring(0, Character.isHighSurrogate(name.charAt(199)) ? 199 : 200);
        }
        if (name.isBlank()) name = "Untitled";
        UUID eventId = UUID.randomUUID();
        String payload = write(Map.of("eventId", eventId.toString(), "kind", draft.kind().name(),
                "definitionId", draft.definitionId().toString(), "definitionName", name,
                "draftId", draft.id().toString(), "revision", draft.revision(),
                "excludedActors", excludedActors, "createdAt", draft.updatedAt().toString()));
        jdbc.sql("""
                INSERT INTO application.authoring_submission_alert(id,draft_id,revision,payload,created_at,available_at)
                VALUES(:event,:draft,:revision,:payload,:now,:now)
                """).param("event", eventId).param("draft", draft.id()).param("revision", draft.revision())
                .param("payload", payload).param("now", Timestamp.from(draft.updatedAt())).update();
        events.publishEvent(new WorkflowWakeups.Work("dependencies"));
    }
    @Transactional
    public Snapshot transition(Kind kind,UUID definition,AuthoringAccess.Actor actor,Command command,String action) {
        actor.requireEditor(kind);lock(kind,definition);var draft=active(kind,definition,actor.id());if(draft==null)throw missing();expected(draft,command.revision());
        note(command.note());
        if(action.equals("WITHDRAWN")&&!draft.state().equals("SUBMITTED"))throw conflict("Only submitted drafts can be withdrawn");
        String state=action.equals("DISCARDED")?"DISCARDED":"DRAFT";
        return snapshot(change(draft,draft.content(),state,draft.baseVersion(),draft.acknowledgements(),draft.requiredUpdates(),command.note(),null,actor.id(),action));
    }
    @Transactional
    public Snapshot rebase(Kind kind,UUID definition,AuthoringAccess.Actor actor,Command command,int expectedPublished) {
        actor.requireEditor(kind);
        // Old cached clients must not acknowledge an old XML document as the latest base.
        throw conflict("Acknowledgement-only updates are no longer supported. Start from latest published version to continue");
    }
    @Transactional
    public Snapshot restartLatest(Kind kind,UUID definition,AuthoringAccess.Actor actor,long revision,int expectedPublished) {
        actor.requireEditor(kind);lock(kind,definition);
        var draft=active(kind,definition,actor.id());if(draft==null)throw missing();expected(draft,revision);
        int published=latest(kind,definition);
        if(published<=0||published!=expectedPublished)throw conflict("Published version changed again. Refresh before starting from the latest published version. Your draft is preserved");
        if(draft.baseVersion()==published)throw conflict("This draft is already based on the latest published version");
        UUID source;long sourceLock;String content;
        if(kind==Kind.WORKFLOW) {
            var version=workflowVersions.findByWorkflowDefinitionIdAndVersion(definition,published)
                    .filter(v->v.getStatus()==WorkflowVersionStatus.PUBLISHED).orElseThrow(()->missing());
            source=version.getId();sourceLock=version.getLockVersion();content=version.getBpmnXml();
        } else {
            var version=decisionVersions.findByDecisionDefinitionIdAndVersion(definition,published)
                    .filter(v->v.getStatus()==DecisionVersionStatus.PUBLISHED).orElseThrow(()->missing());
            source=version.getId();sourceLock=version.getLockVersion();content=version.getDmnXml();
        }
        // Saved XML/history remains append-only. Only this owner's active working copy is replaced,
        // after an explicit confirmation bound to the displayed draft revision and published version.
        jdbc.sql("UPDATE application.authoring_draft SET source_version_id=:source,source_lock_version=:lock WHERE id=:id")
                .param("source",source).param("lock",sourceLock).param("id",draft.id()).update();
        return snapshot(change(draft,content,"DRAFT",published,"{}","[]","Started from published v"+published,null,actor.id(),"RESTARTED_FROM_PUBLISHED"));
    }
    @Transactional(readOnly=true)
    public Page<Candidate> candidates(Kind kind,UUID definition,AuthoringAccess.Actor actor,int page,int size) {
        actor.requirePublisher(kind);int published=latest(kind,definition);bounds(page,size);
        String candidatesForDefinition = SUBMITTED_CANDIDATES + " AND definition_id=:definition";
        long total=jdbc.sql("SELECT count(*) " + candidatesForDefinition).param("kind",kind.name()).param("definition",definition).query(Long.class).single();
        var items=jdbc.sql("SELECT id,owner_actor,revision,base_version,state,note,updated_at,needs_review " + candidatesForDefinition + " ORDER BY updated_at DESC,id LIMIT :size OFFSET :offset")
                .param("kind",kind.name()).param("definition",definition).param("size",size).param("offset",(long)page*size)
                .query((r,n)->new Candidate(r.getObject(1,UUID.class),r.getString(2),r.getLong(3),r.getInt(4),r.getString(5),r.getString(6),r.getTimestamp(7).toInstant(),r.getInt(4)!=published,r.getBoolean(8))).list();
        return new Page<>(items,page,size,total);
    }
    @Transactional(readOnly = true)
    public AwaitingPublication awaitingPublication(Kind kind, AuthoringAccess.Actor actor) {
        actor.requirePublisher(kind);
        String type = kind == Kind.WORKFLOW ? "v.workflow_type" : "'DECISION'";
        var items = jdbc.sql("""
                SELECT s.definition_id, v.name, %s, s.draft_count, s.latest_submitted_at
                FROM (SELECT definition_id, count(*) AS draft_count, max(updated_at) AS latest_submitted_at
                      %s GROUP BY definition_id) s
                JOIN %s v ON v.id=s.definition_id
                ORDER BY s.latest_submitted_at DESC, s.definition_id
                """.formatted(type, SUBMITTED_CANDIDATES, definitionsTable(kind)))
                .param("kind", kind.name())
                .query((row, index) -> new AwaitingItem(row.getObject(1, UUID.class), row.getString(2), row.getString(3),
                        row.getInt(4), row.getTimestamp(5).toInstant())).list();
        return new AwaitingPublication(items);
    }
    @Transactional(readOnly=true)
    public Snapshot preview(Kind kind,UUID definition,UUID id,long revision,AuthoringAccess.Actor actor) {
        var draft=load(kind,definition,id);readable(draft,actor);
        var saved=jdbc.sql("SELECT * FROM application.authoring_revision WHERE draft_id=:id AND revision=:revision").param("id",id).param("revision",revision)
                .query((r,n)->new Draft(draft.id(),kind,definition,draft.owner(),r.getInt("base_version"),draft.sourceVersionId(),draft.sourceLockVersion(),r.getString("content"),revision,r.getString("state"),r.getString("acknowledgements"),r.getString("required_updates"),r.getString("note"),draft.publishedVersion(),draft.createdAt(),r.getTimestamp("occurred_at").toInstant())).optional().orElseThrow(()->missing());
        return snapshot(saved);
    }
    @Transactional
    public Snapshot inspect(Kind kind,UUID definition,UUID id,long revision,AuthoringAccess.Actor actor) {
        var snapshot=preview(kind,definition,id,revision,actor);
        audit.record(DefinitionAuditType.valueOf(kind.name()),definition,definitionKey(kind,definition),null,DefinitionAuditAction.DRAFT_SAVED,actor.id(),"Saved personal revision viewed read-only",
                Map.of("event","PREVIEWED","draftId",id.toString(),"revision",revision,"owner",snapshot.draft().owner(),"contentSha256",snapshot.contentSha256()));
        return snapshot;
    }
    @Transactional(readOnly=true)
    public Page<Revision> history(Kind kind,UUID definition,UUID id,AuthoringAccess.Actor actor,int page,int size) {
        var draft=load(kind,definition,id);readable(draft,actor);bounds(page,size);
        long total=jdbc.sql("SELECT count(*) FROM application.authoring_revision WHERE draft_id=:id").param("id",id).query(Long.class).single();
        var items=jdbc.sql("SELECT revision,content_sha256,state,action,actor,occurred_at,note FROM application.authoring_revision WHERE draft_id=:id ORDER BY revision DESC LIMIT :size OFFSET :offset")
                .param("id",id).param("size",size).param("offset",(long)page*size).query((r,n)->new Revision(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getTimestamp(6).toInstant(),r.getString(7))).list();
        return new Page<>(items,page,size,total);
    }
    @Transactional
    public int publish(Kind kind,UUID definition,UUID id,AuthoringAccess.Actor actor,long revision,String hash,int expectedBase,String publicationNote) {
        actor.requirePublisher(kind);note(publicationNote);lock(kind,definition);var draft=load(kind,definition,id);
        expected(draft,revision);
        if(!draft.state().equals("SUBMITTED"))throw conflict("Only an explicitly submitted revision can be published");
        if(actor.id().equals(draft.owner())||jdbc.sql("SELECT count(*) FROM application.authoring_contributor WHERE draft_id=:id AND actor=:actor").param("id",id).param("actor",actor.id()).query(Long.class).single()>0)
            throw AuthoringAccess.denied("A publisher cannot publish their own draft or a draft they authored");
        if(!DefinitionAuditService.contentSha256(draft.content()).equals(hash)||draft.baseVersion()!=expectedBase)throw conflict("The selected preview changed; reload it before publishing");
        ready(draft);int number=latest(kind,definition)+1;Instant now=clock.instant();String executable;
        if(kind==Kind.WORKFLOW) {
            var entity=workflows.findLockedById(definition).orElseThrow(()->missing());
            var canonical=workflowVersions.findByWorkflowDefinitionIdAndStatus(definition,WorkflowVersionStatus.DRAFT)
                    .orElseGet(()->workflowVersions.saveAndFlush(new WorkflowVersionEntity(UUID.randomUUID(),definition,number,draft.content(),draft.owner(),now)));
            if(canonical.getVersion()!=number)throw conflict("The system draft version is inconsistent; publication requires operator review");
            canonical.updateDraft(draft.content());
            canonical.draftAuthor(draft.owner(),draft.createdAt());
            review.acknowledgePersonalPublication(definition,canonical,acknowledgements(draft));
            var checked=validation.validate(entity,canonical);if(!checked.valid())throw conflict("Validation changed; ask the editor to review the draft");
            executable=checked.preparedBpmn().executableXml();var deployed=flowable.deploy(entity.getKey(),number,executable);
            canonical.publish(deployed.deploymentId(),deployed.processDefinitionId(),actor.id(),now);entity.published(number,actor.id(),now);
            dependencies.saveAll(checked.preparedBpmn().reusableReferences().stream().map(r->new WorkflowDependencyEntity(UUID.randomUUID(),definition,number,r.callActivityElementId(),r.childWorkflowDefinitionId(),r.childWorkflowVersion(),now)).toList());
            workflowVersions.flush();if(entity.getWorkflowType()==WorkflowType.REUSABLE)review.capturePublication("REUSABLE",definition,number);
        } else {
            var entity=decisions.findLockedById(definition).orElseThrow(()->missing());
            var canonical=decisionVersions.findByDecisionDefinitionIdAndStatus(definition,DecisionVersionStatus.DRAFT)
                    .orElseGet(()->decisionVersions.saveAndFlush(new DecisionVersionEntity(UUID.randomUUID(),definition,number,draft.content(),draft.owner(),now)));
            if(canonical.getVersion()!=number)throw conflict("The system decision draft version is inconsistent; publication requires operator review");
            canonical.updateDraft(draft.content());canonical.draftAuthor(draft.owner(),draft.createdAt());var prepared=dmn.prepare(draft.content(),entity.getKey(),number,entity.getName());
            executable=prepared.executableXml();decisionFlowable.validate(executable);var deployed=decisionFlowable.deploy(entity.getKey(),number,prepared);
            canonical.publish(deployed.deploymentId(),deployed.decisionId(),deployed.decisionKey(),actor.id(),now);entity.published(number,actor.id(),now);decisionVersions.flush();
            review.capturePublication("DMN",definition,number);
        }
        change(draft,draft.content(),"PUBLISHED",draft.baseVersion(),draft.acknowledgements(),draft.requiredUpdates(),publicationNote,number,actor.id(),"PUBLISHED");
        audit.record(DefinitionAuditType.valueOf(kind.name()),definition,definitionKey(kind,definition),number,DefinitionAuditAction.PUBLISHED,actor.id(),"Submitted personal draft published",
                Map.of("draftId",id.toString(),"submittedRevision",revision,"owner",draft.owner(),"publisher",actor.id(),"contentSha256",hash,"executableXml",executable,"executableSha256",DefinitionAuditService.contentSha256(executable),"note",publicationNote));
        return number;
    }
    @Transactional
    public Export export(Kind kind,UUID definition,UUID id,long revision,AuthoringAccess.Actor actor) {
        var draft=preview(kind,definition,id,revision,actor).draft();String hash=DefinitionAuditService.contentSha256(draft.content());
        audit.record(DefinitionAuditType.valueOf(kind.name()),definition,definitionKey(kind,definition),null,DefinitionAuditAction.DRAFT_SAVED,actor.id(),"Saved personal revision exported as XML",
                Map.of("event","EXPORTED","draftId",id.toString(),"revision",revision,"contentSha256",hash));
        return new Export(definitionKey(kind,definition)+"-draft-"+id+"-r"+revision+".xml",draft.content(),hash);
    }
    @Transactional
    public Export exportPublished(Kind kind,UUID definition,int version,AuthoringAccess.Actor actor) {
        actor.requireAccess(kind);
        String content;
        if(kind==Kind.WORKFLOW)content=workflowVersions.findByWorkflowDefinitionIdAndVersion(definition,version).filter(v->v.getStatus()==WorkflowVersionStatus.PUBLISHED).orElseThrow(()->missing()).getBpmnXml();
        else content=decisionVersions.findByDecisionDefinitionIdAndVersion(definition,version).filter(v->v.getStatus()==DecisionVersionStatus.PUBLISHED).orElseThrow(()->missing()).getDmnXml();
        String hash=DefinitionAuditService.contentSha256(content);
        audit.record(DefinitionAuditType.valueOf(kind.name()),definition,definitionKey(kind,definition),version,DefinitionAuditAction.DRAFT_SAVED,actor.id(),"Published version exported as XML",Map.of("event","EXPORTED","version",version,"contentSha256",hash));
        return new Export(definitionKey(kind,definition)+"-v"+version+".xml",content,hash);
    }
    private void ready(Draft draft) {
        var snapshot=snapshot(draft);
        if(snapshot.staleBase())throw conflict("A newer workflow version has been published. Update to the latest version to continue.");
        if(!snapshot.updates().isEmpty())throw conflict("The editor must Apply or Keep all dependency updates and resubmit");
        var issues=validate(draft);if(!issues.isEmpty())throw conflict(String.join("; ",issues));
    }
    private Snapshot snapshot(Draft draft) {
        var updates=updates(draft);String fingerprint=DefinitionAuditService.contentSha256(draft.revision()+":"+write(updates));
        // Stay within JavaScript's exact integer range for the gateway/browser contract.
        long reviewRevision=Long.parseLong(fingerprint.substring(0,12),16);
        var authors=jdbc.sql("SELECT actor FROM application.authoring_contributor WHERE draft_id=:id ORDER BY actor").param("id",draft.id()).query(String.class).list();
        int published=latest(draft.kind(),draft.definitionId());
        return new Snapshot(draft,reviewRevision,updates,draft.baseVersion()!=published,DefinitionAuditService.contentSha256(draft.content()),authors,published);
    }
    private List<WorkflowDependencyReview.Update> updates(Draft draft) {
        if(draft.kind()==Kind.DECISION)return List.of();
        var found=new TreeMap<String,WorkflowDependencyReview.Update>();
        for(var update:read(draft.requiredUpdates(),new TypeReference<List<WorkflowDependencyReview.Update>>(){}))found.put(key(update),update);
        try {
            var pins=bindings.read(draft.content());
            found.entrySet().removeIf(e->pins.stream().noneMatch(p->key(p).equals(e.getKey())));
            for(var update:review.newerForXml(draft.content()))found.merge(key(update),update,(a,b)->a.targetVersion()>b.targetVersion()?a:b);
        }catch(ApiException invalidDraft){ /* A malformed saved draft remains recoverable; validation still fails closed. */ }
        var acknowledged=acknowledgements(draft);
        return found.values().stream().filter(u->acknowledged.getOrDefault(key(u),0)<u.targetVersion()).toList();
    }
    private Draft editable(Kind kind,UUID definition,AuthoringAccess.Actor actor,long revision) {
        actor.requireEditor(kind);lock(kind,definition);var draft=active(kind,definition,actor.id());if(draft==null)throw missing();expected(draft,revision);
        if(!draft.state().equals("DRAFT"))throw conflict("Withdraw the submitted revision before editing");return draft;
    }
    private Draft change(Draft draft,String content,String state,int base,String acknowledgements,String required,String note,Integer published,String actor,String action) {
        int changed=jdbc.sql("UPDATE application.authoring_draft SET content=:content,state=:state,base_version=:base,acknowledgements=:ack,required_updates=:required,note=:note,published_version=:published,revision=revision+1,updated_at=:now WHERE id=:id AND revision=:revision")
                .param("content",content).param("state",state).param("base",base).param("ack",acknowledgements).param("required",required).param("note",note)
                .param("published",published,Types.INTEGER).param("now",Timestamp.from(clock.instant())).param("id",draft.id()).param("revision",draft.revision()).update();
        if(changed!=1)throw conflict("Draft changed in another session; reload before saving");
        var next=load(draft.kind(),draft.definitionId(),draft.id());capture(next,actor,action);return next;
    }
    private void capture(Draft draft,String actor,String action) {
        jdbc.sql("UPDATE application.authoring_draft SET needs_review=:pending WHERE id=:id").param("pending",!updates(draft).isEmpty()).param("id",draft.id()).update();
        jdbc.sql("INSERT INTO application.authoring_revision(draft_id,revision,content,content_sha256,base_version,state,acknowledgements,required_updates,note,action,actor,occurred_at) VALUES(:id,:revision,:content,:hash,:base,:state,:ack,:required,:note,:action,:actor,:now)")
                .param("id",draft.id()).param("revision",draft.revision()).param("content",draft.content()).param("hash",DefinitionAuditService.contentSha256(draft.content())).param("base",draft.baseVersion()).param("state",draft.state())
                .param("ack",draft.acknowledgements()).param("required",draft.requiredUpdates()).param("note",draft.note()).param("action",action).param("actor",actor).param("now",Timestamp.from(draft.updatedAt())).update();
        audit.record(DefinitionAuditType.valueOf(draft.kind().name()),draft.definitionId(),definitionKey(draft.kind(),draft.definitionId()),null,action.equals("CREATED")?DefinitionAuditAction.DRAFT_CREATED:DefinitionAuditAction.DRAFT_SAVED,
                actor,"Personal draft "+action.toLowerCase(Locale.ROOT).replace('_',' '),Map.of("event",action,"draftId",draft.id().toString(),"revision",draft.revision(),"owner",draft.owner(),"baseVersion",draft.baseVersion(),"contentSha256",DefinitionAuditService.contentSha256(draft.content()),"note",draft.note()));
    }
    private Draft active(Kind kind,UUID definition,String actor) {
        return jdbc.sql("SELECT * FROM application.authoring_draft WHERE definition_type=:kind AND definition_id=:definition AND owner_actor=:owner AND state IN ('DRAFT','SUBMITTED')")
                .param("kind",kind.name()).param("definition",definition).param("owner",actor).query(MAPPER).optional().orElse(null);
    }
    private Draft load(Kind kind,UUID definition,UUID id) {
        return jdbc.sql("SELECT * FROM application.authoring_draft WHERE id=:id AND definition_type=:kind AND definition_id=:definition")
                .param("id",id).param("kind",kind.name()).param("definition",definition).query(MAPPER).optional().orElseThrow(()->missing());
    }
    private void readable(Draft draft,AuthoringAccess.Actor actor) {
        actor.requireAccess(draft.kind());
        if(actor.id().equals(draft.owner()))return;
        if(!actor.publisher()||!List.of("SUBMITTED","PUBLISHED").contains(draft.state()))throw missing();
    }
    private void contributor(UUID draft,String actor) {jdbc.sql("INSERT INTO application.authoring_contributor(draft_id,actor) VALUES(:draft,:actor)").param("draft",draft).param("actor",actor).update();}
    private static String definitionsTable(Kind kind) {
        return kind == Kind.WORKFLOW ? "application.workflow_definition" : "application.decision_definition";
    }
    private int latest(Kind kind,UUID definition) {
        Integer version=kind==Kind.WORKFLOW?workflows.findById(definition).orElseThrow(()->missing()).getLatestPublishedVersion():decisions.findById(definition).orElseThrow(()->missing()).getLatestPublishedVersion();return version==null?0:version;
    }
    private void lock(Kind kind,UUID definition) {if(kind==Kind.WORKFLOW)workflows.findLockedById(definition).orElseThrow(()->missing());else decisions.findLockedById(definition).orElseThrow(()->missing());}
    private String definitionKey(Kind kind,UUID definition) {return kind==Kind.WORKFLOW?workflows.findById(definition).orElseThrow(()->missing()).getKey():decisions.findById(definition).orElseThrow(()->missing()).getKey();}
    private Map<String,Integer> acknowledgements(Draft draft) {return new LinkedHashMap<>(read(draft.acknowledgements(),new TypeReference<Map<String,Integer>>(){}));}
    private static String key(WorkflowDependencyReview.Update u){return u.kind()+"|"+u.elementId()+"|"+u.dependencyId();}
    private static String key(DependencyBindings.Binding p){return p.kind()+"|"+p.elementId()+"|"+p.dependencyId();}
    private String write(Object value) {try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Could not capture authoring revision",e);}}
    private <T>T read(String value,TypeReference<T> type) {try{return json.readValue(value,type);}catch(Exception e){throw new IllegalStateException("Invalid stored authoring state",e);}}
    private static void expected(Draft draft,long revision){if(draft.revision()!=revision)throw conflict("Draft changed in another session; reload before saving");}
    private static void checkContent(String content){if(content==null||content.isBlank()||content.length()>2_000_000)throw new ApiException(HttpStatus.BAD_REQUEST,"DRAFT_CONTENT_INVALID","XML must contain 1 to 2000000 characters");}
    private static void note(String note){if(note==null||note.isBlank()||note.length()>500)throw new ApiException(HttpStatus.BAD_REQUEST,"AUDIT_NOTE_REQUIRED","An audit note of 1 to 500 characters is required");}
    private static void bounds(int page,int size){if(page<0||page>100000||size<1||size>100)throw new ApiException(HttpStatus.BAD_REQUEST,"PAGE_INVALID","Invalid page");}
    private static ApiException conflict(String message){return new ApiException(HttpStatus.CONFLICT,"PERSONAL_DRAFT_CHANGED",message);}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"PERSONAL_DRAFT_NOT_FOUND","Draft or definition not found");}
}
