package com.uobkh.notification.config;

import com.uobkh.notification.config.NotificationProperties.DeliveryMode;
import com.uobkh.notification.config.NotificationProperties.Transport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Logs the mail route at startup and refuses to start in {@code LIVE} mode with local-development mail settings,
 * so real recipients are never sent to through a local mail catcher or from a placeholder sender.
 */
@Component
public class MailRouteCheck {
    private static final Logger log = LoggerFactory.getLogger(MailRouteCheck.class);
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "mailpit");

    public MailRouteCheck(NotificationProperties properties,
                          @Value("${spring.mail.host:}") String host,
                          @Value("${spring.mail.port:25}") int port,
                          @Value("${spring.mail.username:}") String username,
                          @Value("${spring.mail.properties.mail.smtp.starttls.enable:false}") boolean startTls,
                          @Value("${AWS_REGION:}") String awsRegion) {
        NotificationProperties.Delivery delivery = properties.delivery();
        if (delivery.transport() == Transport.SES) {
            log.info("Mail route: mode={}, transport=SES, region={}, assumeRole={}, configurationSet={}, from={}",
                    delivery.mode(), awsRegion, delivery.sesRoleArn(), delivery.sesConfigurationSet(),
                    delivery.fromAddress());
        } else {
            log.info("Mail route: mode={}, transport=SMTP, smtp={}:{}, starttls={}, authenticated={}, from={}",
                    delivery.mode(), host, port, startTls, !username.isBlank(), delivery.fromAddress());
        }
        if (delivery.mode() != DeliveryMode.LIVE) return;

        List<String> problems = liveProblems(delivery.transport(), host, delivery.fromAddress());
        if (!problems.isEmpty()) {
            throw new IllegalStateException("DELIVERY_MODE=LIVE with development mail settings: "
                    + String.join("; ", problems));
        }
        if (delivery.transport() == Transport.SMTP && !startTls) {
            log.warn("DELIVERY_MODE=LIVE without STARTTLS: email leaves this service unencrypted");
        }
    }

    /** The SMTP host matters only for SMTP; SES always uses its HTTPS API endpoint. */
    static List<String> liveProblems(Transport transport, String host, String fromAddress) {
        List<String> problems = new ArrayList<>();
        if (transport == Transport.SMTP
                && (host == null || host.isBlank() || LOCAL_HOSTS.contains(host.strip().toLowerCase(Locale.ROOT)))) {
            problems.add("SMTP_HOST is '" + host + "'");
        }
        if (fromAddress == null || fromAddress.strip().toLowerCase(Locale.ROOT).endsWith("@localhost")) {
            problems.add("MAIL_FROM_ADDRESS is '" + fromAddress + "'");
        }
        return problems;
    }
}
