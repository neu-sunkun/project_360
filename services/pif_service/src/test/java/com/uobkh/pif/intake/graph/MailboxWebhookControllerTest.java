package com.uobkh.pif.intake.graph;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MailboxWebhookControllerTest {
    private final GraphMailbox mailbox = mock(GraphMailbox.class);
    private final MailboxEventRepository events = mock(MailboxEventRepository.class);
    private MailboxWebhookController controller;

    @BeforeEach
    void wire() {
        var settings = new GraphProperties("10000000-0000-0000-0000-000000000001", "client", "", "orders@example.com",
                "https://gateway.example/api/pif-mailbox/notifications", "https://gateway.example/api/pif-mailbox/lifecycle",
                "", Duration.ofMinutes(5), Duration.ofSeconds(2), 10, 5, Duration.ofMinutes(2), Duration.ofMinutes(4230),
                "https://graph.microsoft.com/v1.0", "https://login.microsoftonline.com", Duration.ofSeconds(2),
                Duration.ofSeconds(5));
        when(mailbox.clientState()).thenReturn("synthetic-client-state");
        when(events.state("orders@example.com")).thenReturn(Optional.of(
                new MailboxEventRepository.State(null, null, "sub-1", Instant.now().plusSeconds(3600))));
        when(events.record(anyList(), any(), any())).thenAnswer(call -> ((List<?>) call.getArgument(0)).size());
        controller = new MailboxWebhookController(mailbox, settings, events, JsonMapper.builder().build(), Clock.systemUTC());
    }

    @Test
    void echoesTheValidationTokenAsPlainText() {
        var response = controller.notifications("token with spaces&=", null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("token with spaces&=");
        assertThat(response.getHeaders().getContentType().toString()).startsWith("text/plain");
        assertThat(controller.notifications("bad\ntoken", null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void recordsOnlyNotificationsWithTheSecretAndTheCurrentSubscription() {
        var accepted = controller.notifications(null, body("synthetic-client-state", "sub-1", "created", "m1"));
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(events).record(eq(List.of("m1")), eq("WEBHOOK"), any());

        assertThat(controller.notifications(null, body("wrong", "sub-1", "created", "m2")).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(controller.notifications(null, body("synthetic-client-state", "sub-old", "created", "m3")).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        verify(events, never()).record(eq(List.of("m2")), any(), any());
        verify(events, never()).record(eq(List.of("m3")), any(), any());
    }

    @Test
    void lifecycleNotificationsAskForAnEarlyPollOrRenewal() {
        controller.lifecycle(null, lifecycle("missed"));
        verify(mailbox).nudge(true, false);
        controller.lifecycle(null, lifecycle("reauthorizationRequired"));
        verify(mailbox).nudge(true, true);
    }

    private static byte[] body(String clientState, String subscription, String change, String id) {
        return ("{\"value\":[{\"subscriptionId\":\"" + subscription + "\",\"clientState\":\"" + clientState
                + "\",\"changeType\":\"" + change + "\",\"resourceData\":{\"id\":\"" + id + "\"}}]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] lifecycle(String event) {
        return ("{\"value\":[{\"subscriptionId\":\"sub-1\",\"clientState\":\"synthetic-client-state\","
                + "\"lifecycleEvent\":\"" + event + "\"}]}").getBytes(StandardCharsets.UTF_8);
    }
}
