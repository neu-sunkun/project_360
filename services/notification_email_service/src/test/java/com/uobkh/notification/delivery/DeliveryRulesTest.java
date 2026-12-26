package com.uobkh.notification.delivery;

import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryRulesTest {
    @Test
    void backoffDoublesFromTheInitialDelayUpToTheCap() {
        Duration initial = Duration.ofSeconds(30);
        Duration max = Duration.ofMinutes(5);
        assertThat(Backoff.after(1, initial, max)).isEqualTo(Duration.ofSeconds(30));
        assertThat(Backoff.after(2, initial, max)).isEqualTo(Duration.ofSeconds(60));
        assertThat(Backoff.after(3, initial, max)).isEqualTo(Duration.ofSeconds(120));
        assertThat(Backoff.after(5, initial, max)).isEqualTo(max);
        assertThat(Backoff.after(100, initial, max)).isEqualTo(max);
    }

    @Test
    void rejectedAddressesArePermanentButConnectionFailuresAreNot() throws Exception {
        SendFailedException rejected = new SendFailedException("550 no such user", null,
                new InternetAddress[0], new InternetAddress[0], new InternetAddress[]{new InternetAddress("x@example.com")});
        assertThat(DeliveryDispatcher.isPermanent(new MailSendException("send failed", rejected))).isTrue();
        // The shape JavaMailSenderImpl actually throws: the SMTP failure is per message, not the cause.
        assertThat(DeliveryDispatcher.isPermanent(new MailSendException(Map.of(new Object(), rejected)))).isTrue();
        assertThat(DeliveryDispatcher.isPermanent(new MailSendException("connection refused"))).isFalse();
    }
}
