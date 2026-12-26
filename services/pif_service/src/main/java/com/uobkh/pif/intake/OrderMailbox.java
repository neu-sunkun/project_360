package com.uobkh.pif.intake;

import java.util.List;

/**
 * The order mailbox TRs write to. Implementations: {@link MailpitOrderMailbox} locally; Microsoft Graph for the
 * shared Exchange mailbox later. Messages stay unread until intake has stored them, so an outage loses nothing.
 */
public interface OrderMailbox {
    /** References to unread messages addressed to the order mailbox, oldest first. */
    List<String> unread(int limit);

    byte[] raw(String reference);

    void markRead(String reference);
}
