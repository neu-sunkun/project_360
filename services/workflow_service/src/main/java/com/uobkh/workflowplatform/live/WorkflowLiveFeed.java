package com.uobkh.workflowplatform.live;

import com.uobkh.workflowplatform.access.*;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.delegation.DelegationVisibility;
import jakarta.servlet.http.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class WorkflowLiveFeed {
    private record ViewKey(String actor,String process) {}
    record Viewer(String actor,String bearer,String kind,String process,String owner,String session){
        Viewer(String actor,String bearer,String kind,String process,String owner){this(actor,bearer,kind,process,owner,null);}
    }
    @org.springframework.beans.factory.annotation.Autowired(required=false) private ServiceJwt serviceJwt;
    final Map<SseEmitter,Viewer> viewers=new ConcurrentHashMap<>();
    final WorkbenchRbac rbac;final WorkflowCaseAccess access;final WorkflowBroker broker;
    final DelegationVisibility visibility;
    public WorkflowLiveFeed(WorkbenchRbac rbac,WorkflowCaseAccess access,WorkflowBroker broker,DelegationVisibility visibility){this.rbac=rbac;this.access=access;this.broker=broker;this.visibility=visibility;broker.subscribe(this::changed);}
    @GetMapping(value="/api/v1/changes",produces="text/event-stream")
    public SseEmitter open(HttpServletRequest request,HttpServletResponse response,@RequestParam(defaultValue="workflow")String kind,
            @RequestParam(required=false)String processInstanceId,@RequestParam(required=false)String ownerId){
        if(!broker.enabled())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"WORKFLOW_LIVE_DISABLED","Workflow live updates are not enabled");
        if(!(request.getAttribute(DelegationEntraTokens.Identity.class.getName()) instanceof DelegationEntraTokens.Identity identity))
            throw new ApiException(HttpStatus.UNAUTHORIZED,"WORKFLOW_IDENTITY_REQUIRED","Verified identity required");
        if(!List.of("workflow","delegation","authoring").contains(kind))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_LIVE_SCOPE","Invalid live scope");
        if(kind.equals("authoring")&&(processInstanceId!=null||ownerId!=null))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_LIVE_SCOPE","Authoring updates do not accept process or owner selectors");
        WorkbenchRbac.Context context;
        try {context=rbac.context(identity.actor());}
        catch(RuntimeException unavailable){
            if(processInstanceId!=null)throw new ApiException(HttpStatus.NOT_FOUND,"PROCESS_NOT_FOUND","Execution not found");
            throw unavailable;
        }
        if(kind.equals("authoring")) {
            if(!identity.actor().equals(context.actor())||!authoring(context))throw new ApiException(HttpStatus.FORBIDDEN,"AUTHORING_ACCESS_REQUIRED","Editor or Publisher role required");
            String session=request.getHeader("x-session-id");
            if(session==null||session.isBlank()||!rbac.caseSession(identity.actor(),session).valid())throw new ApiException(HttpStatus.FORBIDDEN,"WORKFLOW_SESSION_REQUIRED","Active Workbench session required");
        }
        if(processInstanceId!=null&&!access.canViewWithContext(processInstanceId,identity.actor(),context))throw new ApiException(HttpStatus.NOT_FOUND,"PROCESS_NOT_FOUND","Execution not found");
        String owner=ownerId==null||ownerId.isBlank()?identity.actor():ownerId;
        if(kind.equals("delegation"))visibility.readOwner(identity.actor(),owner,String.join(",",context.roles()));
        if(kind.equals("workflow")&&processInstanceId==null&&!context.superadmin())throw new ApiException(HttpStatus.FORBIDDEN,"WORKFLOW_ACCESS_REQUIRED","Workflow administration access required");
        synchronized(viewers){
            if(viewers.size()>=2000||viewers.values().stream().filter(v->v.actor().equals(identity.actor())).count()>=6)
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"LIVE_LIMIT","Too many live connections");
            var emitter=new SseEmitter(240000L);
            viewers.put(emitter,new Viewer(identity.actor(),request.getHeader("Authorization"),kind,processInstanceId,owner,request.getHeader("x-session-id")));
            emitter.onCompletion(()->viewers.remove(emitter));emitter.onTimeout(()->close(emitter));emitter.onError(error->close(emitter));
            response.setHeader("Cache-Control","no-store, no-transform");response.setHeader("X-Accel-Buffering","no");
            send(emitter,"connected");return emitter;
        }
    }
    void changed(WorkflowChanges.Change event){
        var decisions=new HashMap<ViewKey,Boolean>();
        for(var entry:viewers.entrySet()){
            var viewer=entry.getValue();
            boolean matches=matches(viewer,event);
            if(!matches)continue;
            try{
                if(!current(viewer,decisions)){close(entry.getKey());continue;}
                send(entry.getKey(),event.id());
            }catch(Exception unavailable){close(entry.getKey());}
        }
    }
    static boolean matches(Viewer viewer,WorkflowChanges.Change event) {
        if(viewer.kind().equals("authoring"))return event.type().equals("definition-change");
        return viewer.kind().equals("delegation")?event.type().equals("delegation")&&(viewer.owner().equals(event.actor())||viewer.actor().equals(event.resourceId()))
                :viewer.process()==null?!event.type().equals("delegation"):viewer.process().equals(event.processId());
    }
    static boolean authoring(WorkbenchRbac.Context context){return context.roles().stream().anyMatch(Set.of("workflow-editor","workflow-publisher","decision-editor","decision-publisher")::contains);}
    @Scheduled(fixedDelay=15000)public void heartbeat(){
        var decisions=new HashMap<ViewKey,Boolean>();
        for(var entry:viewers.entrySet())try{
            if(!current(entry.getValue(),decisions)){close(entry.getKey());continue;}
            synchronized(entry.getKey()){entry.getKey().send(SseEmitter.event().comment("heartbeat"));}}
        catch(Exception denied){close(entry.getKey());}
    }
    boolean current(Viewer viewer){
        return current(viewer,new HashMap<>());
    }
    private boolean current(Viewer viewer,Map<ViewKey,Boolean> decisions){
        var context=rbac.identity(viewer.bearer());
        if(((serviceJwt!=null&&serviceJwt.enabled())||viewer.kind().equals("authoring"))&&(viewer.session()==null||viewer.session().isBlank()
            ||!rbac.caseSession(viewer.actor(),viewer.session()).valid()))return false;
        if(viewer.kind().equals("authoring"))return viewer.actor().equals(context.actor())&&authoring(context);
        if(viewer.kind().equals("delegation")){
            if(!viewer.actor().equals(context.actor()))return false;
            try{visibility.readOwner(viewer.actor(),viewer.owner(),String.join(",",context.roles()));return true;}
            catch(ApiException denied){return false;}
        }
        boolean privileged=viewer.process()==null;
        return viewer.actor().equals(context.actor()) && (privileged ? context.superadmin()
                : decisions.computeIfAbsent(new ViewKey(viewer.actor(),viewer.process()),
                    key->access.canViewWithContext(key.process(),key.actor(),context)));
    }
    void send(SseEmitter emitter,String id){try{synchronized(emitter){emitter.send(SseEmitter.event().name("change").data(Map.of("eventId",id)));}}catch(Exception error){close(emitter);}}
    void close(SseEmitter emitter){viewers.remove(emitter);emitter.complete();}
    @jakarta.annotation.PreDestroy public void close(){new ArrayList<>(viewers.keySet()).forEach(this::close);}
}
