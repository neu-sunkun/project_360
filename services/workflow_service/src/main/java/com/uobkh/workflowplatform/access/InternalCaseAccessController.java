package com.uobkh.workflowplatform.access;
import com.uobkh.workflowplatform.workflowexecution.application.RecoveryAuthorization;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
@RestController
public class InternalCaseAccessController {
    final WorkflowCaseAccess access;final RecoveryAuthorization trust;
    public InternalCaseAccessController(WorkflowCaseAccess access,RecoveryAuthorization trust){this.access=access;this.trust=trust;}
    @PostMapping("/api/v1/internal/action-cases")
    public Object actionCases(@RequestHeader(name="X-Case-Service-Key",required=false)String key,@RequestBody Map<String,String> body,
                              @RequestParam(defaultValue="false") boolean roots){
        String actor=trust.requireCaseApi(key,"case.responsibilities");
        if(actor!=null&&!actor.equals(body.get("actor")))throw new com.uobkh.workflowplatform.common.api.ApiException(
            org.springframework.http.HttpStatus.FORBIDDEN,"CASE_ACTOR_MISMATCH","Case responsibilities must belong to the verified user");
        return roots?access.actionRoots(body.get("actor")):access.actionCases(body.get("actor"));
    }
}
