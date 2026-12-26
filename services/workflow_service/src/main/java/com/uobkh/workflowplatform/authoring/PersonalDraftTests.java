package com.uobkh.workflowplatform.authoring;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.definitionaudit.*;
import com.uobkh.workflowplatform.executionhistory.*;
import com.uobkh.workflowplatform.workflowdefinition.application.*;
import com.uobkh.workflowplatform.workflowdefinition.domain.*;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
import java.time.Clock;
import java.util.*;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Execute the selected submitted XML without creating or publishing a canonical version. */
@Service
public class PersonalDraftTests {
    private final PersonalDraftService drafts;
    private final WorkflowDefinitionRepository definitions;
    private final WorkflowValidationService validation;
    private final WorkflowBpmnService bpmn;
    private final RepositoryService repository;
    private final RuntimeService runtime;
    private final DefinitionAuditService audit;
    private final ExecutionAuditService executionAudit;
    private final ExecutionContextResolver contexts;
    private final Clock clock;
    public PersonalDraftTests(PersonalDraftService drafts,WorkflowDefinitionRepository definitions,WorkflowValidationService validation,
            WorkflowBpmnService bpmn,RepositoryService repository,RuntimeService runtime,DefinitionAuditService audit,
            ExecutionAuditService executionAudit,ExecutionContextResolver contexts,Clock clock) {
        this.drafts=drafts;this.definitions=definitions;this.validation=validation;this.bpmn=bpmn;this.repository=repository;
        this.runtime=runtime;this.audit=audit;this.executionAudit=executionAudit;this.contexts=contexts;this.clock=clock;
    }
    @Transactional
    public String start(UUID definitionId,UUID draftId,long revision,String hash,AuthoringAccess.Actor actor,String businessKey,Map<String,Object> variables) {
        actor.requirePublisher(PersonalDraftService.Kind.WORKFLOW);
        var definition=definitions.findLockedById(definitionId).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"WORKFLOW_NOT_FOUND","Workflow not found"));
        if(definition.getWorkflowType()!=WorkflowType.MAIN)throw new ApiException(HttpStatus.BAD_REQUEST,"REUSABLE_WORKFLOW_DIRECT_START_FORBIDDEN","Reusable workflows must be tested through a Main workflow");
        var snapshot=drafts.preview(PersonalDraftService.Kind.WORKFLOW,definitionId,draftId,revision,actor);
        var current=drafts.currentForTest(definitionId,draftId,actor);
        if(current.revision()!=revision||!current.state().equals("SUBMITTED")||!snapshot.contentSha256().equals(hash))
            throw new ApiException(HttpStatus.CONFLICT,"PERSONAL_DRAFT_CHANGED","The selected submission changed; reload its preview before testing");
        com.uobkh.workflowplatform.serviceoperation.CaseOrigin.rejectVariables(variables);
        if(variables.containsKey(ReusableOverrides.VARIABLE))throw new ApiException(HttpStatus.BAD_REQUEST,"RESERVED_WORKFLOW_VARIABLE","Reusable overrides must be configured on the parent Call Activity");
        var checked=validation.validate(definition,new WorkflowVersionEntity(UUID.randomUUID(),definitionId,1,snapshot.draft().content(),actor.id(),clock.instant()));
        if(!checked.valid())throw new ApiException(HttpStatus.BAD_REQUEST,"DRAFT_TEST_INVALID",String.join("; ",checked.issues().stream().map(issue->issue.code()+": "+issue.message()).toList()));
        String key=ExecutionDefinitions.testKey(definitionId);
        String executable=bpmn.copyForDefinition(checked.preparedBpmn().executableXml(),key,definition.getName());
        String executableHash=DefinitionAuditService.contentSha256(executable);
        String category=ExecutionDefinitions.testCategory(draftId,revision,hash,executableHash);
        var deployment=repository.createDeploymentQuery().deploymentKey(key).deploymentCategory(category).singleResult();
        if(deployment==null)deployment=repository.createDeployment().key(key).category(category)
            .name("Submitted draft test r"+revision).addString(key+".bpmn20.xml",executable).deploy();
        var nativeDefinition=repository.createProcessDefinitionQuery().deploymentId(deployment.getId()).singleResult();
        if(nativeDefinition==null)throw new ApiException(HttpStatus.BAD_REQUEST,"DRAFT_TEST_INVALID","Test deployment contained no executable process");
        String reference="draft:"+draftId+":r"+revision;
        var instance=runtime.createProcessInstanceBuilder().processDefinitionId(nativeDefinition.getId()).businessKey(businessKey)
            .referenceType("TEST").referenceId(reference).variables(variables).start();
        var details=Map.<String,Object>of("draftId",draftId.toString(),"revision",revision,"contentSha256",hash,"executableSha256",executableHash,"processInstanceId",instance.getId(),"processDefinitionId",nativeDefinition.getId(),"origin","TEST");
        audit.record(DefinitionAuditType.WORKFLOW,definitionId,definition.getKey(),null,DefinitionAuditAction.DRAFT_SAVED,actor.id(),"Submitted revision test started",details);
        executionAudit.record(contexts.resolve(instance.getId()),"PROCESS_STARTED",null,null,actor.id(),"API","STARTED",null,"Submitted draft test started",details);
        return instance.getId();
    }
}
