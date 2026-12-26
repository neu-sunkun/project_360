package com.uobkh.pif.intake;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AutomaticMailTest {
    private static byte[] mail(String headers, String contentType) {
        return ("""
                From: %s
                To: pif-orders@example.com
                Subject: Order
                Message-ID: <a1@example.com>
                MIME-Version: 1.0
                Content-Type: %s
                """.formatted(headers.isEmpty() ? "TR One <tr.one@example.com>" : headers, contentType)
                + "\nPlease book FCN on 700 HK.\n").replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] with(String extraHeader) {
        return ("From: TR One <tr.one@example.com>\nTo: pif-orders@example.com\nSubject: Automatic reply: Order\n"
                + extraHeader + "\nContent-Type: text/plain\n\nI am out of the office.\n")
                .replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void anOrderTypedByATrIsNotAutomatic() {
        assertThat(AutomaticMail.reason(mail("", "text/plain; charset=utf-8"))).isNull();
        assertThat(AutomaticMail.reason(with("Auto-Submitted: no"))).isNull();
    }

    @Test
    void recognisesAutoRepliesBulkMailAndReports() {
        assertThat(AutomaticMail.reason(with("Auto-Submitted: auto-replied"))).contains("auto-replied");
        assertThat(AutomaticMail.reason(with("Precedence: bulk"))).contains("bulk");
        assertThat(AutomaticMail.reason(with("X-Autoreply: yes"))).contains("automatic reply");
        assertThat(AutomaticMail.reason(with("Return-Path: <>"))).contains("empty return path");
        assertThat(AutomaticMail.reason(mail("", "multipart/report; report-type=delivery-status; boundary=b")))
                .contains("report");
        assertThat(AutomaticMail.reason(mail("Mail Delivery System <MAILER-DAEMON@example.com>", "text/plain")))
                .contains("mailer-daemon");
        assertThat(AutomaticMail.reason(mail("Microsoft Outlook <MicrosoftExchange329e71ec88ae@example.com>",
                "text/plain"))).contains("mail system");
    }

    @Test
    void readsOutlookMessageClassesAndTransportHeaders() {
        assertThat(AutomaticMail.reason(null, "IPM.Note")).isNull();
        assertThat(AutomaticMail.reason(null, "IPM.Note.Rules.OofTemplate.Microsoft")).contains("automatic reply");
        assertThat(AutomaticMail.reason(null, "REPORT.IPM.Note.NDR")).contains("report");
        assertThat(AutomaticMail.reason(new String[]{"Received: by example.com\r\nAuto-Submitted:\r\n auto-generated\r\n"},
                "IPM.Note")).contains("auto-generated");
    }
}
