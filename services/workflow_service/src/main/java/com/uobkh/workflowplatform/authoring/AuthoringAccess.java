package com.uobkh.workflowplatform.authoring;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Independently verified identity/current gateway-owned RBAC; never caller role/owner headers. */
@Component
public class AuthoringAccess {
    private final WorkbenchRbac rbac;
    private final DelegationEntraTokens tokens;
    public AuthoringAccess(WorkbenchRbac rbac,DelegationEntraTokens tokens) { this.rbac=rbac;this.tokens=tokens; }
    public record Actor(String id,boolean editor,boolean publisher,PersonalDraftService.Kind kind) {
        public Actor(String id,boolean editor,boolean publisher){this(id,editor,publisher,PersonalDraftService.Kind.WORKFLOW);}
        public void requireEditor() { if(!editor) throw denied("Editor role required"); }
        public void requirePublisher() { if(!publisher) throw denied("Publisher role required"); }
        public void requireAccess(PersonalDraftService.Kind requested) {
            if(kind!=requested||(!editor&&!publisher))throw denied("Authoring permission for "+requested+" required");
        }
        public void requireEditor(PersonalDraftService.Kind requested){requireAccess(requested);requireEditor();}
        public void requirePublisher(PersonalDraftService.Kind requested){requireAccess(requested);requirePublisher();}
    }
    public Actor current(HttpServletRequest request) {
        return current(request,PersonalDraftService.Kind.WORKFLOW);
    }
    public Actor current(HttpServletRequest request,PersonalDraftService.Kind kind) {
        return resolve(request,kind,false);
    }
    public Actor testPublisher(HttpServletRequest request) {
        return resolve(request,PersonalDraftService.Kind.WORKFLOW,true);
    }
    private Actor resolve(HttpServletRequest request,PersonalDraftService.Kind kind,boolean test) {
        Object value=request.getAttribute(DelegationEntraTokens.Identity.class.getName());
        var identity=value instanceof DelegationEntraTokens.Identity verified ? verified : tokens.verify(request.getHeader("Authorization"));
        String session=request.getHeader("X-Session-Id");
        if(session==null||!rbac.caseSession(identity.actor(),session).valid())throw denied("An active Workbench session is required");
        var context=rbac.context(identity.actor());
        if(!Objects.equals(context.actor(),identity.actor()))throw denied("Verified identity does not match the current RBAC context");
        String prefix=kind==PersonalDraftService.Kind.DECISION?"decision":"workflow";
        var actor=new Actor(context.actor(),context.roles().contains(prefix+"-editor"),context.roles().contains(prefix+"-publisher"),kind);
        if(!actor.editor()&&!actor.publisher())throw denied("Editor or Publisher role required");
        if(test&&(!actor.publisher()||!context.superadmin()))throw denied("Publisher and superadmin roles are required to test a submitted workflow");
        return actor;
    }
    static ApiException denied(String message) { return new ApiException(HttpStatus.FORBIDDEN,"AUTHORING_FORBIDDEN",message); }
}
