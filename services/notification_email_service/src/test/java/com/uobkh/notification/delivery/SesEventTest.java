package com.uobkh.notification.delivery;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** Synthetic SES event bodies in the configuration-set event publishing format. */
class SesEventTest {
    private final JsonMapper json = JsonMapper.builder().build();

    static String delivery(String messageId, String... recipients) {
        return """
                {"eventType":"Delivery","mail":{"timestamp":"2026-11-02T03:00:00.000Z","messageId":"%s"},
                 "delivery":{"timestamp":"2026-11-02T03:00:02.500Z","processingTimeMillis":2500,
                  "recipients":[%s],"smtpResponse":"250 2.0.0 OK","reportingMTA":"a1-1.smtp-out.amazonses.com"}}
                """.formatted(messageId, String.join(",", java.util.Arrays.stream(recipients)
                .map(address -> "\"" + address + "\"").toList()));
    }

    static String bounce(String messageId, String feedbackId, String recipient) {
        return """
                {"eventType":"Bounce","mail":{"timestamp":"2026-11-02T03:00:00.000Z","messageId":"%s"},
                 "bounce":{"bounceType":"Permanent","bounceSubType":"General","feedbackId":"%s",
                  "timestamp":"2026-11-02T03:00:05.000Z",
                  "bouncedRecipients":[{"emailAddress":"%s","action":"failed","status":"5.1.1",
                   "diagnosticCode":"smtp; 550 5.1.1 user unknown"}]}}
                """.formatted(messageId, feedbackId, recipient);
    }

    @Test
    void readsADeliveryAsOneEventPerRecipient() {
        List<SesEvent> events = SesEvent.parse(delivery("0100-abc", "Client.One@example.com", "desk@example.com"), json);

        assertThat(events).extracting(SesEvent::type, SesEvent::messageId, SesEvent::recipient, SesEvent::detail)
                .containsExactly(tuple(SesEvent.Type.DELIVERY, "0100-abc", "client.one@example.com", "250 2.0.0 OK"),
                        tuple(SesEvent.Type.DELIVERY, "0100-abc", "desk@example.com", "250 2.0.0 OK"));
        assertThat(events.getFirst().occurredAt()).isEqualTo(Instant.parse("2026-11-02T03:00:02.500Z"));
        assertThat(events.getFirst().key()).isNotEqualTo(events.get(1).key());
    }

    @Test
    void keysABounceByItsFeedbackIdAndKeepsTheDiagnostic() {
        SesEvent event = SesEvent.parse(bounce("0100-abc", "fb-1", "client.one@example.com"), json).getFirst();

        assertThat(event.type()).isEqualTo(SesEvent.Type.BOUNCE);
        assertThat(event.key()).isEqualTo("fb-1|BOUNCE|client.one@example.com");
        assertThat(event.detail()).isEqualTo("Permanent / General: smtp; 550 5.1.1 user unknown");
        // The same event delivered again has the same key.
        assertThat(SesEvent.parse(bounce("0100-abc", "fb-1", "client.one@example.com"), json).getFirst().key())
                .isEqualTo(event.key());
    }

    @Test
    void readsComplaintsDelaysAndRejects() {
        SesEvent complaint = SesEvent.parse("""
                {"eventType":"Complaint","mail":{"timestamp":"2026-11-02T03:00:00Z","messageId":"m1"},
                 "complaint":{"feedbackId":"fb-2","timestamp":"2026-11-02T04:00:00Z","complaintFeedbackType":"abuse",
                  "complainedRecipients":[{"emailAddress":"client.one@example.com"}]}}""", json).getFirst();
        SesEvent delay = SesEvent.parse("""
                {"eventType":"DeliveryDelay","mail":{"timestamp":"2026-11-02T03:00:00Z","messageId":"m1"},
                 "deliveryDelay":{"timestamp":"2026-11-02T03:10:00Z","delayType":"MailboxFull",
                  "delayedRecipients":[{"emailAddress":"client.one@example.com","status":"4.2.2",
                   "diagnosticCode":"smtp; 452 mailbox full"}]}}""", json).getFirst();
        SesEvent reject = SesEvent.parse("""
                {"eventType":"Reject","mail":{"timestamp":"2026-11-02T03:00:00Z","messageId":"m1"},
                 "reject":{"reason":"Bad content"}}""", json).getFirst();

        assertThat(complaint.type()).isEqualTo(SesEvent.Type.COMPLAINT);
        assertThat(complaint.detail()).isEqualTo("abuse");
        assertThat(delay.type()).isEqualTo(SesEvent.Type.DELIVERY_DELAY);
        assertThat(delay.detail()).isEqualTo("MailboxFull: smtp; 452 mailbox full");
        assertThat(reject.recipient()).isNull();
        assertThat(reject.detail()).isEqualTo("Rejected by SES: Bad content");
        assertThat(reject.occurredAt()).isEqualTo(Instant.parse("2026-11-02T03:00:00Z"));
    }

    @Test
    void unwrapsAnSnsEnvelopeAndIgnoresUntrackedEventTypes() {
        String envelope = "{\"Type\":\"Notification\",\"MessageId\":\"sns-1\",\"Message\":"
                + json.writeValueAsString(delivery("m2", "client.one@example.com")) + "}";

        assertThat(SesEvent.parse(envelope, json)).singleElement().extracting(SesEvent::messageId).isEqualTo("m2");
        assertThat(SesEvent.parse("""
                {"eventType":"Open","mail":{"timestamp":"2026-11-02T03:00:00Z","messageId":"m1"},
                 "open":{"timestamp":"2026-11-02T05:00:00Z"}}""", json)).isEmpty();
    }

    @Test
    void refusesBodiesItCannotRead() {
        assertThatThrownBy(() -> SesEvent.parse("not json", json)).isInstanceOf(SesEvent.MalformedEventException.class);
        assertThatThrownBy(() -> SesEvent.parse("{\"eventType\":\"Delivery\"}", json))
                .isInstanceOf(SesEvent.MalformedEventException.class).hasMessageContaining("messageId");
        assertThatThrownBy(() -> SesEvent.parse(delivery("m3"), json))
                .isInstanceOf(SesEvent.MalformedEventException.class).hasMessageContaining("no recipients");
    }
}
