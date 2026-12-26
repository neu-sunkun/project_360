package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class ClientIntakeTest {
  @TempDir Path temporary;
  Map<String,Object> event() {
    return Json.map("recipient", Json.map("provider", "fixture", "oid", "alice"),
        "source", "master-search", "eventType", "export-completed", "eventId", "fixture-event",
        "title", "Export ready", "preview", "Fixture", "targetPath", "/clients/master-search");
  }
  @Test void durableIntakeAndDirectDeliveryShareValidation() {
    var repository = mock(InboxRepository.class);
    var inbox = new InboxService(repository, new Payloads(new Settings(new MockEnvironment())));
    assertEquals("fixture:alice", inbox.validateClient(event()).get("recipientKey"));
    when(repository.client(any())).thenReturn(1);
    assertEquals(1, inbox.client(event()));
    verify(repository).client(inbox.validateClient(event()));
    var invalid = event(); invalid.put("eventType", "unexpected-event");
    assertThrows(InboxException.class, () -> inbox.validateClient(invalid));
    assertThrows(InboxException.class, () -> inbox.client(invalid));
    verifyNoMoreInteractions(repository);
  }
  @Test void privateEnqueueEndpointRequiresMatchingKeyAndUsesDurableOutbox() throws Exception {
    String key = "fixture_gateway_key_12345678901234567890";
    Path file = temporary.resolve("gateway.key"); Files.writeString(file, key);
    var security = new ServiceSecurity(new Settings(new MockEnvironment().withProperty("INBOX_GATEWAY_KEY_FILE", file.toString())));
    var outbox = mock(ClientOutbox.class);
    var controller = new InboxController(mock(InboxService.class), security, new ChangeFeed(),
        mock(org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry.class), outbox, mock(InboxRevisionListener.class));
    var event = event(); when(outbox.enqueue(event)).thenReturn(1);
    assertThrows(InboxException.class, () -> controller.call("enqueue-client", "wrong-key", event));
    verifyNoInteractions(outbox);
    assertEquals(1, controller.call("enqueue-client", key, event));
    verify(outbox).enqueue(event);
  }
}
