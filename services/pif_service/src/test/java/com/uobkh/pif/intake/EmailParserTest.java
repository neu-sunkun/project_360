package com.uobkh.pif.intake;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class EmailParserTest {
    private final EmailParser parser = new EmailParser(Clock.fixed(Instant.parse("2026-10-16T00:00:00Z"), ZoneOffset.UTC));

    @Test
    void prefersThePlainTextPartAndKeepsAuthenticationResults() {
        InboundEmail email = parser.parse(bytes("""
                Message-ID: <abc@uobkh.test>
                From: Marcus Tan <Marcus.Tan@uobkh.test>
                To: orders@uobkh.test
                Subject: Order: FCN
                Date: Thu, 15 Oct 2026 09:12:00 +0800
                Authentication-Results: mx; dkim=pass
                MIME-Version: 1.0
                Content-Type: multipart/alternative; boundary="b"

                --b
                Content-Type: text/plain; charset=utf-8

                Issuer: SocGen
                --b
                Content-Type: text/html; charset=utf-8

                <p>Issuer: <b>HTML</b></p>
                --b--
                """));

        assertThat(email.messageId()).isEqualTo("<abc@uobkh.test>");
        assertThat(email.from()).isEqualTo("marcus.tan@uobkh.test");
        assertThat(email.to()).containsExactly("orders@uobkh.test");
        assertThat(email.receivedAt()).isEqualTo(Instant.parse("2026-10-15T01:12:00Z"));
        assertThat(email.textBody()).isEqualTo("Issuer: SocGen");
        assertThat(email.htmlBody()).contains("Issuer: <b>HTML</b>");
        assertThat(email.authenticationResults()).containsExactly("mx; dkim=pass");
    }

    @Test
    void turnsAnHtmlOnlyQuoteTableIntoTabSeparatedLines() {
        InboundEmail email = parser.parse(bytes("""
                From: a@uobkh.test
                Subject: Quote
                Content-Type: text/html; charset=utf-8

                <table><tr><td>Issuer</td><td>SocGen</td></tr><tr><td>Strike</td><td>80%</td></tr></table>
                """));

        assertThat(email.textBody()).contains("Issuer\tSocGen").contains("Strike\t80%");
        assertThat(email.messageId()).startsWith("<sha256:");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void aBlankPlainAlternativeDoesNotHideTheHtmlOrder(String plain) {
        var email = parser.parse(bytes("""
                From: sender@example.com
                Subject: Order
                MIME-Version: 1.0
                Content-Type: multipart/alternative; boundary="b"

                --b
                Content-Type: text/plain; charset=utf-8

                %s
                --b
                Content-Type: text/html; charset=utf-8

                <p>Please place the order.</p><table><tr><td>Coupon</td><td>12%%</td></tr></table>
                --b--
                """.formatted(plain)));

        assertThat(email.textBody()).contains("Please place the order.", "Coupon\t12%").doesNotContain("<table");
    }

    private static byte[] bytes(String text) {
        return text.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    @ParameterizedTest
    @ValueSource(strings = {"attachment", "inline"})
    void extractsOnlyBodyTextWithoutHtmlAttachmentsOrHeadMetadata(String disposition) {
        var email = parser.parse(bytes("""
                From: sender@example.com
                Subject: Subject metadata
                MIME-Version: 1.0
                Content-Type: multipart/mixed; boundary="b"

                --b
                Content-Type: text/html; charset=utf-8
                Content-Disposition: %s; filename="quote.html"

                <p>Attachment-only coupon: 99%%</p>
                --b
                Content-Type: text/html; charset=utf-8

                <html><head><title>Head metadata</title><style>Hidden styles</style></head>
                <body><p>Coupon: <b>12%%</b></p><script>Hidden script</script></body></html>
                --b--
                """.formatted(disposition)));
        assertThat(email.textBody()).isEqualTo("Coupon: 12%");
        assertThat(email.subject()).isEqualTo("Subject metadata");
        String html = parser.htmlBody(bytes("""
                MIME-Version: 1.0
                Content-Type: multipart/mixed; boundary="b"

                --b
                Content-Type: text/html
                Content-Disposition: attachment; filename="not-body.html"

                <p>Attachment content</p>
                --b
                Content-Type: text/html

                <table><tr><td>Body table</td></tr></table>
                --b--
                """));
        assertThat(html).contains("<table>").doesNotContain("Attachment content");
    }
}
