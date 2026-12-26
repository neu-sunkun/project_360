package com.uobkh.notification.delivery;

import com.uobkh.notification.config.NotificationProperties;
import com.uobkh.notification.delivery.ClaimedDelivery.Copy;
import com.uobkh.notification.delivery.EmailTransport.SendResult;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.io.UnsupportedEncodingException;
import java.util.List;

/** Composes one rendered email, with its CC and BCC copies, and sends it through the configured {@link EmailTransport}. */
@Component
public class EmailSender {
    private final EmailTransport transport;
    private final NotificationProperties.Delivery delivery;

    public EmailSender(EmailTransport transport, NotificationProperties properties) {
        this.transport = transport;
        this.delivery = properties.delivery();
    }

    public SendResult send(ClaimedDelivery claimed, List<Copy> copies) {
        MimeMessage message = transport.createMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, claimed.htmlBody() != null, "UTF-8");
            helper.setFrom(delivery.fromAddress(), delivery.fromName());
            helper.setTo(new InternetAddress(claimed.address(), claimed.name(), "UTF-8"));
            for (Copy copy : copies) {
                InternetAddress address = new InternetAddress(copy.address(), copy.name(), "UTF-8");
                if (copy.kind().equals("CC")) helper.addCc(address);
                else helper.addBcc(address);
            }
            helper.setSubject(claimed.subject());
            if (claimed.htmlBody() == null) helper.setText(claimed.textBody());
            else helper.setText(claimed.textBody(), claimed.htmlBody());
            message.setHeader("X-Notification-Id", claimed.notificationId());
            message.setHeader("X-Notification-Delivery-Id", String.valueOf(claimed.id()));
        } catch (MessagingException | UnsupportedEncodingException exception) {
            throw new MailPreparationException("Could not build email for delivery " + claimed.id(), exception);
        }
        return transport.send(message, claimed, copies);
    }
}
