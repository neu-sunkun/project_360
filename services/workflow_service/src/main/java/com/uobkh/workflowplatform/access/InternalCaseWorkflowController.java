package com.uobkh.workflowplatform.access;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import com.uobkh.workflowplatform.workflowexecution.application.*;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowCatalogController;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Case-owned projection/start boundary. No user decisions or global operational commands. */
@RestController
@RequestMapping("/api/v1/internal/case-workflows")
public class InternalCaseWorkflowController {
    public static final String TRUSTED=InternalCaseWorkflowController.class.getName();
    final RecoveryAuthorization trust;final WorkflowCaseAccess access;final WorkflowExecutionService executions;
    final WorkflowExecutionController recovery;final WorkflowCatalogController catalog;final WorkflowTaskService tasks;
    public InternalCaseWorkflowController(RecoveryAuthorization trust,WorkflowCaseAccess access,WorkflowExecutionService executions,
            WorkflowExecutionController recovery,WorkflowCatalogController catalog,WorkflowTaskService tasks){
        this.trust=trust;this.access=access;this.executions=executions;this.recovery=recovery;this.catalog=catalog;this.tasks=tasks;
    }
    @GetMapping("/catalog")public Object catalog(@RequestHeader(name="X-Case-Service-Key",required=false)String key){
        trust.requireCaseApi(key,"case.catalog");return catalog.publishedMainWorkflows();
    }
    @PostMapping("/start")public Object start(@RequestHeader(name="X-Case-Service-Key",required=false)String key,
            @Valid @RequestBody StartProcessRequest body,HttpServletRequest request){
        String actor=trust.requireCaseApi(key,"case.start");
        if(body.origin()!=ExecutionOrigin.CASE||body.originReference()==null||!body.originReference().matches("[1-9][0-9]{0,17}"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"CASE_ORIGIN_REQUIRED","A native case reference is required");
        if(actor!=null&&!access.canStartCase(body.originReference(),body.businessKey(),actor))
            throw new ApiException(HttpStatus.FORBIDDEN,"CASE_START_FORBIDDEN","Case start is not permitted");
        return executions.start(body,actor==null?"case-api":actor,java.util.Objects.toString(request.getAttribute("traceId"),null));
    }
    @GetMapping("/failed")public Object failed(@RequestHeader(name="X-Case-Service-Key",required=false)String key,@RequestParam(defaultValue="0")int page){
        String actor=trust.requireCaseApi(key,"case.read");
        if(actor!=null&&!access.operator(actor))throw new ApiException(HttpStatus.FORBIDDEN,"CASE_RECONCILIATION_FORBIDDEN","Case reconciliation is service-owned");
        if(page<0)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_PAGE","Invalid page");
        return executions.list(null,null,"FAILED",ExecutionOrigin.CASE,null,null,false,null,page,10);
    }
    @GetMapping("/{id}")public Object runtime(@RequestHeader(name="X-Case-Service-Key",required=false)String key,@PathVariable String id){
        require(key,id);return executions.get(id);
    }
    @GetMapping("/{id}/tasks")public Object tasks(@RequestHeader(name="X-Case-Service-Key",required=false)String key,@PathVariable String id,HttpServletRequest request){
        require(key,id);request.setAttribute(TRUSTED,Boolean.TRUE);return tasks.list(null,null,id);
    }
    @PostMapping("/failures/{id}/restart")public Object restart(@RequestHeader(name="X-Case-Service-Key",required=false)String key,
            @PathVariable java.util.UUID id,@RequestBody RestartExecutionRequest body,
            @RequestHeader(name="X-Actor",defaultValue="case-api")String actor,HttpServletRequest request){
        String verified=trust.requireCaseApi(key,"case.recover");return recovery.restartCase(id,body,key,verified==null?actor:verified,request);
    }
    void require(String key,String process){
        String actor=trust.requireCaseApi(key,"case.read");var root=access.root(process);
        if(root==null||!"CASE".equals(root.getReferenceType()))throw new ApiException(HttpStatus.NOT_FOUND,"CASE_EXECUTION_NOT_FOUND","Case execution not found");
        if(actor!=null&&!access.canView(process,actor))throw new ApiException(HttpStatus.NOT_FOUND,"CASE_EXECUTION_NOT_FOUND","Case execution not found");
    }
}
