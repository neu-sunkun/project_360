package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.env.*;

class InboxOutboxTest {
  final InboxOutboxRepository repository = mock(InboxOutboxRepository.class);
  final RabbitTemplate rabbit = mock(RabbitTemplate.class);
  final Env env;
  final InboxOutbox outbox;

  InboxOutboxTest() {
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture",
        Map.of("INBOX_RABBITMQ_USERNAME", "gateway-fixture")));
    env = new Env(environment);
    outbox = new InboxOutbox(repository, rabbit, env);
  }

  @Test void publisherRequiresBothRoutingAndBrokerConfirmation() {
    for (String result : List.of("ack", "nack", "return", "connection-lost")) {
      reset(repository, rabbit);
      when(repository.claim(anyString())).thenReturn(
          Json.map("id", "fixture", "payload", Map.of(), "attempts", 1), (Map<String, Object>) null);
      doAnswer(call -> {
        Message sent = call.getArgument(2);
        assertEquals(MessageDeliveryMode.PERSISTENT, sent.getMessageProperties().getDeliveryMode());
        assertEquals("gateway-fixture", sent.getMessageProperties().getUserId());
        CorrelationData data = call.getArgument(3);
        if (result.equals("connection-lost")) throw new IllegalStateException("fixture disconnected");
        if (result.equals("return")) data.setReturned(new ReturnedMessage(sent, 312, "NO_ROUTE", "fixture", "fixture"));
        data.getFuture().complete(new CorrelationData.Confirm(!result.equals("nack"), null));
        return null;
      }).when(rabbit).send(eq(InboxRabbitConfiguration.EXCHANGE), eq(InboxRabbitConfiguration.COMMAND),
          any(Message.class), any(CorrelationData.class));
      outbox.dispatch();
      if (result.equals("ack")) {
        verify(repository).published(eq("fixture"), anyString());
        verify(repository, never()).retry(any(), anyString(), anyInt());
      } else {
        verify(repository, never()).published(any(), anyString());
        verify(repository).retry(eq("fixture"), anyString(), eq(1));
      }
    }
  }

  @Test void hashIgnoresMapInsertionOrder() {
    assertEquals(InboxOutbox.canonicalHash(Json.map("a", 1, "b", Map.of("oid", "alice"))),
        InboxOutbox.canonicalHash(Json.map("b", Map.of("oid", "alice"), "a", 1)));
  }

  @Test void publicationContainsOnlyValidatedFieldsAndStableIdentity() {
    Map<String, Object> normalized = Json.map("recipientKey", "fixture:alice",
        "source", "master-search", "eventType", "export-completed", "eventId", "fixture",
        "title", "Export ready", "preview", "Ready to download", "targetPath", "/clients/master-search/exports/fixture");
    outbox.enqueue(normalized);
    verify(repository).enqueue(anyString(), eq(InboxOutbox.canonicalHash(normalized)), argThat(envelope -> {
      var body = Json.object(envelope.get("body"));
      return !body.containsKey("recipientKey")
          && Json.object(body.get("recipient")).equals(Map.of("provider", "fixture", "oid", "alice"));
    }));
  }
}
