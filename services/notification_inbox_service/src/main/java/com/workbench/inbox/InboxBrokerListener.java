package com.workbench.inbox;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;

import java.util.*;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** The broker verifies user_id. Payload fields never grant publisher authority. */
@Component

public class InboxBrokerListener {
  final InboxService inbox;
  final CommandIntake intake;

  final Settings env;

  public InboxBrokerListener(InboxService inbox, CommandIntake intake,
      Settings env) {
    this.inbox = inbox; this.intake = intake; this.env = env;
  }

  @RabbitListener(queues = BrokerConfiguration.COMMAND, containerFactory = "inboxListenerFactory")
  public void receive(Message message) {
    String user = message.getMessageProperties().getReceivedUserId();
    boolean local = !env.get("INBOX_GATEWAY_BROKER_USER", "workbench-inbox-service").isBlank()
        && env.get("INBOX_GATEWAY_BROKER_USER", "workbench-inbox-service").equals(user);
    boolean workflow = !env.get("INBOX_RABBITMQ_WORKFLOW_USER").isBlank()
        && env.get("INBOX_RABBITMQ_WORKFLOW_USER").equals(user);
    Map<String,Object> producers = Json.object(Json.decode(env.get("INBOX_MODULE_PRODUCERS", "{}")));
    String module = Json.text(producers.get(user));
    if ((!local && !workflow && module.isBlank()) || message.getBody().length > 262144
        || !"application/json".equals(message.getMessageProperties().getContentType()))
      throw InboxException.bad("Unregistered inbox publisher or invalid content type/size");
    Map<String, Object> command;
    try {
      Object parsed = Json.MAPPER.readerFor(Object.class)
          .with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
          .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(message.getBody());
      if (!(parsed instanceof Map<?, ?>)) throw new IllegalArgumentException();
      command = Json.object(parsed);
    } catch (Exception invalid) { throw InboxException.bad("Invalid inbox JSON command"); }
    if (!command.keySet().equals(Set.of("version", "kind", "body"))
        || !(command.get("version") instanceof Integer version) || version != 1
        || !(command.get("body") instanceof Map<?, ?>))
      throw InboxException.bad("Invalid inbox command envelope");
    Map<String, Object> body = Json.object(command.get("body"));
    String kind = Json.text(command.get("kind"));
    if (kind.equals("client") && local) {
      requireFields(body, Set.of("recipient", "source", "eventType", "eventId", "title", "preview", "targetPath"));
      Map<String, Object> recipient = Json.object(body.get("recipient"));
      requireFields(recipient, Set.of("provider", "oid"));
      // Only this gateway's durable outbox can emit local client confirmations.
      inbox.client(body);
    } else if (kind.equals("notification") && (local || (!module.isBlank() && module.equals(body.get("source"))))) {
      requireFields(body, Set.of("recipient", "source", "eventType", "eventId", "title", "preview", "targetPath"));
      inbox.publish(body);
    } else if (workflow && kind.equals("cases")) {
      requireFields(body, Set.of("eventId", "caseId", "caseNumber", "taskName", "completionAction", "recipients"));
      intake.receiveCases(body);
    } else if (workflow && kind.equals("delegation")) {
      requireFields(body, Set.of("events"));
      intake.receiveDelegation(body);
    } else if (workflow && kind.equals("workflows")) {
      requireFields(body, Set.of("eventId", "workflowId", "createdAt", "workflowName", "draftVersion", "reviewRevision"));
      inbox.workflow(body);
    } else throw InboxException.bad("Publisher cannot emit this inbox command kind");
    // AUTO ack occurs only after the existing transactional intake returns successfully.
  }

  private static void requireFields(Map<String, Object> body, Set<String> allowed) {
    if (!allowed.containsAll(body.keySet())) throw InboxException.bad("Unknown inbox command field");
  }
}
