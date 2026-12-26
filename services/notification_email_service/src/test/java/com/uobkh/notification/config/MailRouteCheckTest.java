package com.uobkh.notification.config;

import com.uobkh.notification.config.NotificationProperties.Transport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MailRouteCheckTest {
    @Test
    void liveModeRejectsLocalMailSettings() {
        assertThat(MailRouteCheck.liveProblems(Transport.SMTP, "localhost", "no-reply@localhost")).hasSize(2);
        assertThat(MailRouteCheck.liveProblems(Transport.SMTP, "mailpit", "no-reply@uobkayhian.com")).hasSize(1);
        assertThat(MailRouteCheck.liveProblems(Transport.SMTP, "", "no-reply@uobkayhian.com")).hasSize(1);
        assertThat(MailRouteCheck.liveProblems(Transport.SES, "localhost", "no-reply@localhost")).hasSize(1);
    }

    @Test
    void liveModeAcceptsARealRelayAndSender() {
        assertThat(MailRouteCheck.liveProblems(Transport.SMTP, "smtp.office365.com", "no-reply@uobkayhian.com")).isEmpty();
    }

    @Test
    void sesIgnoresTheUnusedSmtpHost() {
        assertThat(MailRouteCheck.liveProblems(Transport.SES, "localhost", "no-reply@uobkayhian.com")).isEmpty();
    }
}
