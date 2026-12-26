package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.intake.EmailParser;
import com.uobkh.pif.intake.InboundEmail;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class GraphMimeMessageTest {
    private static final Instant SENT = Instant.parse("2026-10-29T02:00:00Z");
    private final EmailParser parser = new EmailParser(Clock.systemUTC());

    @Test
    void packagesPlainTextAsOutlookMailAndParsesBackToTheSameText() {
        String body = "Issuer: SocGen\nStrike: 80.00%\tKI: 60%\nClient a/c 1000123 – USD 150,000 €";
        byte[] mime = GraphMimeMessage.build("TR.Test@example.com", "pif-orders@example.com", "Order: FCN",
                body, GraphMimeMessage.Format.TEXT, SENT);
        String raw = new String(mime, StandardCharsets.UTF_8);

        assertThat(raw).contains("multipart/alternative").contains("text/plain; charset=utf-8")
                .contains("text/html; charset=utf-8").contains("quoted-printable")
                .contains(GraphMimeMessage.SYNTHETIC_HEADER).contains("@pif-bedrock-test.invalid>")
                .doesNotContain("Authentication-Results");

        InboundEmail email = new EmailParser(Clock.systemUTC()).parse(mime);
        assertThat(email.from()).isEqualTo("tr.test@example.com");
        assertThat(email.to()).containsExactly("pif-orders@example.com");
        assertThat(email.subject()).isEqualTo("Order: FCN");
        assertThat(email.receivedAt()).isEqualTo(SENT);
        // MIME lines end in CRLF, so the extractor gets CRLF, as it will from Graph.
        assertThat(email.textBody()).isEqualTo(body.replace("\n", "\r\n"));
        assertThat(email.authenticationResults()).isEmpty();
    }

    @Test
    void packagesPastedHtmlWithAPlainTextAlternativeTheParserPrefers() {
        String html = "<table><tr><td>Issuer</td><td>SocGen</td></tr><tr><td>Coupon</td><td>16.57%</td></tr></table>";
        InboundEmail email = parser.parse(GraphMimeMessage.build("tr.test@example.com", "pif-orders@example.com",
                "Order", html, GraphMimeMessage.Format.HTML, SENT));

        assertThat(email.textBody()).isEqualTo("Issuer\tSocGen\r\nCoupon\t16.57%");
    }

    @Test
    void escapesTextForTheHtmlPart() {
        assertThat(GraphMimeMessage.html("a < b & \"c\"\nnext"))
                .contains("a &lt; b &amp; &quot;c&quot;<br>\nnext").doesNotContain("<b ");
    }
}
