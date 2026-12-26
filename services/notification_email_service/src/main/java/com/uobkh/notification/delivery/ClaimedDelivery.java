package com.uobkh.notification.delivery;

import com.uobkh.notification.common.Channel;

/** A delivery row the dispatcher has leased for one send attempt. */
public record ClaimedDelivery(
        long id,
        String notificationId,
        Channel channel,
        String address,
        String name,
        String subject,
        String textBody,
        String htmlBody,
        int attempts
) {
    /** A CC or BCC address included on this delivery's email. */
    public record Copy(String kind, String address, String name) { }
}
