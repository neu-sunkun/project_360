package com.uobkh.notification.intake;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationStatusTest {
    @Test
    void anyOutstandingDeliveryKeepsTheNotificationInProgress() {
        assertThat(NotificationStatus.of(List.of("SENT", "PENDING"))).isEqualTo(NotificationStatus.IN_PROGRESS);
        assertThat(NotificationStatus.of(List.of("FAILED", "SENDING"))).isEqualTo(NotificationStatus.IN_PROGRESS);
    }

    @Test
    void settledDeliveriesDetermineTheOutcome() {
        assertThat(NotificationStatus.of(List.of("SENT", "SENT"))).isEqualTo(NotificationStatus.SENT);
        assertThat(NotificationStatus.of(List.of("SENT", "SUPPRESSED"))).isEqualTo(NotificationStatus.SENT);
        assertThat(NotificationStatus.of(List.of("SENT", "FAILED"))).isEqualTo(NotificationStatus.PARTIALLY_FAILED);
        assertThat(NotificationStatus.of(List.of("FAILED", "SUPPRESSED"))).isEqualTo(NotificationStatus.FAILED);
        assertThat(NotificationStatus.of(List.of("SUPPRESSED"))).isEqualTo(NotificationStatus.SUPPRESSED);
    }
}
