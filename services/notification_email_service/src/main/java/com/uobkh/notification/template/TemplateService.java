package com.uobkh.notification.template;

import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.common.ConfigurationAuditRepository;
import com.uobkh.notification.template.TemplateDtos.CreateTemplateVersionRequest;
import com.uobkh.notification.template.TemplateDtos.TemplateSummaryResponse;
import com.uobkh.notification.template.TemplateDtos.TemplateVersionResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;

/** Templates are versioned and immutable: a change creates the next version, and every send records the version it used. */
@Service
public class TemplateService {
    private final TemplateRepository repository;
    private final TemplateRenderer renderer;
    private final ConfigurationAuditRepository audit;
    private final Clock clock;

    public TemplateService(TemplateRepository repository, TemplateRenderer renderer, ConfigurationAuditRepository audit,
                           Clock clock) {
        this.repository = repository;
        this.renderer = renderer;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public TemplateVersionResponse createVersion(String key, CreateTemplateVersionRequest request, String actor) {
        renderer.validateSyntax(request.subject(), request.textBody(), request.htmlBody());
        repository.lock(key);
        int version = repository.nextVersion(key);
        repository.insert(key, version, request, actor, clock.instant());
        audit.record("TEMPLATE", key, "VERSION_CREATED", actor, Map.of("version", version));
        return get(key, version);
    }

    @Transactional(readOnly = true)
    public List<TemplateSummaryResponse> list() {
        return repository.findLatestOfEach();
    }

    @Transactional(readOnly=true)
    public List<TemplateSummaryResponse> publishedPage(String afterKey,int size) {
        return repository.publishedPage(afterKey,size);
    }

    @Transactional(readOnly = true)
    public List<TemplateVersionResponse> versions(String key) {
        List<TemplateVersionResponse> versions = repository.findVersions(key);
        if (versions.isEmpty()) throw notFound(key, null);
        return versions;
    }

    @Transactional(readOnly = true)
    public TemplateVersionResponse get(String key, int version) {
        return repository.find(key, version).orElseThrow(() -> notFound(key, version));
    }

    /**
     * Resolves the template a send request names: an exact version, or the latest when {@code version} is null.
     * An unknown template makes the request unprocessable rather than a missing resource.
     */
    @Transactional(readOnly = true)
    public TemplateVersionResponse resolve(String key, Integer version) {
        return (version == null ? repository.findLatest(key) : repository.find(key, version))
                .orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "TEMPLATE_NOT_FOUND",
                        "Template " + key + (version == null ? "" : " v" + version) + " was not found"));
    }

    private ApiException notFound(String key, Integer version) {
        return new ApiException(HttpStatus.NOT_FOUND, "TEMPLATE_NOT_FOUND",
                "Template " + key + (version == null ? "" : " v" + version) + " was not found");
    }
}
