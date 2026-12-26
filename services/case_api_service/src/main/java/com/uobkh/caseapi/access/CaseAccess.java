package com.uobkh.caseapi.access;

import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;

/** Request-local authorization, applied before SQL count/paging and to every case subresource. */
@Component
public class CaseAccess {
    public record Scope(String actor,boolean all,Set<String> actionRoots,Set<String> groups,boolean read,
                        Map<String,String> requestTypes) {
        public Scope(String actor,boolean all,Set<String> actionRoots) {
            this(actor,all,actionRoots,Set.of(),false,Map.of());
        }
        public Scope reading(boolean read) {
            return new Scope(actor,all,actionRoots,groups,read,requestTypes);
        }
    }
    private final WorkbenchRbac rbac;
    private final WorkflowServiceClient workflows;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private ServiceJwt serviceJwt;
    public CaseAccess(WorkbenchRbac rbac,WorkflowServiceClient workflows){this.rbac=rbac;this.workflows=workflows;}
    public boolean serviceAuthentication(){return serviceJwt!=null&&serviceJwt.enabled();}
    public Scope scope(){
        var attributes=RequestContextHolder.getRequestAttributes();
        Object value=attributes==null?null:attributes.getAttribute(Scope.class.getName(),0);
        if(value instanceof Scope scope)return scope;
        throw new ApiException(HttpStatus.UNAUTHORIZED,"CASE_IDENTITY_REQUIRED","A verified Workbench identity is required");
    }
    public Scope resolve(String bearer){
        return resolve(identity(bearer));
    }
    public WorkbenchRbac.Context identity(String bearer){return rbac.identity(bearer);}
    public void verifySession(String actor,String session) {
        if(serviceJwt!=null&&serviceJwt.enabled()&&(session==null||session.isBlank()||!rbac.caseSession(actor,session).valid()))
            throw new ApiException(HttpStatus.FORBIDDEN,"CASE_SESSION_REQUIRED","An active Workbench session is required");
    }
    public Scope resolve(WorkbenchRbac.Context user){
        return new Scope(user.actor(),user.superadmin(),user.superadmin()?Set.of():workflows.actionRoots(user.actor()),
                CaseParticipants.groups(user),false,user.requestTypes());
    }
    public void verifyIdentity(String bearer){rbac.identity(bearer);}
    public static String predicate(Scope scope,List<Object> args){
        if(scope.all())return "TRUE";
        args.add(scope.actor());
        String filter="c.created_by=?";
        if(!scope.actionRoots().isEmpty()){
            filter+=" OR (SELECT cw.workflow_instance_id FROM case_workflow cw WHERE cw.case_id=c.id ORDER BY cw.id DESC LIMIT 1) IN ("
                    + placeholders(scope.actionRoots().size())+")";
            args.addAll(scope.actionRoots());
        }
        if(scope.read()){
            filter+=" OR "+CaseParticipants.predicate(scope.actor(),scope.groups(),args);
            var codes=scope.requestTypes().entrySet().stream()
                    .filter(grant->Set.of("READ","WRITE").contains(grant.getValue()))
                    .map(Map.Entry::getKey).toList();
            if(!codes.isEmpty()){
                filter+=" OR c.request_type_id IN (SELECT id FROM request_type WHERE code IN ("+placeholders(codes.size())+"))";
                args.addAll(codes);
            }
        }
        return "("+filter+")";
    }
    static String placeholders(int count){return String.join(",",Collections.nCopies(count,"?"));}
}
