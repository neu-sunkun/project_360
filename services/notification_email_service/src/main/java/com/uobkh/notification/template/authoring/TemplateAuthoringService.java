package com.uobkh.notification.template.authoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.common.ConfigurationAuditRepository;
import com.uobkh.notification.common.Keys;
import com.uobkh.notification.template.*;
import com.uobkh.notification.template.authoring.TemplateAuthoringAccess.Actor;
import com.uobkh.notification.template.authoring.TemplateAuthoringRepository.Draft;
import static com.uobkh.notification.template.authoring.TemplateAuthoringDtos.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Owner-scoped drafts and immutable publication evidence, separate from delivery's published projection. */
@Service
public class TemplateAuthoringService {
    private final TemplateAuthoringRepository repository;
    private final TemplateRepository published;
    private final TemplateDraftRepository shared;
    private final TemplateService templates;
    private final TemplateRenderer renderer;
    private final ConfigurationAuditRepository audit;
    private final ObjectMapper json;
    private final Clock clock;

    public TemplateAuthoringService(TemplateAuthoringRepository repository, TemplateRepository published, TemplateDraftRepository shared,
            TemplateService templates, TemplateRenderer renderer, ConfigurationAuditRepository audit,
            ObjectMapper json, Clock clock) {
        this.repository = repository; this.published = published; this.shared = shared; this.templates = templates;
        this.renderer = renderer; this.audit = audit; this.json = json; this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<Summary> mine(Actor actor, int page, int size) {
        actor.requireEditor();
        bounds(page, size);
        long total = repository.countByOwner(actor.actor());
        var items = repository.findByOwner(actor.actor(), size, (long) page * size).stream()
                .map(TemplateAuthoringService::summary).toList();
        return page(items, page, size, total);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<Summary> candidates(Actor actor, int page, int size) {
        actor.requirePublisher(); bounds(page, size);
        long total = repository.countSubmitted();
        var items = repository.findSubmitted(size, (long) page * size).stream()
                .map(TemplateAuthoringService::summary).toList();
        return page(items, page, size, total);
    }

    @Transactional
    public Snapshot open(Actor actor, OpenRequest request) {
        actor.requireEditor(); key(request.resourceKey()); published.lock(request.resourceKey());
        var active = repository.findActive(request.resourceKey(), actor.actor());
        if (active.isPresent()) return snapshot(active.get(), actor);
        long count = repository.countActive(request.resourceKey());
        if (count >= 100) throw conflict("This template already has the maximum number of active personal drafts");
        var existing = published.findLatest(request.resourceKey());
        var legacy = shared.find(request.resourceKey());
        boolean forkLegacy = Boolean.TRUE.equals(request.forkLegacy());
        if (forkLegacy && legacy.isEmpty())
            throw missing();
        if (!forkLegacy && existing.isEmpty() && legacy.isPresent())
            throw conflict("This key has a retained shared draft. Choose Open legacy draft to start from that content.");
        var fork = forkLegacy ? legacy : Optional.<TemplateDtos.TemplateDraftResponse>empty();
        Content content;
        if (fork.isPresent()) {
            var value = fork.get();
            content = new Content(value.key(), value.description(), value.subject(), value.textBody(), value.htmlBody());
        } else if (existing.isPresent()) {
            var value = existing.get();
            content = new Content(value.key(), value.description(), value.subject(), value.textBody(), value.htmlBody());
        } else if (request.content() != null) content = request.content();
        else content = new Content(request.resourceKey(), "", "", "", null);
        safe(content, request.resourceKey());
        UUID id = UUID.randomUUID(); Instant now = clock.instant(); String serialized = write(content);
        // A retained shared draft's original base is significant; never silently acknowledge a newer publication.
        int base = fork.isPresent()
                ? Objects.requireNonNullElse(fork.get().baseVersion(), 0) : existing.map(TemplateDtos.TemplateVersionResponse::version).orElse(0);
        repository.create(id, request.resourceKey(), actor.actor(), base, serialized, hash(serialized), now);
        contributor(id, actor.actor());
        fork.ifPresent(value -> inheritContributors(id, value));
        Draft draft = load(id);
        revision(draft, "CREATED", actor.actor());
        if (fork.isPresent()) {
            audit.record("TEMPLATE", draft.key(), "PERSONAL_DRAFT_FORKED", actor.actor(), Map.of(
                    "draftId", id.toString(), "revision", draft.revision(), "legacyRevision", fork.get().lockVersion(),
                    "baseVersion", draft.base(), "contentSha256", draft.hash()));
        } else event(draft, "PERSONAL_DRAFT_CREATED", actor.actor());
        return snapshot(draft, actor);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot get(Actor actor, UUID id) {
        Draft draft = load(id); readable(draft, actor); return snapshot(draft, actor);
    }

    @Transactional
    public Snapshot save(Actor actor, UUID id, SaveRequest request) {
        Draft draft = owned(actor, id, request.revision());
        if (!draft.state().equals("DRAFT")) throw conflict("A submitted revision is read-only; archive it or explicitly restart from the latest publication");
        safe(request.content(), draft.key());
        return snapshot(change(draft, write(request.content()), draft.base(), "DRAFT", draft.note(), null, "SAVED", actor.actor()), actor);
    }

    @Transactional(readOnly = true)
    public Validation validate(Actor actor, UUID id, long expectedRevision) {
        actor.requireEditor(); Draft draft = load(id); owner(draft, actor); expected(draft, expectedRevision);
        return validation(read(draft.content()));
    }

    @Transactional
    public Snapshot submit(Actor actor, UUID id, Command command) {
        note(command.note()); Draft draft = owned(actor, id, command.revision());
        if (!draft.state().equals("DRAFT")) throw conflict("Only an editable personal draft can be submitted");
        ready(draft);
        return snapshot(change(draft, draft.content(), draft.base(), "SUBMITTED", command.note(), null, "SUBMITTED", actor.actor()), actor);
    }

    @Transactional
    public Snapshot archive(Actor actor, UUID id, Command command) {
        note(command.note()); Draft draft = owned(actor, id, command.revision());
        if (!List.of("DRAFT", "SUBMITTED").contains(draft.state())) throw conflict("Only an active personal draft can be archived");
        return snapshot(change(draft, draft.content(), draft.base(), "DISCARDED", command.note(), null, "ARCHIVED", actor.actor()), actor);
    }

    @Transactional
    public Snapshot restart(Actor actor, UUID id, RestartRequest command) {
        Draft draft = owned(actor, id, command.revision());
        if (!List.of("DRAFT", "SUBMITTED").contains(draft.state())) throw conflict("Only an active personal draft can restart");
        int latest = latest(draft.key());
        if (latest != command.publishedVersion()) throw conflict("The latest published version changed; reopen before restarting");
        if (latest == 0) throw conflict("There is no published version to restart from");
        if (draft.base() == latest) throw conflict("This draft is already based on the latest published version");
        var current = published.find(draft.key(), latest).orElseThrow(TemplateAuthoringService::missing);
        String content = write(new Content(current.key(), current.description(), current.subject(), current.textBody(), current.htmlBody()));
        return snapshot(change(draft, content, latest, "DRAFT", "Started from latest published version", null, "RESTARTED_FROM_PUBLISHED", actor.actor()), actor);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<RevisionSummary> history(Actor actor, UUID id, int page, int size) {
        Draft draft = load(id); readable(draft, actor); bounds(page, size); int latest = latest(draft.key());
        boolean includePrivate = draft.owner().equals(actor.actor());
        long total = repository.countRevisions(id, includePrivate);
        var items = repository.findRevisions(id, includePrivate, size, (long) page * size).stream().map(row ->
                new RevisionSummary(id, draft.key(), draft.owner(), row.revision(), row.base(), row.state(), row.note(),
                        row.occurredAt(), row.publishedVersion(), latest, stale(row.state(), row.base(), latest), row.action(),
                        row.actor(), row.occurredAt(), row.hash())).toList();
        return page(items, page, size, total);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot preview(Actor actor, UUID id, long revision) {
        Draft current = load(id); readable(current, actor);
        Draft selected = loadRevision(current, revision);
        if (!current.owner().equals(actor.actor()) && !publishedOrSubmitted(selected.state())) throw missing();
        Snapshot result = snapshot(selected, actor);
        return new Snapshot(result.draft(), result.content(), result.contentSha256(), result.latestPublishedVersion(), result.contributors(),
                result.canPublish() && selected.revision() == current.revision() && current.state().equals("SUBMITTED"), result.staleBase());
    }

    @Transactional
    public Snapshot publish(Actor actor, UUID id, PublishRequest command) {
        actor.requirePublisher(); note(command.note());
        Draft draft = load(id); readable(draft, actor); published.lock(draft.key());
        draft = load(id); readable(draft, actor);
        if (!draft.state().equals("SUBMITTED")) throw conflict("Only an explicitly submitted revision can be published");
        if (draft.owner().equals(actor.actor()) || contributors(id).contains(actor.actor()))
            throw TemplateAuthoringAccess.denied("An owner or contributor cannot publish this draft; another Publisher is required");
        expected(draft, command.revision());
        if (!draft.hash().equals(command.contentSha256()) || draft.base() != command.baseVersion())
            throw conflict("The selected revision, hash or published base changed");
        Draft submitted = loadRevision(draft, command.revision());
        if (!submitted.state().equals("SUBMITTED") || submitted.base() != command.baseVersion()
                || !submitted.hash().equals(command.contentSha256()) || !hash(submitted.content()).equals(submitted.hash()))
            throw conflict("The saved submission no longer matches the selected revision");
        ready(submitted);
        Content content = read(submitted.content());
        var version = templates.createVersion(draft.key(), new TemplateDtos.CreateTemplateVersionRequest(content.description(),
                content.subject(), content.textBody(), content.htmlBody()), actor.actor());
        repository.recordPublication(draft, version.version(), actor.actor(), clock.instant());
        return snapshot(change(draft, submitted.content(), draft.base(), "PUBLISHED", command.note(), version.version(), "PUBLISHED", actor.actor()), actor);
    }

    private Draft owned(Actor actor, UUID id, long revision) {
        actor.requireEditor(); Draft draft = load(id); owner(draft, actor); published.lock(draft.key());
        draft = load(id); owner(draft, actor); expected(draft, revision); return draft;
    }
    private void owner(Draft draft, Actor actor) {
        if (!draft.owner().equals(actor.actor())) throw missing();
    }
    private void readable(Draft draft, Actor actor) {
        actor.requireAccess();
        if (!draft.owner().equals(actor.actor()) && !(actor.publisher() && publishedOrSubmitted(draft.state()))) throw missing();
    }
    private static boolean publishedOrSubmitted(String state) { return state.equals("SUBMITTED") || state.equals("PUBLISHED"); }
    private void ready(Draft draft) {
        if (draft.base() != latest(draft.key())) throw conflict("A newer template version has been published. Start from the latest published version to continue.");
        Validation validation = validation(read(draft.content()));
        if (!validation.valid()) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TEMPLATE_CONTENT", String.join("; ", validation.errors()));
    }
    private Validation validation(Content content) {
        List<String> errors = new ArrayList<>();
        if (content.subject().isBlank()) errors.add("Subject is required to publish");
        if (content.textBody().isBlank()) errors.add("Plain-text fallback is required to publish");
        try { renderer.validateSyntax(content.subject(), content.textBody(), content.htmlBody()); }
        catch (ApiException failure) { errors.add(failure.getMessage()); }
        return new Validation(errors.isEmpty(), List.copyOf(errors));
    }
    private Draft change(Draft draft, String content, int base, String state, String note, Integer version, String action, String actor) {
        Instant now = clock.instant(); String hash = hash(content);
        int count = repository.update(draft, content, hash, base, state, note, version, now);
        if (count != 1) throw conflict("The draft changed in another session");
        Draft changed = load(draft.id());
        if (List.of("SAVED", "RESTARTED_FROM_PUBLISHED").contains(action)) contributor(draft.id(), actor);
        revision(changed, action, actor); event(changed, action, actor); return changed;
    }
    private void revision(Draft draft, String action, String actor) {
        repository.recordRevision(draft, action, actor);
    }
    private void event(Draft draft, String action, String actor) {
        audit.record("TEMPLATE", draft.key(), action, actor, Map.of("draftId", draft.id().toString(), "revision", draft.revision(),
                "state", draft.state(), "contentSha256", draft.hash(), "baseVersion", draft.base()));
    }
    private void contributor(UUID id, String actor) {
        if (actor == null || actor.isBlank()) return;
        repository.addContributor(id, actor);
    }
    private void inheritContributors(UUID id, TemplateDtos.TemplateDraftResponse legacy) {
        contributor(id, legacy.createdBy());
        contributor(id, legacy.updatedBy());
        repository.inheritContributors(id, legacy.key(), legacy.lockVersion());
    }
    private List<String> contributors(UUID id) {
        return repository.contributors(id);
    }
    private Snapshot snapshot(Draft draft, Actor actor) {
        Summary summary = summary(draft); List<String> contributors = contributors(draft.id());
        boolean canPublish = actor.publisher() && draft.state().equals("SUBMITTED") && !summary.staleBase()
                && !draft.owner().equals(actor.actor()) && !contributors.contains(actor.actor());
        return new Snapshot(summary, read(draft.content()), draft.hash(), summary.latestPublishedVersion(), contributors, canPublish, summary.staleBase());
    }
    private Summary summary(Draft draft) {
        int latest = latest(draft.key());
        return new Summary(draft.id(), draft.key(), draft.owner(), draft.revision(), draft.base(), draft.state(), draft.note(), draft.updatedAt(),
                draft.publishedVersion(), latest, stale(draft.state(), draft.base(), latest));
    }
    private static Summary summary(TemplateAuthoringRepository.SummaryRow row) {
        return new Summary(row.id(), row.key(), row.owner(), row.revision(), row.base(), row.state(), row.note(), row.updatedAt(),
                row.publishedVersion(), row.latest(), stale(row.state(), row.base(), row.latest()));
    }
    private static boolean stale(String state, int base, int latest) {
        return (state.equals("DRAFT") || state.equals("SUBMITTED")) && base != latest;
    }
    private int latest(String key) { return published.nextVersion(key) - 1; }
    private Draft load(UUID id) {
        return repository.find(id).orElseThrow(TemplateAuthoringService::missing);
    }
    private Draft loadRevision(Draft draft, long revision) {
        return repository.findRevision(draft, revision).orElseThrow(TemplateAuthoringService::missing);
    }
    private String write(Content content) {
        try { return json.writeValueAsString(content); }
        catch (JsonProcessingException failure) { throw new IllegalStateException("Cannot serialize template authoring content", failure); }
    }
    private Content read(String content) {
        try { return json.readValue(content, Content.class); }
        catch (JsonProcessingException failure) { throw new IllegalStateException("Saved template authoring content is invalid", failure); }
    }
    private static String hash(String content) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
    private static void safe(Content content, String key) {
        if (content == null || !Objects.equals(content.key(), key) || content.subject() == null || content.textBody() == null
                || content.subject().length() > 1000 || content.textBody().length() > 100000
                || content.htmlBody() != null && content.htmlBody().length() > 200000
                || content.description() != null && content.description().length() > 500)
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TEMPLATE_DRAFT", "Draft content exceeds its limits or changes the template key");
        key(key);
    }
    private static void key(String key) {
        if (key == null || !key.matches(Keys.PATTERN)) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TEMPLATE_KEY", "Invalid template key");
    }
    private static void note(String note) {
        if (note == null || note.isBlank() || note.length() > 500)
            throw new ApiException(HttpStatus.BAD_REQUEST, "CHANGE_REASON_REQUIRED", "A change reason of 1 to 500 characters is required");
    }
    private static void expected(Draft draft, long revision) {
        if (draft.revision() != revision) throw conflict("The draft changed in another session; reopen the saved revision");
    }
    private static void bounds(int page, int size) {
        if (page < 0 || page > 100000 || size < 1 || size > 100)
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Page and size are outside their permitted bounds");
    }
    private static <T> Page<T> page(List<T> items, int page, int size, long total) {
        return new Page<>(items, page, size, total, total == 0 ? 0 : Math.toIntExact((total + size - 1) / size));
    }
    private static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND, "TEMPLATE_DRAFT_NOT_FOUND", "Personal template draft was not found"); }
    private static ApiException conflict(String message) { return new ApiException(HttpStatus.CONFLICT, "TEMPLATE_DRAFT_CHANGED", message); }
}
