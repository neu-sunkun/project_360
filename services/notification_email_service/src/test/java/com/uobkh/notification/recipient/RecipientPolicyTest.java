package com.uobkh.notification.recipient;

import com.uobkh.notification.config.NotificationProperties;
import com.uobkh.notification.config.NotificationProperties.Delivery;
import com.uobkh.notification.config.NotificationProperties.DeliveryMode;
import com.uobkh.notification.config.NotificationProperties.Messaging;
import com.uobkh.notification.config.NotificationProperties.Transport;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RecipientPolicyTest {
    @Test
    void allowlistModeMatchesExactAddressesAndWholeDomainsOnly() {
        RecipientPolicy policy = new RecipientPolicy(properties(DeliveryMode.ALLOWLIST,
                List.of("*@example.com", "Ops.Desk@Bank.test")));

        assertThat(policy.allows("client@example.com")).isTrue();
        assertThat(policy.allows("CLIENT@EXAMPLE.COM")).isTrue();
        assertThat(policy.allows("ops.desk@bank.test")).isTrue();
        assertThat(policy.allows("someone@bank.test")).isFalse();
        assertThat(policy.allows("client@evil-example.com")).isFalse();
        assertThat(policy.allows("client@example.com.evil.test")).isFalse();
    }

    @Test
    void liveModeAllowsEveryAddress() {
        assertThat(new RecipientPolicy(properties(DeliveryMode.LIVE, List.of())).allows("anyone@anywhere.test")).isTrue();
    }

    private NotificationProperties properties(DeliveryMode mode, List<String> allowlist) {
        Delivery delivery = new Delivery(mode, allowlist, "no-reply@localhost", "Test", 5,
                Duration.ofSeconds(30), Duration.ofMinutes(30), Duration.ofMinutes(5), 20, Transport.SMTP, null, null, null);
        return new NotificationProperties(delivery,
                new Messaging("notification", "notification.send.v1", "notification.send.v1",
                        "notification.dlx", "notification.send.v1.dlq", Map.of()));
    }
}
