package com.uobkh.workflowplatform.authoring;

import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDependencyReview;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus;
import com.uobkh.workflowplatform.decisiondefinition.api.*;
import com.uobkh.workflowplatform.decisiondefinition.domain.DecisionVersionStatus;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import java.util.*;
import static com.uobkh.workflowplatform.authoring.PersonalDraftService.Kind.*;

/** Older editor URLs retain their response shapes but operate on the verified user's personal copy. */
@Component
public class LegacyDraftAdapter {
    private final PersonalDraftService drafts;private final AuthoringAccess access;private final HttpServletRequest request;
    public LegacyDraftAdapter(PersonalDraftService drafts,AuthoringAccess access,HttpServletRequest request){this.drafts=drafts;this.access=access;this.request=request;}
    public String editor(){var actor=access.current(request);actor.requireEditor();return actor.id();}
    public String decisionEditor(){var actor=access.current(request,DECISION);actor.requireEditor(DECISION);return actor.id();}
    public void reader(){access.current(request);}
    public void decisionReader(){access.current(request,DECISION);}
    public WorkflowVersionResponse openWorkflow(UUID id){return workflow(drafts.open(WORKFLOW,id,access.current(request)).draft());}
    public WorkflowVersionResponse getWorkflow(UUID id){var mine=drafts.mine(WORKFLOW,id,access.current(request));if(mine.draft()==null)throw new com.uobkh.workflowplatform.common.api.ApiException(org.springframework.http.HttpStatus.NOT_FOUND,"WORKFLOW_DRAFT_NOT_FOUND","Open your personal draft first");return workflow(mine.draft());}
    public WorkflowVersionResponse saveWorkflow(UUID id,SaveDraftRequest body){return workflow(drafts.save(WORKFLOW,id,access.current(request),body.bpmnXml(),body.lockVersion()).draft());}
    public ValidationResponse validateWorkflow(UUID id){var issues=drafts.validate(WORKFLOW,id,access.current(request));return new ValidationResponse(issues.isEmpty(),issues.stream().map(i->new ValidationIssueResponse("DRAFT_VALIDATION",i,null)).toList());}
    public WorkflowDependencyReview.Snapshot openReview(UUID id){return review(drafts.open(WORKFLOW,id,access.current(request)));}
    public WorkflowDependencyReview.Snapshot review(UUID id){return review(drafts.mine(WORKFLOW,id,access.current(request)));}
    public WorkflowDependencyReview.Snapshot review(UUID id,WorkflowDependencyReview.ReviewRequest body){return review(drafts.review(WORKFLOW,id,access.current(request),body.bpmnXml(),body.lockVersion(),body.reviewRevision(),body.applyUpdates()));}
    public DecisionVersionResponse openDecision(UUID id){return decision(drafts.open(DECISION,id,access.current(request,DECISION)).draft());}
    public DecisionVersionResponse saveDecision(UUID id,SaveDecisionDraftRequest body){return decision(drafts.save(DECISION,id,access.current(request,DECISION),body.dmnXml(),body.lockVersion()).draft());}
    public DecisionValidationResponse validateDecision(UUID id){var issues=drafts.validate(DECISION,id,access.current(request,DECISION));return new DecisionValidationResponse(issues.isEmpty(),issues);}
    public RuntimeException publicationSelectionRequired(){access.current(request).requirePublisher();return AuthoringAccess.denied("Select another author's submitted draft and exact revision in Drafts for publication");}
    public RuntimeException decisionPublicationSelectionRequired(){access.current(request,DECISION).requirePublisher(DECISION);return AuthoringAccess.denied("Select another author's submitted decision draft and exact revision in Drafts for publication");}
    private WorkflowDependencyReview.Snapshot review(PersonalDraftService.Snapshot s){return new WorkflowDependencyReview.Snapshot(s.reviewRevision(),s.draft()==null?null:workflow(s.draft()),s.updates());}
    private WorkflowVersionResponse workflow(PersonalDraftService.Draft d){return new WorkflowVersionResponse(d.id(),d.definitionId(),d.baseVersion()+1,d.content(),WorkflowVersionStatus.DRAFT,d.createdAt(),d.owner(),null,null,null,null,d.revision());}
    private DecisionVersionResponse decision(PersonalDraftService.Draft d){return new DecisionVersionResponse(d.id(),d.definitionId(),d.baseVersion()+1,d.content(),DecisionVersionStatus.DRAFT,d.createdAt(),d.owner(),null,null,null,null,null,d.revision());}
}
