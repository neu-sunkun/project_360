package com.uobkh.notification.delivery;

import com.uobkh.notification.common.Channel;
import com.uobkh.notification.config.NotificationProperties;
import com.uobkh.notification.config.NotificationProperties.Delivery;
import com.uobkh.notification.config.NotificationProperties.DeliveryMode;
import com.uobkh.notification.config.NotificationProperties.Messaging;
import com.uobkh.notification.config.NotificationProperties.Transport;
import com.uobkh.notification.delivery.ClaimedDelivery.Copy;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryDispatcherTest {
    /** The email has already left, so a database error while recording it must not schedule another send. */
    @Test
    void aDatabaseErrorAfterSendingIsRetriedAndNeverRecordedAsAFailure() {
        FailingRepository repository = new FailingRepository();
        DeliveryDispatcher dispatcher = new DeliveryDispatcher(repository,
                new EmailSender(new SmtpTransport(new SilentMailSender()), settings()), settings(), Clock.systemUTC());

        dispatcher.deliver(new ClaimedDelivery(1L, "pif:1", Channel.EMAIL, "client@example.com", "Client",
                "Subject", "Body", null, 1));

        assertThat(repository.markSentAttempts).as("retried instead of giving up at once").isEqualTo(3);
        assertThat(repository.failureWrites).as("never rescheduled or failed").isEmpty();
    }

    private static NotificationProperties settings() {
        return new NotificationProperties(
                new Delivery(DeliveryMode.LIVE, List.of(), "no-reply@example.com", "Test", 5,
                        Duration.ofSeconds(30), Duration.ofMinutes(30), Duration.ofMinutes(5), 20, Transport.SMTP, null, null, null),
                new Messaging("notification", "notification.send.v1", "notification.send.v1", "notification.dlx",
                        "notification.send.v1.dlq", Map.of()));
    }

    /** Accepts the lease renewal, has no copies, and fails every attempt to record the send. */
    private static class FailingRepository extends DeliveryRepository {
        private final List<String> failureWrites = new ArrayList<>();
        private int markSentAttempts;

        FailingRepository() {
            super(null);
        }

        @Override
        public boolean renewLease(ClaimedDelivery delivery, Instant now, Instant leaseUntil) {
            return true;
        }

        @Override
        public List<Copy> pendingCopies(long deliveryId) {
            return List.of();
        }

        @Override
        public void markSent(ClaimedDelivery delivery, String providerMessageId, List<String> rejectedCopies,
                             Instant now) {
            markSentAttempts++;
            throw new DataAccessResourceFailureException("database unavailable");
        }

        @Override
        public void markFailed(ClaimedDelivery delivery, String error, Instant now) {
            failureWrites.add("FAILED");
        }

        @Override
        public void reschedule(ClaimedDelivery delivery, Instant nextAttemptAt, String error, Instant now) {
            failureWrites.add("PENDING");
        }
    }

    private static class SilentMailSender extends JavaMailSenderImpl {
        @Override
        protected void doSend(MimeMessage[] messages, Object[] originalMessages) {
            // Accepted by the server.
        }
    }
}
