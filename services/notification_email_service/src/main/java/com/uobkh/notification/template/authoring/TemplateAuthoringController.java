package com.uobkh.notification.template.authoring;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import static com.uobkh.notification.template.authoring.TemplateAuthoringDtos.*;

/** Gateway-routed commands; every request independently resolves the user's current role and session. */
@RestController
@RequestMapping("/api/v1/template-authoring")
public class TemplateAuthoringController {
    private final TemplateAuthoringAccess access;
    private final TemplateAuthoringService service;

    public TemplateAuthoringController(TemplateAuthoringAccess access, TemplateAuthoringService service) {
        this.access = access; this.service = service;
    }

    @GetMapping("/access")
    public Map<String, Object> access(HttpServletRequest request) {
        var actor = access.current(request);
        return Map.of("domain", TemplateAuthoringAccess.DOMAIN, "actor", actor.actor(), "editor", actor.editor(), "publisher", actor.publisher());
    }

    @GetMapping("/mine")
    public Page<Summary> mine(HttpServletRequest request,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return service.mine(access.current(request), page, size);
    }

    @GetMapping("/candidates")
    public Page<Summary> candidates(HttpServletRequest request,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return service.candidates(access.current(request), page, size);
    }

    @PostMapping("/drafts")
    public Snapshot open(HttpServletRequest request, @Valid @RequestBody OpenRequest body) {
        return service.open(access.current(request), body);
    }

    @GetMapping("/drafts/{id}")
    public Snapshot get(HttpServletRequest request, @PathVariable UUID id) {
        return service.get(access.current(request), id);
    }

    @PutMapping("/drafts/{id}")
    public Snapshot save(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody SaveRequest body) {
        return service.save(access.current(request), id, body);
    }

    @PostMapping("/drafts/{id}/validate")
    public Validation validate(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody RevisionRequest body) {
        return service.validate(access.current(request), id, body.revision());
    }

    @PostMapping("/drafts/{id}/submit")
    public Snapshot submit(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody Command body) {
        return service.submit(access.current(request), id, body);
    }

    @PostMapping("/drafts/{id}/archive")
    public Snapshot archive(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody Command body) {
        return service.archive(access.current(request), id, body);
    }

    @PostMapping("/drafts/{id}/restart-latest")
    public Snapshot restart(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody RestartRequest body) {
        return service.restart(access.current(request), id, body);
    }

    @GetMapping("/drafts/{id}/revisions")
    public Page<RevisionSummary> history(HttpServletRequest request, @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return service.history(access.current(request), id, page, size);
    }

    @GetMapping("/drafts/{id}/revisions/{revision}")
    public Snapshot preview(HttpServletRequest request, @PathVariable UUID id, @PathVariable long revision) {
        return service.preview(access.current(request), id, revision);
    }

    @PostMapping("/drafts/{id}/publish")
    public Snapshot publish(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody PublishRequest body) {
        return service.publish(access.current(request), id, body);
    }
}
