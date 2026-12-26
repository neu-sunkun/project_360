package com.uobkh.notification.template;

import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.common.Channel;
import com.uobkh.notification.template.TemplateDtos.RenderedMessage;
import com.uobkh.notification.template.TemplateDtos.TemplateVersionResponse;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateRendererTest {
    private final TemplateRenderer renderer = new TemplateRenderer();

    @Test
    void escapesHtmlBodiesButNotTextBodies() {
        RenderedMessage message = renderer.render(template("Trade {{instrument}}", "Dear {{recipient.name}}: {{note}}",
                "<p>{{note}}</p>"), Map.of("instrument", "AAPL", "note", "<b>x</b>",
                "recipient", Map.of("name", "Acme", "email", "a@example.com")));

        assertThat(message.subject()).isEqualTo("Trade AAPL");
        assertThat(message.textBody()).isEqualTo("Dear Acme: <b>x</b>");
        assertThat(message.htmlBody()).isEqualTo("<p>&lt;b&gt;x&lt;/b&gt;</p>");
    }

    @Test
    void subjectCannotCarryLineBreaksIntoMailHeaders() {
        RenderedMessage message = renderer.render(template("Hello {{name}}", "body", null),
                Map.of("name", "x\r\nBcc: attacker@evil.test"));
        assertThat(message.subject()).isEqualTo("Hello x Bcc: attacker@evil.test").doesNotContain("\n");
    }

    @Test
    void missingVariableFailsInsteadOfSendingABlank() {
        assertThatThrownBy(() -> renderer.render(template("Trade {{instrument}}", "body", null), Map.of()))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("TEMPLATE_RENDER_FAILED");
    }

    @Test
    void rejectsInvalidSyntax() {
        assertThatThrownBy(() -> renderer.validateSyntax("{{#open}}", "body", null))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("TEMPLATE_SYNTAX_INVALID");
    }

    private TemplateVersionResponse template(String subject, String text, String html) {
        return new TemplateVersionResponse("pif.client-trade-notice", 1, Channel.EMAIL, null, subject, text, html, "test", Instant.now());
    }
}
