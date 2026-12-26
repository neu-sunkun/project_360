package com.uobkh.caseapi.casehandling;
import com.uobkh.caseapi.access.WorkbenchRbac;
import com.uobkh.caseapi.common.ApiException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;

/** Gateway-owned session validity; private checks never touch idle activity. */
@Component
public class CaseSnapshotSessions {
    public record Session(String id,Instant expiresAt){}
    private final WorkbenchRbac rbac;
    public CaseSnapshotSessions(WorkbenchRbac rbac){this.rbac=rbac;}
    public Session current(String actor){
        var attributes=RequestContextHolder.getRequestAttributes();
        String id=attributes instanceof ServletRequestAttributes web?web.getRequest().getHeader("x-session-id"):null;
        try {if(id==null||!UUID.fromString(id).toString().equalsIgnoreCase(id))throw new IllegalArgumentException();}
        catch(Exception invalid){throw new ApiException(HttpStatus.UNAUTHORIZED,"CASE_SESSION_REQUIRED","An active Workbench session is required");}
        var session=rbac.caseSession(actor,id);
        if(!session.valid())throw new ApiException(HttpStatus.UNAUTHORIZED,"CASE_SESSION_EXPIRED","The Workbench session has expired");
        return new Session(id,Instant.ofEpochMilli(session.absoluteExpiresAt()));
    }
    public boolean valid(String actor,String id){return rbac.caseSession(actor,id).valid();}
}
