package com.uobkh.notification.delivery;

import com.uobkh.notification.delivery.ClaimedDelivery.Copy;
import com.uobkh.notification.recipient.RecipientGroupService;
import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Sends over SMTP. SMTP sends to every accepted address ({@code mail.smtp.sendpartial}), so a refused copy never
 * blocks the primary recipient: it is returned in {@link SendResult}. When the primary is not accepted,
 * {@link PrimaryNotSentException} says which copies got the email anyway, so a retry does not send it to them twice.
 */
@Component
@ConditionalOnProperty(name = "notification.delivery.transport", havingValue = "SMTP", matchIfMissing = true)
public class SmtpTransport implements EmailTransport {
    private final JavaMailSender mailSender;

    public SmtpTransport(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @Override
    public MimeMessage createMessage() {
        return mailSender.createMimeMessage();
    }

    @Override
    public SendResult send(MimeMessage message, ClaimedDelivery delivery, List<Copy> copies) {
        try {
            mailSender.send(message);
        } catch (MailSendException exception) {
            SendFailedException failed = sendFailure(exception);
            if (failed == null) throw exception;
            List<String> accepted = addresses(failed.getValidSentAddresses());
            List<String> refused = addresses(failed.getInvalidAddresses());
            List<String> copyAddresses = copies.stream().map(Copy::address).toList();
            if (accepted.contains(delivery.address())) {
                return new SendResult(messageId(message),
                        copyAddresses.stream().filter(address -> !accepted.contains(address)).toList());
            }
            throw new PrimaryNotSentException(refused.contains(delivery.address()),
                    copyAddresses.stream().filter(accepted::contains).toList(),
                    copyAddresses.stream().filter(refused::contains).toList(), exception);
        }
        return new SendResult(messageId(message), List.of());
    }

    /** The per-address outcome of a failed send, or null when the failure was not about addresses. */
    private static SendFailedException sendFailure(MailSendException exception) {
        return Stream.concat(Stream.of(exception.getCause()), Arrays.stream(exception.getMessageExceptions()))
                .filter(SendFailedException.class::isInstance)
                .map(SendFailedException.class::cast)
                .findFirst().orElse(null);
    }

    private static List<String> addresses(Address[] addresses) {
        if (addresses == null) return List.of();
        return Arrays.stream(addresses)
                .map(address -> address instanceof InternetAddress internet ? internet.getAddress() : address.toString())
                .map(RecipientGroupService::normalize)
                .toList();
    }

    private static String messageId(MimeMessage message) {
        try {
            return message.getMessageID();
        } catch (MessagingException exception) {
            return null;
        }
    }
}
