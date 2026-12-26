package com.uobkh.notification.delivery;

import com.uobkh.notification.common.Channel;
import com.uobkh.notification.config.NotificationProperties;
import com.uobkh.notification.config.NotificationProperties.Delivery;
import com.uobkh.notification.config.NotificationProperties.DeliveryMode;
import com.uobkh.notification.config.NotificationProperties.Messaging;
import com.uobkh.notification.config.NotificationProperties.Transport;
import com.uobkh.notification.delivery.ClaimedDelivery.Copy;
import com.uobkh.notification.delivery.EmailTransport.PrimaryNotSentException;
import com.uobkh.notification.delivery.EmailTransport.SendResult;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse;
import software.amazon.awssdk.services.sesv2.model.TooManyRequestsException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SesTransportTest {
    private static final ClaimedDelivery DELIVERY = new ClaimedDelivery(7L, "pif:1:client:1", Channel.EMAIL,
            "client@example.com", "Client", "Trade notification", "Body", null, 1);
    private static final List<Copy> COPIES = List.of(
            new Copy("CC", "desk@example.com", "Desk"), new Copy("BCC", "audit@example.com", "Audit"));

    @Test
    void sendsTheRawMessageWithBccOnlyInTheEnvelope() {
        FakeSes ses = new FakeSes(request -> SendEmailResponse.builder().messageId("ses-123").build());

        SendResult result = sender(ses, "pif-events").send(DELIVERY, COPIES);

        assertThat(result.providerMessageId()).isEqualTo("ses-123");
        assertThat(result.rejectedCopies()).isEmpty();
        SendEmailRequest request = ses.request;
        assertThat(request.destination().toAddresses()).containsExactly("client@example.com");
        assertThat(request.destination().ccAddresses()).containsExactly("desk@example.com");
        assertThat(request.destination().bccAddresses()).containsExactly("audit@example.com");
        assertThat(request.configurationSetName()).isEqualTo("pif-events");
        String raw = request.content().raw().data().asString(StandardCharsets.UTF_8);
        assertThat(raw).contains("To: Client <client@example.com>", "Cc: Desk <desk@example.com>",
                "X-Notification-Id: pif:1:client:1", "X-Notification-Delivery-Id: 7");
        assertThat(raw).doesNotContain("audit@example.com");
    }

    @Test
    void aBlankConfigurationSetIsLeftOut() {
        FakeSes ses = new FakeSes(request -> SendEmailResponse.builder().messageId("ses-1").build());

        sender(ses, " ").send(DELIVERY, List.of());

        assertThat(ses.request.configurationSetName()).isNull();
    }

    @Test
    void aRejectedMessageIsPermanentButThrottlingIsRetried() {
        FakeSes rejecting = new FakeSes(request -> {
            throw MessageRejectedException.builder().message("Email address is not verified").build();
        });
        assertThatThrownBy(() -> sender(rejecting, null).send(DELIVERY, COPIES))
                .isInstanceOfSatisfying(PrimaryNotSentException.class, exception -> {
                    assertThat(exception.permanent()).isTrue();
                    assertThat(exception.acceptedCopies()).isEmpty();
                    assertThat(DeliveryDispatcher.isPermanent(exception)).isTrue();
                });

        FakeSes throttling = new FakeSes(request -> {
            throw TooManyRequestsException.builder().message("Maximum sending rate exceeded").build();
        });
        assertThatThrownBy(() -> sender(throttling, null).send(DELIVERY, COPIES))
                .isInstanceOfSatisfying(PrimaryNotSentException.class,
                        exception -> assertThat(DeliveryDispatcher.isPermanent(exception)).isFalse());
    }

    private static EmailSender sender(SesV2Client ses, String configurationSet) {
        NotificationProperties properties = new NotificationProperties(
                new Delivery(DeliveryMode.LIVE, List.of(), "no-reply@example.com", "Test", 5, Duration.ofSeconds(30),
                        Duration.ofMinutes(30), Duration.ofMinutes(5), 20, Transport.SES, configurationSet, null, null),
                new Messaging("notification", "notification.send.v1", "notification.send.v1", "notification.dlx",
                        "notification.send.v1.dlq", Map.of()));
        return new EmailSender(new SesTransport(ses, properties), properties);
    }

    private static class FakeSes implements SesV2Client {
        private final Function<SendEmailRequest, SendEmailResponse> handler;
        private SendEmailRequest request;

        FakeSes(Function<SendEmailRequest, SendEmailResponse> handler) {
            this.handler = handler;
        }

        @Override
        public SendEmailResponse sendEmail(SendEmailRequest request) {
            this.request = request;
            return handler.apply(request);
        }

        @Override public String serviceName() { return SERVICE_NAME; }
        @Override public void close() { }
    }
}
