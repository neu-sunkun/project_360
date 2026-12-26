package com.uobkh.notification.template;

import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.common.Keys;
import com.uobkh.notification.template.TemplateDtos.CreateTemplateVersionRequest;
import com.uobkh.notification.template.TemplateDtos.TemplateVersionResponse;
import com.uobkh.notification.template.authoring.TemplateAuthoringAccess;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/templates")
public class TemplateController {
    private final TemplateService service;
    private final TemplateDraftService drafts;
    private final TemplateAuthoringAccess authoring;

    public TemplateController(TemplateService service, TemplateDraftService drafts, TemplateAuthoringAccess authoring) {
        this.service = service;
        this.drafts = drafts;
        this.authoring = authoring;
    }

    @GetMapping
    public List<?> list(@RequestParam(defaultValue = "false") boolean includeDrafts, HttpServletRequest request) {
        if (!includeDrafts) return service.list();
        authoring.current(request).requireEditor();
        return drafts.catalogue();
    }

    @GetMapping("/published-page")
    public List<TemplateDtos.TemplateSummaryResponse> publishedPage(
            @RequestParam(defaultValue="") @Pattern(regexp="|[a-z0-9][a-z0-9._-]{1,99}") String afterKey,
            @RequestParam(defaultValue="100") @Min(1) @Max(100) int size) {
        return service.publishedPage(afterKey,size);
    }

    @GetMapping("/{key}/draft")
    public TemplateDtos.TemplateDraftResponse draft(@PathVariable @Pattern(regexp = Keys.PATTERN) String key,
            HttpServletRequest request) {
        authoring.current(request).requireEditor();
        return drafts.get(key);
    }

    @PutMapping("/{key}/draft")
    public TemplateDtos.TemplateDraftResponse saveDraft(@PathVariable @Pattern(regexp = Keys.PATTERN) String key,
            @Valid @RequestBody TemplateDtos.SaveDraftRequest request,
            HttpServletRequest servletRequest) {
        authoring.current(servletRequest).requireEditor();
        throw authoringRequired();
    }

    @PostMapping("/{key}/draft/publish")
    public TemplateVersionResponse publish(@PathVariable @Pattern(regexp = Keys.PATTERN) String key,
            @Valid @RequestBody TemplateDtos.PublishDraftRequest request,
            HttpServletRequest servletRequest) {
        authoring.current(servletRequest);
        throw authoringRequired();
    }

    @GetMapping("/{key}/versions")
    public List<TemplateVersionResponse> versions(@PathVariable @Pattern(regexp = Keys.PATTERN) String key) {
        return service.versions(key);
    }

    @GetMapping("/{key}/versions/{version}")
    public TemplateVersionResponse get(@PathVariable @Pattern(regexp = Keys.PATTERN) String key,
                                       @PathVariable int version) {
        return service.get(key, version);
    }

    @PostMapping("/{key}/versions")
    public TemplateVersionResponse createVersion(@PathVariable @Pattern(regexp = Keys.PATTERN) String key,
                                                 @Valid @RequestBody CreateTemplateVersionRequest request,
                                                 HttpServletRequest servletRequest) {
        authoring.current(servletRequest);
        throw authoringRequired();
    }

    private static ApiException authoringRequired() {
        return new ApiException(HttpStatus.CONFLICT, "TEMPLATE_AUTHORING_REQUIRED",
                "Use personal drafts and select a submitted revision to publish");
    }
}
