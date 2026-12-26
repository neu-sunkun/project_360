package com.uobkh.caseapi.configuration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.uobkh.caseapi.casehandling.CasePayloadFields;
import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.configuration.ConfigurationAuthoringAccess.Actor;
import com.uobkh.caseapi.configuration.ConfigurationAuthoringDtos.*;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Transactional personal configuration drafts; only independent publication changes operational data. */
@Service
@Transactional
public class ConfigurationAuthoringService {
    private static final String DRAFT="DRAFT",SUBMITTED="SUBMITTED",PUBLISHED="PUBLISHED",DISCARDED="DISCARDED";
    private static final String SUMMARY_SELECT="""
            SELECT d.id,d.resource_key,d.owner_actor,d.base_version,d.revision,d.state,d.note,
                   d.published_version,d.updated_at,r.latest_version
            FROM configuration_authoring_draft d JOIN configuration_authoring_resource r USING(resource_key)
            """;
    private final JdbcTemplate jdbc;
    private final ConfigurationService configuration;
    private final WorkflowServiceClient workflows;
    private final ObjectMapper json;
    private final Clock clock;

    public ConfigurationAuthoringService(JdbcTemplate jdbc,ConfigurationService configuration,
            WorkflowServiceClient workflows,ObjectMapper json,Clock clock) {
        this.jdbc=jdbc;this.configuration=configuration;this.workflows=workflows;
        this.json=json.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);this.clock=clock;
    }
    private record Draft(UUID id,String resource,String owner,int base,String content,long revision,String state,
                         String note,Integer published,Instant updatedAt) { }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Summary> mine(Actor actor,int page,int size) {
        actor.requireEditor();
        bounds(page,size);
        long total=count("SELECT count(*) FROM configuration_authoring_draft WHERE owner_actor=?",actor.actor());
        var items=jdbc.query(SUMMARY_SELECT+" WHERE owner_actor=? ORDER BY updated_at DESC,id LIMIT ? OFFSET ?",
                (rs,row)->mapSummary(rs),actor.actor(),size,(long)page*size);
        return new Page<>(items,page,size,total,pages(total,size));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Summary> candidates(Actor actor,int page,int size) {
        actor.requirePublisher();bounds(page,size);
        long total=count("SELECT count(*) FROM configuration_authoring_draft WHERE state='SUBMITTED'");
        var items=jdbc.query(SUMMARY_SELECT+" WHERE state='SUBMITTED' ORDER BY updated_at DESC,id LIMIT ? OFFSET ?",
                (rs,row)->mapSummary(rs),size,(long)page*size);
        return new Page<>(items,page,size,total,pages(total,size));
    }
    public Snapshot open(Actor actor,String resourceKey,Content initial) {
        actor.requireEditor();key(resourceKey);lock(resourceKey);
        var existing=jdbc.query("SELECT * FROM configuration_authoring_draft WHERE resource_key=? AND owner_actor=? AND state IN ('DRAFT','SUBMITTED')",
                (rs,row)->map(rs),resourceKey,actor.actor());
        if(!existing.isEmpty())return currentSnapshot(existing.getFirst(),actor);
        if(count("SELECT count(*) FROM configuration_authoring_draft WHERE resource_key=? AND state IN ('DRAFT','SUBMITTED')",resourceKey)>=100)
            throw conflict("This configuration already has the maximum number of active drafts");
        int latest=latest(resourceKey);
        Content content=latest>0?publishedContent(resourceKey,latest):initial;
        if(content==null)throw invalid("New configurations require initial content");
        String body=content(resourceKey,withCurrentPayloadFields(resourceKey,content));
        UUID id=UUID.randomUUID();Instant now=clock.instant();
        jdbc.update("INSERT INTO configuration_authoring_draft(id,resource_key,owner_actor,base_version,content,revision,state,note,created_at,updated_at) VALUES(?,?,?,?,?,1,'DRAFT','',?,?)",
                id,resourceKey,actor.actor(),latest,body,Timestamp.from(now),Timestamp.from(now));
        jdbc.update("INSERT INTO configuration_authoring_contributor(draft_id,actor) VALUES(?,?)",id,actor.actor());
        Draft created=load(id);revision(created,"CREATED",actor.actor());return snapshot(created,actor);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Snapshot get(Actor actor,UUID id) {var draft=load(id);readable(draft,actor);return currentSnapshot(draft,actor);}
    public Snapshot save(Actor actor,UUID id,long expected,Content content) {
        var draft=owned(actor,id,expected);editable(draft);
        return snapshot(change(draft,content(draft.resource(),content),draft.base(),DRAFT,"",null,"SAVED",actor),actor);
    }
    @Transactional(readOnly=true)
    public Validation validate(Actor actor,UUID id,long expected) {
        actor.requireEditor();var draft=load(id);owner(draft,actor);expected(draft,expected);
        var errors=errors(read(draft.content()),draft.resource(),true);return new Validation(errors.isEmpty(),errors);
    }
    public Snapshot submit(Actor actor,UUID id,long expected,String note) {
        var draft=owned(actor,id,expected);editable(draft);note(note);current(draft);valid(draft,true);
        return snapshot(change(draft,draft.content(),draft.base(),SUBMITTED,note,null,"SUBMITTED",actor),actor);
    }
    public Snapshot archive(Actor actor,UUID id,long expected,String note) {
        var draft=owned(actor,id,expected);note(note);
        if(!List.of(DRAFT,SUBMITTED).contains(draft.state()))throw conflict("Only an active draft can be archived");
        return snapshot(change(draft,draft.content(),draft.base(),DISCARDED,note,null,"ARCHIVED",actor),actor);
    }
    public Snapshot restart(Actor actor,UUID id,long expected,int expectedPublished) {
        var draft=owned(actor,id,expected);
        if(!List.of(DRAFT,SUBMITTED).contains(draft.state()))throw conflict("Only an active draft can restart");
        int latest=latest(draft.resource());
        if(latest==0||latest!=expectedPublished)throw conflict("The latest published configuration changed; reload before restarting");
        String body=write(withCurrentPayloadFields(draft.resource(),publishedContent(draft.resource(),latest)));
        return snapshot(change(draft,body,latest,DRAFT,"Restarted from published V"+latest,null,"RESTARTED_FROM_PUBLISHED",actor),actor);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<RevisionSummary> history(Actor actor,UUID id,int page,int size) {
        bounds(page,size);var draft=load(id);readable(draft,actor);
        String filter = revisionFilter(draft, actor);
        long total=count("SELECT count(*) FROM configuration_authoring_revision WHERE "+filter,id);
        var items=jdbc.query("SELECT revision,base_version,state,note,action,actor,occurred_at,content_sha256 FROM configuration_authoring_revision WHERE "+
                        filter+" ORDER BY revision DESC LIMIT ? OFFSET ?",
                (rs,row)->new RevisionSummary(id,rs.getLong("revision"),rs.getInt("base_version"),rs.getString("state"),
                        rs.getString("note"),rs.getString("action"),rs.getString("actor"),rs.getTimestamp("occurred_at").toInstant(),rs.getString("content_sha256")),id,size,(long)page*size);
        return new Page<>(items,page,size,total,pages(total,size));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Snapshot preview(Actor actor,UUID id,long revision) {
        var draft=load(id);readable(draft,actor);
        var rows=jdbc.query("SELECT * FROM configuration_authoring_revision WHERE "+revisionFilter(draft,actor)+" AND revision=?",
                (rs,row)->new Draft(id,draft.resource(),draft.owner(),rs.getInt("base_version"),rs.getString("content"),
                        rs.getLong("revision"),rs.getString("state"),rs.getString("note"),draft.published(),rs.getTimestamp("occurred_at").toInstant()),id,revision);
        if(rows.isEmpty())throw missing();return snapshot(rows.getFirst(),actor);
    }
    private static String revisionFilter(Draft draft, Actor actor) {
        return draft.owner().equals(actor.actor()) ? "draft_id=?" : "draft_id=? AND state IN ('SUBMITTED','PUBLISHED')";
    }
    public Snapshot publish(Actor actor,UUID id,PublishRequest command) {
        actor.requirePublisher();
        note(command.note());
        Draft initial = load(id);
        readable(initial, actor);
        lock(initial.resource());
        Draft draft = load(id);
        readable(draft, actor);
        expected(draft,command.revision());
        if(!SUBMITTED.equals(draft.state()))throw conflict("Only an explicitly submitted revision can be published");
        if(actor.actor().equals(draft.owner())||contributors(id).contains(actor.actor()))throw new ApiException(HttpStatus.FORBIDDEN,
                "CONFIGURATION_SELF_PUBLICATION_FORBIDDEN","A draft owner or contributor cannot publish their own work");
        var selected = jdbc.query("""
                SELECT content,content_sha256,base_version
                FROM configuration_authoring_revision
                WHERE draft_id=? AND revision=? AND state='SUBMITTED'
                """, (rs,row) -> new SubmittedRevision(rs.getString("content"),
                        rs.getString("content_sha256"),rs.getInt("base_version")),id,command.revision());
        if(selected.isEmpty())throw conflict("The submitted revision is no longer available");
        var revision = selected.getFirst();
        if(!revision.hash().equals(command.contentSha256())||!revision.hash().equals(sha(revision.content()))
                ||!revision.content().equals(draft.content())||revision.base()!=command.baseVersion()
                ||revision.base()!=draft.base())
            throw conflict("The selected content or published base changed");
        current(draft);
        // The operational service rechecks the current published MAIN catalogue before applying.
        valid(draft,false);
        Content body=read(revision.content());configuration.applyApproved(body,actor.actor(),command.note());
        int version=latest(draft.resource())+1;
        jdbc.update("INSERT INTO configuration_authoring_publication(resource_key,version,content,content_sha256,actor,published_at,draft_id,revision) VALUES(?,?,?,?,?,?,?,?)",
                draft.resource(),version,revision.content(),revision.hash(),actor.actor(),Timestamp.from(clock.instant()),id,draft.revision());
        jdbc.update("UPDATE configuration_authoring_resource SET latest_version=? WHERE resource_key=?",version,draft.resource());
        return snapshot(change(draft,revision.content(),revision.base(),PUBLISHED,command.note(),version,"PUBLISHED",actor),actor);
    }
    private record SubmittedRevision(String content,String hash,int base) { }
    private Draft owned(Actor actor,UUID id,long expected) {
        actor.requireEditor();var initial=load(id);owner(initial,actor);lock(initial.resource());var draft=load(id);
        owner(draft,actor);expected(draft,expected);return draft;
    }
    private void lock(String resource) {
        jdbc.update("INSERT INTO configuration_authoring_resource(resource_key,latest_version) VALUES(?,0) ON CONFLICT (resource_key) DO NOTHING",resource);
        jdbc.queryForObject("SELECT latest_version FROM configuration_authoring_resource WHERE resource_key=? FOR UPDATE",Integer.class,resource);
        if(latest(resource)==0)captureLegacy(resource);
    }
    private void captureLegacy(String resource) {
        var rows=jdbc.query("SELECT id,updated_by,updated_at FROM request_type WHERE code=?",
                (rs,row)->new Object[]{rs.getLong("id"),rs.getString("updated_by"),rs.getTimestamp("updated_at")},resource);
        if(rows.isEmpty())return;
        var row=rows.getFirst();var response=configuration.get((Long)row[0]);
        var scheme=response.numberingSchemes().isEmpty()?null:response.numberingSchemes().getFirst();
        Content content=new Content(response.code(),response.name(),response.description(),response.workflowDefinitionKey(),
                scheme==null?null:new NumberingScheme(scheme.prefix(),scheme.effectiveFrom(),scheme.effectiveTo()),
                response.payloadFields());
        String body=write(content);
        jdbc.update("INSERT INTO configuration_authoring_publication(resource_key,version,content,content_sha256,actor,published_at) VALUES(?,1,?,?,?,?)",
                resource,body,sha(body),row[1],row[2]);
        jdbc.update("UPDATE configuration_authoring_resource SET latest_version=1 WHERE resource_key=?",resource);
    }
    private Content withCurrentPayloadFields(String resource,Content content) {
        if(content.payloadFields()!=null)return content;
        var fields=jdbc.queryForList("SELECT payload_fields FROM request_type WHERE code=?",String.class,resource);
        if(fields.isEmpty())return content;
        return new Content(content.code(),content.name(),content.description(),content.workflowDefinitionKey(),
                content.numberingScheme(),CasePayloadFields.read(json,fields.getFirst()));
    }
    private Draft change(Draft previous,String content,int base,String state,String note,Integer published,String action,Actor actor) {
        Instant now=clock.instant();
        int changed=jdbc.update("UPDATE configuration_authoring_draft SET content=?,base_version=?,revision=revision+1,state=?,note=?,published_version=?,updated_at=? WHERE id=? AND revision=?",
                content,base,state,note,published,Timestamp.from(now),previous.id(),previous.revision());
        if(changed!=1)throw conflict("The draft changed in another session");
        Draft next=load(previous.id());revision(next,action,actor.actor());return next;
    }
    private void revision(Draft draft,String action,String actor) {
        jdbc.update("INSERT INTO configuration_authoring_revision(draft_id,revision,base_version,content,content_sha256,state,note,action,actor,occurred_at) VALUES(?,?,?,?,?,?,?,?,?,?)",
                draft.id(),draft.revision(),draft.base(),draft.content(),sha(draft.content()),draft.state(),draft.note(),action,actor,Timestamp.from(draft.updatedAt()));
    }
    private Snapshot snapshot(Draft draft,Actor actor) {
        return snapshot(draft,actor,read(draft.content()));
    }
    private Snapshot currentSnapshot(Draft draft,Actor actor) {
        Content content=read(draft.content());
        // Resolve legacy fields for the editable view. The hash still identifies the stored revision.
        if(DRAFT.equals(draft.state()))content=withCurrentPayloadFields(draft.resource(),content);
        return snapshot(draft,actor,content);
    }
    private Snapshot snapshot(Draft draft,Actor actor,Content content) {
        int latest=latest(draft.resource());var contributors=contributors(draft.id());boolean stale=isStale(draft.state(),draft.base(),latest);
        boolean canPublish=actor.publisher()&&SUBMITTED.equals(draft.state())&&!stale&&!actor.actor().equals(draft.owner())
                &&!contributors.contains(actor.actor())&&load(draft.id()).revision()==draft.revision();
        return new Snapshot(summary(draft,latest),content,sha(draft.content()),latest,contributors,canPublish,stale);
    }
    private Summary summary(Draft draft,int latest){return new Summary(draft.id(),draft.resource(),draft.owner(),draft.revision(),draft.base(),
            draft.state(),draft.note(),draft.updatedAt(),draft.published(),latest,isStale(draft.state(),draft.base(),latest));}
    private static Summary mapSummary(ResultSet rs) throws SQLException {
        String state = rs.getString("state");
        int base = rs.getInt("base_version"), latest = rs.getInt("latest_version");
        return new Summary(rs.getObject("id", UUID.class), rs.getString("resource_key"), rs.getString("owner_actor"),
                rs.getLong("revision"), base, state, rs.getString("note"), rs.getTimestamp("updated_at").toInstant(),
                (Integer)rs.getObject("published_version"), latest, isStale(state,base,latest));
    }
    private static boolean isStale(String state,int base,int latest) {
        return (DRAFT.equals(state)||SUBMITTED.equals(state))&&base!=latest;
    }
    private List<String> contributors(UUID id){return jdbc.queryForList("SELECT actor FROM configuration_authoring_contributor WHERE draft_id=? ORDER BY actor",String.class,id);}
    private int latest(String resource){return jdbc.queryForObject("SELECT latest_version FROM configuration_authoring_resource WHERE resource_key=?",Integer.class,resource);}
    private Content publishedContent(String resource,int version){return read(jdbc.queryForObject("SELECT content FROM configuration_authoring_publication WHERE resource_key=? AND version=?",String.class,resource,version));}
    private Draft load(UUID id){var rows=jdbc.query("SELECT * FROM configuration_authoring_draft WHERE id=?",(rs,row)->map(rs),id);if(rows.isEmpty())throw missing();return rows.getFirst();}
    private static Draft map(ResultSet rs)throws SQLException{return new Draft(rs.getObject("id",UUID.class),rs.getString("resource_key"),rs.getString("owner_actor"),rs.getInt("base_version"),
            rs.getString("content"),rs.getLong("revision"),rs.getString("state"),rs.getString("note"),(Integer)rs.getObject("published_version"),rs.getTimestamp("updated_at").toInstant());}
    private static void readable(Draft draft,Actor actor){actor.requireAccess();if(!actor.actor().equals(draft.owner())&&(!actor.publisher()||!List.of(SUBMITTED,PUBLISHED).contains(draft.state())))throw missing();}
    private static void owner(Draft draft,Actor actor){if(!actor.actor().equals(draft.owner()))throw missing();}
    private static void editable(Draft draft){if(!DRAFT.equals(draft.state()))throw conflict("Submitted and archived revisions are read-only");}
    private static void expected(Draft draft,long revision){if(draft.revision()!=revision)throw conflict("The draft changed in another session; reload its saved revision");}
    private void current(Draft draft){if(draft.base()!=latest(draft.resource()))throw conflict("A newer configuration version was published. Start from the latest published version to continue.");}
    private void valid(Draft draft,boolean validateRoute){var errors=errors(read(draft.content()),draft.resource(),validateRoute);if(!errors.isEmpty())throw invalid(String.join("; ",errors));}
    private List<String> errors(Content body,String resource,boolean validateRoute) {
        var errors=new ArrayList<String>();
        if(body==null){errors.add("Configuration content is required");return errors;}
        if(!Objects.equals(resource,body.code()))errors.add("Configuration code cannot change");
        if(blank(body.name())||body.name().length()>160)errors.add("A name of at most 160 characters is required");
        if(body.description()!=null&&body.description().length()>1000)errors.add("Description must be at most 1000 characters");
        errors.addAll(CasePayloadFields.errors(body.payloadFields()));
        if(blank(body.workflowDefinitionKey())||body.workflowDefinitionKey().length()>120)errors.add("A published main workflow is required");
        else if(validateRoute&&workflows.publishedMainWorkflows().stream().noneMatch(item->item.workflowKey().equals(body.workflowDefinitionKey())))errors.add("The selected workflow is not a published MAIN workflow");
        var scheme=body.numberingScheme();
        if(scheme==null||scheme.prefix()==null||!scheme.prefix().matches("[A-Z0-9]{1,5}")||scheme.effectiveFrom()==null)errors.add("A one-to-five character uppercase prefix and effective-from date are required");
        else {
            if(scheme.effectiveTo()!=null&&scheme.effectiveTo().isBefore(scheme.effectiveFrom()))errors.add("Effective-to must be on or after effective-from");
            var ids=jdbc.queryForList("SELECT id FROM request_type WHERE code=?",Long.class,resource);
            if(!ids.isEmpty()) {
                var previous=configuration.get(ids.getFirst()).numberingSchemes();
                if(!previous.isEmpty()) {
                    var prior=previous.getFirst();var old=new NumberingScheme(prior.prefix(),prior.effectiveFrom(),prior.effectiveTo());
                    if(!old.equals(scheme)) {
                        if(!scheme.effectiveFrom().isAfter(prior.effectiveFrom()))errors.add("A new numbering version must start after the previous version");
                        if(scheme.effectiveFrom().isBefore(LocalDate.now(clock)))errors.add("A new numbering version cannot start in the past");
                    }
                }
            }
        }
        return List.copyOf(errors);
    }
    private String content(String resource,Content content){if(content==null||!resource.equals(content.code()))throw invalid("The content code must match the draft resource key");String value=write(content);if(value.length()>100_000)throw invalid("Configuration content is too large");return value;}
    private String write(Content content){try{return json.writeValueAsString(content);}catch(JsonProcessingException failure){throw invalid("Configuration content could not be saved");}}
    private Content read(String content){try{return json.readValue(content,Content.class);}catch(JsonProcessingException failure){throw new IllegalStateException("Saved configuration content is invalid",failure);}}
    private static String sha(String content){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));}catch(Exception failure){throw new IllegalStateException(failure);}}
    private long count(String query,Object...arguments){return Objects.requireNonNullElse(jdbc.queryForObject(query,Long.class,arguments),0L);}
    private static void key(String resource){if(resource==null||!resource.matches("[A-Z0-9_]{2,40}"))throw invalid("Configuration code must contain 2–40 uppercase letters, digits or underscores");}
    private static boolean blank(String value){return value==null||value.isBlank();}
    private static void note(String note){if(blank(note)||note.length()>500)throw invalid("A change reason of 1–500 characters is required");}
    private static void bounds(int page,int size){if(page<0||page>100_000||size<1||size>100)throw invalid("Invalid history page");}
    private static int pages(long total,int size){return total==0?0:Math.toIntExact((total-1)/size+1);}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"CONFIGURATION_DRAFT_NOT_FOUND","Configuration draft was not found");}
    private static ApiException conflict(String message){return new ApiException(HttpStatus.CONFLICT,"CONFIGURATION_DRAFT_CHANGED",message);}
    private static ApiException invalid(String message){return new ApiException(HttpStatus.BAD_REQUEST,"CONFIGURATION_DRAFT_INVALID",message);}
}
