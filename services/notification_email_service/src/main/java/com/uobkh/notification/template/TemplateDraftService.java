package com.uobkh.notification.template;

import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.common.ConfigurationAuditRepository;
import com.uobkh.notification.template.TemplateDtos.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class TemplateDraftService {
    private final TemplateRepository published;
    private final TemplateDraftRepository drafts;
    private final TemplateRenderer renderer;
    private final ConfigurationAuditRepository audit;
    private final Clock clock;

    public TemplateDraftService(TemplateRepository published, TemplateDraftRepository drafts,
            TemplateRenderer renderer, ConfigurationAuditRepository audit, Clock clock) {
        this.published = published; this.drafts = drafts; this.renderer = renderer; this.audit = audit; this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TemplateAuthoringSummaryResponse> catalogue() { return drafts.catalogue(); }

    @Transactional(readOnly = true)
    public TemplateDraftResponse get(String key) {
        return drafts.find(key).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "TEMPLATE_DRAFT_NOT_FOUND", "No saved draft exists for this template"));
    }

    @Transactional
    public TemplateDraftResponse save(String key, SaveDraftRequest request, String actor) {
        published.lock(key);
        var current = drafts.find(key).orElse(null);
        if ((current == null ? 0 : current.lockVersion()) != request.lockVersion()
                || current != null && !Objects.equals(current.baseVersion(), request.baseVersion())) throw conflict();
        if (request.baseVersion() != null && published.find(key, request.baseVersion()).isEmpty())
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TEMPLATE_BASE", "The base version is not published");
        // Incomplete content and unfinished Mustache are allowed in a draft. Publishing validates them.
        drafts.save(key, request, actor, clock.instant(), current != null);
        var saved = get(key);
        audit.record("TEMPLATE", key, current == null ? "DRAFT_CREATED" : "DRAFT_SAVED", actor,
                Map.of("lockVersion", saved.lockVersion()));
        return saved;
    }

    @Transactional
    public TemplateVersionResponse publish(String key, PublishDraftRequest request, String actor) {
        published.lock(key);
        var draft = drafts.find(key).orElseThrow(this::conflict);
        if (draft.lockVersion() != request.lockVersion()) throw conflict();
        if (draft.subject().isBlank() || draft.textBody().isBlank())
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TEMPLATE_CONTENT", "Subject and plain-text fallback are required to publish");
        renderer.validateSyntax(draft.subject(), draft.textBody(), draft.htmlBody());
        int version = published.nextVersion(key);
        published.insert(key, version, new CreateTemplateVersionRequest(draft.description(), draft.subject(),
                draft.textBody(), draft.htmlBody()), actor, clock.instant());
        audit.record("TEMPLATE", key, "VERSION_PUBLISHED", actor,
                Map.of("version", version, "draftLockVersion", draft.lockVersion()));
        drafts.delete(key);
        return published.find(key, version).orElseThrow();
    }

    private ApiException conflict() {
        return new ApiException(HttpStatus.CONFLICT, "TEMPLATE_DRAFT_CHANGED",
                "The draft changed or was published by another editor. Your edits are preserved; reopen the template to review its current state.");
    }
}
