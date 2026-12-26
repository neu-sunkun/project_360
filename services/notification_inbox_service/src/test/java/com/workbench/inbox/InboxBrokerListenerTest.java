package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import org.springframework.core.env.*;

class InboxBrokerListenerTest {
  final InboxService inbox = mock(InboxService.class);
  final CommandIntake intake = mock(CommandIntake.class);

  final Settings env;
  final InboxBrokerListener listener;

  InboxBrokerListenerTest() {
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
        "INBOX_GATEWAY_BROKER_USER", "gateway-fixture", "INBOX_RABBITMQ_WORKFLOW_USER", "workflow-fixture",
        "INBOX_MODULE_PRODUCERS", "{\"report-worker\":\"master-search\"}")));
    env = new Settings(environment);
    listener = new InboxBrokerListener(inbox, intake, env);
  }

  Message command(String publisher, String kind, Object body) {
    return raw(publisher, Json.encode(Json.map("version", 1, "kind", kind, "body", body)));
  }

  Message raw(String publisher, String json) {
    var properties = new MessageProperties();
    properties.setContentType("application/json");
    properties.setReceivedUserId(publisher);
    return new Message(json.getBytes(StandardCharsets.UTF_8), properties);
  }

  @Test void authorityComesOnlyFromBrokerVerifiedIdentityAndIsScopedByKind() {
    listener.receive(command("gateway-fixture", "client", Map.of()));
    verify(inbox).client(Map.of());
    for (String kind : List.of("cases", "delegation", "workflows"))
      listener.receive(command("workflow-fixture", kind, Map.of()));
    verify(intake).receiveCases(Map.of());
    verify(intake).receiveDelegation(Map.of());
    verify(inbox).workflow(Map.of());
    clearInvocations(inbox, intake);
    assertThrows(InboxException.class, () -> listener.receive(command("workflow-fixture", "client", Map.of())));
    assertThrows(InboxException.class, () -> listener.receive(command("gateway-fixture", "cases", Map.of())));
    assertThrows(InboxException.class, () -> listener.receive(command(null, "cases", Map.of())));
    Message spoof = command("intruder", "cases", Map.of());
    spoof.getMessageProperties().setUserId("workflow-fixture");
    spoof.getMessageProperties().setHeader("x-original-user-id", "workflow-fixture");
    assertThrows(InboxException.class, () -> listener.receive(spoof));
    verifyNoInteractions(inbox, intake);
  }

  @Test void invalidEnvelopesNeverReachIntake() {
    for (String json : List.of("[]", "{}", "{\"version\":2,\"kind\":\"cases\",\"body\":{}}",
        "{\"version\":1,\"kind\":\"cases\",\"body\":{},\"actor\":\"sup\"}",
        "{\"version\":1,\"version\":2,\"kind\":\"cases\",\"body\":{}}",
        "{\"version\":1,\"kind\":\"cases\",\"body\":{}} {}"))
      assertThrows(InboxException.class, () -> listener.receive(raw("workflow-fixture", json)));
    assertThrows(InboxException.class, () -> listener.receive(command("workflow-fixture", "cases", Map.of("actor", "sup"))));
    Message oversized = raw("workflow-fixture", "x".repeat(262145));
    assertThrows(InboxException.class, () -> listener.receive(oversized));
    Message wrongType = command("workflow-fixture", "cases", Map.of());
    wrongType.getMessageProperties().setContentType("text/plain");
    assertThrows(InboxException.class, () -> listener.receive(wrongType));
    verifyNoInteractions(inbox, intake);
  }

  @Test void anotherModuleCanReuseTheServiceOnlyForItsRegisteredSource() {
    listener.receive(command("report-worker","notification",Map.of("source","master-search")));
    verify(inbox).publish(Map.of("source","master-search"));
    clearInvocations(inbox,intake);
    assertThrows(InboxException.class,()->listener.receive(command("report-worker","notification",Map.of("source","cases"))));
    assertThrows(InboxException.class,()->listener.receive(command("report-worker","client",Map.of())));
    assertThrows(InboxException.class,()->listener.receive(command("report-worker","workflows",Map.of())));
    verifyNoInteractions(inbox,intake);
  }

  @Test void databaseFailurePropagatesSoTheContainerCannotAcknowledgeIt() {
    doThrow(new IllegalStateException("fixture unavailable")).when(intake).receiveCases(Map.of());
    assertThrows(IllegalStateException.class,
        () -> listener.receive(command("workflow-fixture", "cases", Map.of())));
  }
}
