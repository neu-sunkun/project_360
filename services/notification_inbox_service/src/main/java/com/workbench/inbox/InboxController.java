package com.workbench.inbox;

import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class InboxController {
  final InboxService inbox;
  final ServiceSecurity security;
  final ChangeFeed changes;
  final ClientOutbox outbox;
  final InboxRevisionListener revisions;
  final org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry listeners;
  public InboxController(InboxService inbox, ServiceSecurity security, ChangeFeed changes,
      org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry listeners,
      ClientOutbox outbox, InboxRevisionListener revisions) {
    this.inbox = inbox; this.security = security; this.changes = changes;
    this.listeners = listeners;
    this.outbox = outbox;
    this.revisions = revisions;
  }
  @GetMapping("/health") Object health() { return Map.of("status", "ok"); }
  @GetMapping("/ready") ResponseEntity<?> ready() {
    try {
      inbox.repository.ready();
      boolean consuming=listeners.getListenerContainers().stream().anyMatch(container ->
          container instanceof org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer consumer
          && consumer.getActiveConsumerCount()>0);
      if(!consuming || !revisions.ready()) return ResponseEntity.status(503).body(Map.of("status","unavailable"));
      return ResponseEntity.ok(Map.of("status", "ready"));
    } catch(Exception unavailable) {return ResponseEntity.status(503).body(Map.of("status", "unavailable"));}
  }
  @PostMapping("/api/v1/inbox/{action}")
  Object call(@PathVariable String action, @RequestHeader(name="X-Inbox-Key", required=false) String key,
      @RequestBody Map<String,Object> body) {
    security.require(key);
    return switch (action) {
      case "publish" -> inbox.publish(body);
      case "revisions" -> inbox.repository.revisions(body.get("owners"));
      case "enqueue-client" -> outbox.enqueue(body);
      case "client" -> inbox.client(body);
      case "batch" -> inbox.cases(Json.objects(body.get("items")));
      case "workflow-event" -> inbox.workflow(body);
      case "workflow-submission" -> inbox.workflowSubmission(body);
      default -> inbox.query(action, body);
    };
  }
  @GetMapping(value="/api/v1/inbox/changes", produces="text/event-stream")
  SseEmitter changes(@RequestHeader(name="X-Inbox-Key", required=false) String key,
      jakarta.servlet.http.HttpServletResponse response) {
    security.require(key);
    response.setHeader("Cache-Control", "no-store, no-transform");
    response.setHeader("X-Accel-Buffering", "no");
    return changes.open();
  }
  @ExceptionHandler(InboxException.class) ResponseEntity<?> error(InboxException failure) {
    return ResponseEntity.status(failure.status).body(Map.of("message", failure.getMessage()));
  }
  @ExceptionHandler(Exception.class) ResponseEntity<?> unavailable(Exception failure) {
    return ResponseEntity.status(503).body(Map.of("message", "Inbox service unavailable"));
  }
}
