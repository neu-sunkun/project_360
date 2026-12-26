package com.uobkh.caseapi.configuration;

import com.uobkh.caseapi.configuration.ConfigurationAuthoringDtos.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** Every command resolves the current caller's domain role and exact active Workbench session. */
@RestController
@Validated
@RequestMapping("/api/v1/configuration-authoring")
public class ConfigurationAuthoringController {
    private final ConfigurationAuthoringAccess access;
    private final ConfigurationAuthoringService service;
    public ConfigurationAuthoringController(ConfigurationAuthoringAccess access,ConfigurationAuthoringService service) {
        this.access=access;this.service=service;
    }
    @GetMapping("/access")
    public ConfigurationAuthoringAccess.Access access(HttpServletRequest request){return access.access(request);}
    @GetMapping("/mine")
    public Page<Summary> mine(HttpServletRequest request,@RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="25") @Min(1) @Max(100) int size){return service.mine(access.current(request),page,size);}
    @GetMapping("/candidates")
    public Page<Summary> candidates(HttpServletRequest request,@RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="25") @Min(1) @Max(100) int size){return service.candidates(access.current(request),page,size);}
    @PostMapping("/drafts")
    public Snapshot open(HttpServletRequest request,@Valid @RequestBody OpenRequest body){return service.open(access.current(request),body.resourceKey(),body.content());}
    @GetMapping("/drafts/{id}")
    public Snapshot get(HttpServletRequest request,@PathVariable UUID id){return service.get(access.current(request),id);}
    @PutMapping("/drafts/{id}")
    public Snapshot save(HttpServletRequest request,@PathVariable UUID id,@Valid @RequestBody SaveRequest body){return service.save(access.current(request),id,body.revision(),body.content());}
    @PostMapping("/drafts/{id}/validate")
    public Validation validate(HttpServletRequest request,@PathVariable UUID id,@Valid @RequestBody RevisionRequest body){return service.validate(access.current(request),id,body.revision());}
    @PostMapping("/drafts/{id}/submit")
    public Snapshot submit(HttpServletRequest request,@PathVariable UUID id,@Valid @RequestBody Command body){return service.submit(access.current(request),id,body.revision(),body.note());}
    @PostMapping("/drafts/{id}/archive")
    public Snapshot archive(HttpServletRequest request,@PathVariable UUID id,@Valid @RequestBody Command body){return service.archive(access.current(request),id,body.revision(),body.note());}
    @PostMapping("/drafts/{id}/restart-latest")
    public Snapshot restart(HttpServletRequest request,@PathVariable UUID id,@Valid @RequestBody RestartRequest body){return service.restart(access.current(request),id,body.revision(),body.publishedVersion());}
    @GetMapping("/drafts/{id}/revisions")
    public Page<RevisionSummary> history(HttpServletRequest request,@PathVariable UUID id,@RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="25") @Min(1) @Max(100) int size){return service.history(access.current(request),id,page,size);}
    @GetMapping("/drafts/{id}/revisions/{revision}")
    public Snapshot preview(HttpServletRequest request,@PathVariable UUID id,@PathVariable @Min(1) long revision){return service.preview(access.current(request),id,revision);}
    @PostMapping("/drafts/{id}/publish")
    public Snapshot publish(HttpServletRequest request,@PathVariable UUID id,@Valid @RequestBody PublishRequest body){return service.publish(access.current(request),id,body);}
}
