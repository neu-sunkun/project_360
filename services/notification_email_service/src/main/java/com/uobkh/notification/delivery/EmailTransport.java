package com.uobkh.notification.delivery;

import com.uobkh.notification.delivery.ClaimedDelivery.Copy;
import jakarta.mail.internet.MimeMessage;

import java.util.List;

/**
 * Hands a composed email to the mail provider: {@link SmtpTransport} (any SMTP relay, Mailpit locally) or
 * {@link SesTransport} (the Amazon SES API). {@code notification.delivery.transport} picks one.
 */
public interface EmailTransport {
    /** An empty message for {@link EmailSender} to fill in. */
    MimeMessage createMessage();

    /**
     * Sends {@code message} to the delivery's primary address and {@code copies}. Throws
     * {@link PrimaryNotSentException} when the provider says the primary recipient did not get it, or any other
     * runtime exception when the outcome is unknown.
     */
    SendResult send(MimeMessage message, ClaimedDelivery delivery, List<Copy> copies);

    /** {@code rejectedCopies} are CC or BCC addresses the provider did not accept while the email itself was sent. */
    record SendResult(String providerMessageId, List<String> rejectedCopies) { }

    /**
     * The primary recipient did not get the email. Over SMTP with {@code mail.smtp.sendpartial} some copies may
     * still have: {@code acceptedCopies} must not be sent again, and {@code refusedCopies} were rejected outright.
     * {@code permanent} is true only when a retry cannot succeed: the server rejected the primary address, or SES
     * rejected the message.
     */
    class PrimaryNotSentException extends RuntimeException {
        private final boolean permanent;
        private final List<String> acceptedCopies;
        private final List<String> refusedCopies;

        PrimaryNotSentException(boolean permanent, List<String> acceptedCopies, List<String> refusedCopies,
                                Exception cause) {
            super((permanent ? "Primary recipient rejected: " : "Primary recipient not accepted yet: ")
                    + cause.getMessage(), cause);
            this.permanent = permanent;
            this.acceptedCopies = acceptedCopies;
            this.refusedCopies = refusedCopies;
        }

        public boolean permanent() { return permanent; }
        public List<String> acceptedCopies() { return acceptedCopies; }
        public List<String> refusedCopies() { return refusedCopies; }
    }
}
