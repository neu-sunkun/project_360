package com.uobkh.notification.intake;

import java.util.Collection;

/** Overall notification status, derived from its per-recipient deliveries. */
public enum NotificationStatus {
    IN_PROGRESS, SENT, PARTIALLY_FAILED, FAILED, SUPPRESSED;

    public static NotificationStatus of(Collection<String> deliveryStatuses) {
        if (deliveryStatuses.stream().anyMatch(s -> s.equals("PENDING") || s.equals("SENDING"))) return IN_PROGRESS;
        boolean anySent = deliveryStatuses.contains("SENT");
        boolean anyFailed = deliveryStatuses.contains("FAILED");
        if (anyFailed) return anySent ? PARTIALLY_FAILED : FAILED;
        return anySent ? SENT : SUPPRESSED;
    }
}
