package com.uobkh.pif.intake;

import java.time.Instant;
import java.util.List;

/** An order email as read from the mailbox, with the parts intake needs. */
public record InboundEmail(
        String messageId,
        String from,
        List<String> to,
        String subject,
        Instant receivedAt,
        String textBody,
        String htmlBody,
        // Every Authentication-Results header value in message order: the first (topmost) is the receiving mail
        // server's own; the rest may have been written by the sender and are not trusted (SenderCheck).
        List<String> authenticationResults,
        byte[] raw
) {
    public InboundEmail(String messageId, String from, List<String> to, String subject, Instant receivedAt,
                        String textBody, List<String> authenticationResults, byte[] raw) {
        this(messageId, from, to, subject, receivedAt, textBody, null, authenticationResults, raw);
    }
}
