package com.uobkh.caseapi.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.*;
import com.uobkh.caseapi.access.*;
import com.uobkh.caseapi.casehandling.CaseService;
import com.uobkh.caseapi.common.ApiException;
import jakarta.servlet.http.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Persisted scoped revisions repair missed SSE signals on every replica. */
@RestController
public class CaseLiveChanges {
    record Change(String id,String type,String processId,String actor,String resourceId,String caseId) {}
    static final class Viewer {
        final String bearer,actor;
        String session;
        WorkbenchRbac.Context identity; CaseAccess.Scope scope; String watermark,revision;
        Viewer(String bearer,WorkbenchRbac.Context identity,CaseAccess.Scope scope,String watermark,String revision) {
            this.bearer=bearer;this.actor=scope.actor();this.identity=identity;this.scope=scope;this.watermark=watermark;this.revision=revision;
        }
    }
    final Environment env; final ObjectMapper json; final CaseService cases; final CaseAccess access; final CaseChangeStore changes;
    final Map<SseEmitter,Viewer> viewers=new ConcurrentHashMap<>();
    Connection connection; Channel consumer,fanout;
    public CaseLiveChanges(Environment env,ObjectMapper json,CaseService cases,CaseAccess access,CaseChangeStore changes) {
        this.env=env;this.json=json;this.cases=cases;this.access=access;this.changes=changes;
    }
    @EventListener(ApplicationReadyEvent.class) public void ready() {connect();}
    @Scheduled(fixedDelay=60000) public synchronized void connect() {
        if(!env.getProperty("workflow.live.enabled",Boolean.class,false))return;
        if(connection!=null&&connection.isOpen()&&consumer!=null&&consumer.isOpen()&&fanout!=null&&fanout.isOpen())return;
        disconnect();
        try {
            var factory=new ConnectionFactory();factory.setHost(env.getProperty("workflow.live.rabbit.host","inbox-rabbitmq"));
            factory.setPort(env.getProperty("workflow.live.rabbit.port",Integer.class,5672));
            factory.setUsername(env.getProperty("workflow.live.rabbit.username","case-events"));
            factory.setPassword(Files.readString(Path.of(env.getRequiredProperty("workflow.live.rabbit.password-file"))).trim());
            factory.setVirtualHost(env.getProperty("workflow.live.rabbit.virtual-host","/"));
            if(env.getProperty("workflow.live.rabbit.tls",Boolean.class,false)) {factory.useSslProtocol(javax.net.ssl.SSLContext.getDefault());factory.enableHostnameVerification();}
            factory.setConnectionTimeout(3000);factory.setHandshakeTimeout(5000);factory.setRequestedHeartbeat(30);
            factory.setAutomaticRecoveryEnabled(true);factory.setTopologyRecoveryEnabled(true);factory.setNetworkRecoveryInterval(5000);
            connection=factory.newConnection("case-domain-events");
            if(connection instanceof Recoverable recoverable)recoverable.addRecoveryListener(new RecoveryListener() {
                public void handleRecoveryStarted(Recoverable ignored) {}
                public void handleRecovery(Recoverable ignored) {resync();}
            });
            consumer=connection.createChannel();consumer.basicQos(10);fanout=connection.createChannel();
            String queue="workflow-changes.case-live."+UUID.randomUUID();
            fanout.queueDeclare(queue,false,true,true,Map.of());fanout.queueBind(queue,"workflow-changes","workflow.changed");
            // Best-effort hint only. Durable intake and revision heartbeats repair loss.
            fanout.basicConsume(queue,true,(tag,message)->{
                if(message.getBody().length<=262144&&"workflow-service".equals(message.getProperties().getUserId()))resync();
            },tag->resync());
            Channel intake=consumer;
            intake.basicConsume("workflow-changes.cases",false,(tag,message)->{
                Change event;
                try {
                    if(message.getBody().length>262144||!"workflow-service".equals(message.getProperties().getUserId()))throw new IllegalArgumentException();
                    event=json.readValue(message.getBody(),Change.class);UUID.fromString(event.id());
                    if(event.caseId()!=null&&!event.caseId().matches("[1-9][0-9]{0,17}"))throw new IllegalArgumentException();
                } catch(Exception invalid) {intake.basicReject(message.getEnvelope().getDeliveryTag(),false);return;}
                try {
                    if(event.caseId()!=null)changes.accept(UUID.fromString(event.id()),Long.parseLong(event.caseId()));
                    intake.basicAck(message.getEnvelope().getDeliveryTag(),false);
                } catch(Exception unavailable) {
                    try {intake.basicNack(message.getEnvelope().getDeliveryTag(),false,true);}catch(Exception disconnected) { /* Closing a lost channel also requeues unacknowledged work. */ }
                    try {intake.close();}catch(Exception ignored) {}
                    org.slf4j.LoggerFactory.getLogger(getClass()).warn("Case intake paused; delivery retained for reconnect");
                }
            },tag->resync());
            resync();
        } catch(Exception unavailable) {disconnect();org.slf4j.LoggerFactory.getLogger(getClass()).warn("Case event connection unavailable; durable recovery retained");}
    }
    @GetMapping(value="/api/v1/cases/changes",produces="text/event-stream")
    public SseEmitter open(HttpServletRequest request,HttpServletResponse response,@RequestParam(defaultValue="") String caseIds) {
        if(!env.getProperty("workflow.live.enabled",Boolean.class,false))throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"CASE_LIVE_DISABLED","Case live updates are not enabled");
        if(caseIds.length()>2000)throw new ApiException(HttpStatus.BAD_REQUEST,"CASE_LIVE_SCOPE","Too many case subscriptions");
        var verified=access.scope();
        String bearer=request.getHeader("Authorization");var identity=access.identity(bearer);
        if(!verified.actor().equals(identity.actor()))throw new ApiException(HttpStatus.FORBIDDEN,"CASE_IDENTITY_CHANGED","Case identity changed");
        var scope=access.resolve(identity).reading(true);
        if(!caseIds.isBlank())for(String id:caseIds.split(",")) {
            if(!id.matches("[1-9][0-9]{0,17}"))throw new ApiException(HttpStatus.BAD_REQUEST,"CASE_LIVE_SCOPE","Invalid case subscription");
            long value=Long.parseLong(id);
            cases.getVisible(value,scope);
        }
        String watermark=changes.watermark(),revision=changes.revision(scope);
        synchronized(viewers) {
            if(viewers.size()>=2000||viewers.values().stream().filter(v->v.actor.equals(scope.actor())).count()>=6)
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"CASE_LIVE_LIMIT","Too many live connections");
            var viewer=new Viewer(bearer,identity,scope,watermark,revision);viewer.session=request.getHeader("x-session-id");
            access.verifySession(scope.actor(),viewer.session);
            var emitter=new SseEmitter(240000L);viewers.put(emitter,viewer);
            emitter.onCompletion(()->viewers.remove(emitter));emitter.onTimeout(()->close(emitter));emitter.onError(error->close(emitter));
            response.setHeader("Cache-Control","no-store, no-transform");response.setHeader("X-Accel-Buffering","no");send(emitter,"change",revision);return emitter;
        }
    }
    @GetMapping("/api/v1/cases/revision") public Map<String,Object> revision() {return Map.of("protocol",2,"revision",changes.revision(access.scope()));}
    public void resync() {signal(true);}
    @Scheduled(fixedDelay=15000) public void heartbeat() {signal(true);}
    private void signal(boolean heartbeat) {
        if(viewers.isEmpty())return;
        String watermark;
        try {watermark=changes.watermark();}catch(Exception unavailable) {new ArrayList<>(viewers.keySet()).forEach(this::close);return;}
        for(var entry:viewers.entrySet())try {
            var viewer=entry.getValue();
            synchronized(viewer) {
                var identity=access.identity(viewer.bearer);
                access.verifySession(viewer.actor,viewer.session);
                if(!viewer.actor.equals(identity.actor())) {close(entry.getKey());continue;}
                boolean changed=!Objects.equals(watermark,viewer.watermark)||!identity.equals(viewer.identity);
                if(changed) {
                    var scope=access.resolve(identity).reading(true);String revision=changes.revision(scope);
                    viewer.scope=scope;viewer.identity=identity;viewer.watermark=watermark;viewer.revision=revision;
                }
                // Unchanged-state heartbeat never queries Workflow task membership or case rows.
                if(changed||heartbeat)send(entry.getKey(),"revision",viewer.revision);
            }
        }catch(Exception denied) {close(entry.getKey());}
    }
    void send(SseEmitter emitter,String event,String revision) {
        try {synchronized(emitter) {emitter.send(SseEmitter.event().name(event).data(Map.of("changed",true,"protocol",2,"revision",revision)));}}catch(Exception error) {close(emitter);}
    }
    void close(SseEmitter emitter) {viewers.remove(emitter);try {emitter.complete();}catch(Exception ignored) {}}
    private synchronized void disconnect() {try {if(connection!=null)connection.close(5000);}catch(Exception ignored) {}connection=null;consumer=null;fanout=null;}
    @jakarta.annotation.PreDestroy public void close() {new ArrayList<>(viewers.keySet()).forEach(this::close);disconnect();}
}
