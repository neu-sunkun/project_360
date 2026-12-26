package com.uobkh.workflowplatform.authoring;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import static com.uobkh.workflowplatform.authoring.PersonalDraftService.*;

/** All browser traffic reaches these endpoints through the authenticated Workbench gateway. */
@RestController @Validated @RequestMapping("/api/v1/authoring")
public class PersonalDraftController {
    private final PersonalDraftService drafts;private final AuthoringAccess access;private final PersonalDraftTests tests;
    public PersonalDraftController(PersonalDraftService drafts,AuthoringAccess access,PersonalDraftTests tests){this.drafts=drafts;this.access=access;this.tests=tests;}
    public record Save(@NotBlank @Size(max=2000000) String content,@Positive long revision){}
    public record Review(@NotBlank @Size(max=2000000) String content,@Positive long revision,@PositiveOrZero long reviewRevision,boolean applyUpdates){}
    public record Action(@Positive long revision,@NotBlank @Size(max=500) String note){}
    public record Rebase(@Positive long revision,@PositiveOrZero int publishedVersion,@NotBlank @Size(max=500) String note){}
    public record Restart(@Positive long revision,@Positive int publishedVersion){}
    public record Publish(@Positive long revision,@Pattern(regexp="[a-f0-9]{64}") @NotNull String contentSha256,@PositiveOrZero int baseVersion,@NotBlank @Size(max=500) String note){}
    public record TestRun(@Pattern(regexp="[a-f0-9]{64}") @NotNull String contentSha256,@Size(max=255) String businessKey,@NotNull @Size(max=100) Map<String,Object> variables){}
    @PostMapping("/WORKFLOW/{definition}/drafts/{id}/revisions/{revision}/test-runs")
    public Map<String,String> test(@PathVariable UUID definition,@PathVariable UUID id,@PathVariable @Positive long revision,@Valid @RequestBody TestRun body,HttpServletRequest r) {
        return Map.of("processInstanceId",tests.start(definition,id,revision,body.contentSha256(),access.testPublisher(r),body.businessKey(),body.variables()));
    }
    @GetMapping("/access") public AuthoringAccess.Actor access(@RequestParam(defaultValue="WORKFLOW") Kind kind,HttpServletRequest r){return access.current(r,kind);}
    @GetMapping("/{kind}/owned") public Page<Summary> owned(@PathVariable Kind kind,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="25") @Min(1) @Max(100) int size,@RequestParam(defaultValue="false") boolean activeOnly,@RequestParam(required=false) UUID definition,HttpServletRequest r){return drafts.owned(kind,access.current(r,kind),page,size,activeOnly,definition);}
    @GetMapping("/{kind}/{definition}/mine") public Snapshot mine(@PathVariable Kind kind,@PathVariable UUID definition,HttpServletRequest r){return drafts.mine(kind,definition,access.current(r,kind));}
    @PostMapping("/{kind}/{definition}/mine/open") public Snapshot open(@PathVariable Kind kind,@PathVariable UUID definition,HttpServletRequest r){return drafts.open(kind,definition,access.current(r,kind));}
    @PutMapping("/{kind}/{definition}/mine") public Snapshot save(@PathVariable Kind kind,@PathVariable UUID definition,@Valid @RequestBody Save body,HttpServletRequest r){return drafts.save(kind,definition,access.current(r,kind),body.content(),body.revision());}
    @PostMapping("/{kind}/{definition}/mine/review") public Snapshot review(@PathVariable Kind kind,@PathVariable UUID definition,@Valid @RequestBody Review body,HttpServletRequest r){return drafts.review(kind,definition,access.current(r,kind),body.content(),body.revision(),body.reviewRevision(),body.applyUpdates());}
    @PostMapping("/{kind}/{definition}/mine/validate") public Map<String,Object> validate(@PathVariable Kind kind,@PathVariable UUID definition,HttpServletRequest r){var issues=drafts.validate(kind,definition,access.current(r,kind));return Map.of("valid",issues.isEmpty(),"issues",issues);}
    @PostMapping("/{kind}/{definition}/mine/submit") public Snapshot submit(@PathVariable Kind kind,@PathVariable UUID definition,@Valid @RequestBody Action body,HttpServletRequest r){return drafts.submit(kind,definition,access.current(r,kind),new Command(body.revision(),body.note()));}
    @PostMapping("/{kind}/{definition}/mine/withdraw") public Snapshot withdraw(@PathVariable Kind kind,@PathVariable UUID definition,@Valid @RequestBody Action body,HttpServletRequest r){return drafts.transition(kind,definition,access.current(r,kind),new Command(body.revision(),body.note()),"WITHDRAWN");}
    @PostMapping("/{kind}/{definition}/mine/discard") public Snapshot discard(@PathVariable Kind kind,@PathVariable UUID definition,@Valid @RequestBody Action body,HttpServletRequest r){return drafts.transition(kind,definition,access.current(r,kind),new Command(body.revision(),body.note()),"DISCARDED");}
    @PostMapping("/{kind}/{definition}/mine/rebase") public Snapshot rebase(@PathVariable Kind kind,@PathVariable UUID definition,@Valid @RequestBody Rebase body,HttpServletRequest r){return drafts.rebase(kind,definition,access.current(r,kind),new Command(body.revision(),body.note()),body.publishedVersion());}
    @PostMapping("/{kind}/{definition}/mine/restart-latest") public Snapshot restart(@PathVariable Kind kind,@PathVariable UUID definition,@Valid @RequestBody Restart body,HttpServletRequest r){return drafts.restartLatest(kind,definition,access.current(r,kind),body.revision(),body.publishedVersion());}
    @GetMapping("/{kind}/{definition}/drafts") public Page<Candidate> candidates(@PathVariable Kind kind,@PathVariable UUID definition,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="25") @Min(1) @Max(100) int size,HttpServletRequest r){return drafts.candidates(kind,definition,access.current(r,kind),page,size);}
    @GetMapping("/{kind}/awaiting-publication")
    public AwaitingPublication awaitingPublication(@PathVariable Kind kind, HttpServletRequest request) {
        return drafts.awaitingPublication(kind, access.current(request, kind));
    }
    @GetMapping("/{kind}/{definition}/drafts/{id}/revisions/{revision}") public Snapshot preview(@PathVariable Kind kind,@PathVariable UUID definition,@PathVariable UUID id,@PathVariable @Positive long revision,HttpServletRequest r){return drafts.preview(kind,definition,id,revision,access.current(r,kind));}
    @PostMapping("/{kind}/{definition}/drafts/{id}/revisions/{revision}/preview") public Snapshot inspect(@PathVariable Kind kind,@PathVariable UUID definition,@PathVariable UUID id,@PathVariable @Positive long revision,HttpServletRequest r){return drafts.inspect(kind,definition,id,revision,access.current(r,kind));}
    @GetMapping("/{kind}/{definition}/drafts/{id}/history") public Page<Revision> history(@PathVariable Kind kind,@PathVariable UUID definition,@PathVariable UUID id,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="25") @Min(1) @Max(100) int size,HttpServletRequest r){return drafts.history(kind,definition,id,access.current(r,kind),page,size);}
    @PostMapping("/{kind}/{definition}/drafts/{id}/publish") public Map<String,Integer> publish(@PathVariable Kind kind,@PathVariable UUID definition,@PathVariable UUID id,@Valid @RequestBody Publish body,HttpServletRequest r){return Map.of("version",drafts.publish(kind,definition,id,access.current(r,kind),body.revision(),body.contentSha256(),body.baseVersion(),body.note()));}
    @PostMapping("/{kind}/{definition}/drafts/{id}/revisions/{revision}/export") public Export export(@PathVariable Kind kind,@PathVariable UUID definition,@PathVariable UUID id,@PathVariable @Positive long revision,HttpServletRequest r){return drafts.export(kind,definition,id,revision,access.current(r,kind));}
    @PostMapping("/{kind}/{definition}/published/{version}/export") public Export exportPublished(@PathVariable Kind kind,@PathVariable UUID definition,@PathVariable @Positive int version,HttpServletRequest r){return drafts.exportPublished(kind,definition,version,access.current(r,kind));}
}
