package com.uobkh.notification.delivery;

import com.uobkh.notification.config.NotificationProperties;
import com.uobkh.notification.delivery.ClaimedDelivery.Copy;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailPreparationException;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.BadRequestException;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SesV2Exception;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Properties;

/**
 * Sends through the Amazon SES v2 API as a raw MIME message, so the email is byte-for-byte what SMTP would send.
 * Credentials come from the default AWS chain (the workload's IAM role), never from configuration.
 *
 * <p>Unlike SMTP, SES accepts or refuses the whole message: there is no partial send, so a success has no rejected
 * copies and a failure sent nothing to anyone. Bounces and complaints arrive later as SES events, not here. SES
 * replaces the {@code Message-ID}, so the SES message ID is stored as {@code provider_message_id}.
 */
@Component
@ConditionalOnProperty(name = "notification.delivery.transport", havingValue = "SES")
public class SesTransport implements EmailTransport {
    /** Kept out of the raw message: BCC addresses travel only in {@link Destination}, as in an SMTP envelope. */
    private static final String[] OMITTED_HEADERS = {"Bcc", "Content-Length"};

    private final SesV2Client ses;
    private final String configurationSet;
    private final Session session = Session.getInstance(new Properties());

    public SesTransport(SesV2Client ses, NotificationProperties properties) {
        this.ses = ses;
        String set = properties.delivery().sesConfigurationSet();
        this.configurationSet = set == null || set.isBlank() ? null : set.strip();
    }

    @Override
    public MimeMessage createMessage() {
        return new MimeMessage(session);
    }

    @Override
    public SendResult send(MimeMessage message, ClaimedDelivery delivery, List<Copy> copies) {
        SendEmailRequest request = SendEmailRequest.builder()
                .destination(Destination.builder()
                        .toAddresses(delivery.address())
                        .ccAddresses(addresses(copies, "CC"))
                        .bccAddresses(addresses(copies, "BCC"))
                        .build())
                .content(content -> content.raw(raw -> raw.data(SdkBytes.fromByteArrayUnsafe(bytes(message, delivery)))))
                .configurationSetName(configurationSet)
                .build();
        try {
            return new SendResult(ses.sendEmail(request).messageId(), List.of());
        } catch (SesV2Exception exception) {
            throw new PrimaryNotSentException(isPermanent(exception), List.of(), List.of(), exception);
        }
    }

    /**
     * Only a refused message or a malformed request is permanent. Throttling, a paused account, an unverified
     * sender or a server error may clear up before the dispatcher's last attempt.
     */
    static boolean isPermanent(SesV2Exception exception) {
        return exception instanceof MessageRejectedException || exception instanceof BadRequestException;
    }

    private static List<String> addresses(List<Copy> copies, String kind) {
        return copies.stream().filter(copy -> copy.kind().equals(kind)).map(Copy::address).toList();
    }

    private static byte[] bytes(MimeMessage message, ClaimedDelivery delivery) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            message.writeTo(out, OMITTED_HEADERS);
        } catch (MessagingException | IOException exception) {
            throw new MailPreparationException("Could not serialize email for delivery " + delivery.id(), exception);
        }
        return out.toByteArray();
    }
}
