package com.uobkh.workflowplatform.delegation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Component
public class DelegationAlertPublisher {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.live.WorkflowBroker broker;
    final DelegationService service;
    final DelegationRepository repo;
    final ObjectMapper json;
    final String keyFile;
    final URI endpoint;
    final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    public DelegationAlertPublisher(DelegationService service,DelegationRepository repo,ObjectMapper json,
             @Value("${case-notifications.workbench-url:}")String workbench,@Value("${case-notifications.key-file:}")String keyFile){
        this.service=service;this.repo=repo;this.json=json;this.keyFile=keyFile;
        this.endpoint=workbench.isBlank()?null:URI.create(workbench.replaceAll("/$","")+"/api/notifications/internal/delegation");
    }
    @Scheduled(fixedDelayString="${delegation.alert-delay-ms:2000}")
    public void publish(){
        if(!service.auth.enabled()||(!(broker!=null&&broker.enabled())&&(endpoint==null||keyFile.isBlank())))return;
        UUID lease=UUID.randomUUID();
        List<Map<String,Object>> batch=service.tx.execute(status->{
var rows=repo.jdbc().queryForList("SELECT id,event_id,recipient_id,title,preview,attempts FROM application.delegation_alert_outbox WHERE available_at<=? AND (status='PENDING' OR (status='PROCESSING' AND locked_until<?)) ORDER BY available_at LIMIT 10 FOR UPDATE SKIP LOCKED",repo.now(),repo.now());
            for(var row:rows)repo.jdbc().update("UPDATE application.delegation_alert_outbox SET status='PROCESSING',lease_token=?,locked_until=? WHERE id=?",lease,Timestamp.from(repo.clock().instant().plusSeconds(120)),row.get("id"));return rows;
        });
        if(batch.isEmpty())return;
        boolean delivered=false;
        try{
            List<Map<String,Object>> events=new ArrayList<>();for(var row:batch)events.add(Map.of("eventId",row.get("event_id"),"recipientId",row.get("recipient_id"),"title",row.get("title"),"preview",row.get("preview")));
            if(broker!=null&&broker.enabled()){
                broker.inbox("delegation",Objects.toString(batch.getFirst().get("event_id")),Map.of("events",events));delivered=true;
            }else{
                String key=Files.readString(Path.of(keyFile)).trim();if(!key.matches("[A-Za-z0-9_-]{32,200}"))throw new IllegalStateException();
                var request=HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(10)).header("Content-Type","application/json").header("X-Case-Notification-Key",key).POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("events",events)))).build();
                int response=client.send(request,HttpResponse.BodyHandlers.discarding()).statusCode();delivered=response==200||response==201;
            }
        }catch(Exception failure){if(failure instanceof InterruptedException)Thread.currentThread().interrupt();}
        final boolean success=delivered;
        service.tx.executeWithoutResult(status->{for(var row:batch){int attempts=((Number)row.get("attempts")).intValue()+1;repo.jdbc().update("UPDATE application.delegation_alert_outbox SET status=?,attempts=?,available_at=?,last_error=?,lease_token=NULL,locked_until=NULL WHERE id=? AND lease_token=?",
                    success?"DELIVERED":"PENDING",attempts,Timestamp.from(repo.clock().instant().plusSeconds(Math.min(300,1L<<Math.min(attempts,8)))),success?null:"DELEGATION_ALERT_UNAVAILABLE",row.get("id"),lease);}});
    }
}
