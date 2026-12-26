package com.uobkh.notification.template;

import com.samskivert.mustache.Mustache;
import com.samskivert.mustache.MustacheException;
import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.template.TemplateDtos.RenderedMessage;
import com.uobkh.notification.template.TemplateDtos.TemplateVersionResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Logic-less Mustache rendering. HTML bodies are HTML-escaped; subject and text bodies are not. A variable
 * referenced by the template but absent from the data fails rendering rather than silently sending a blank.
 */
@Component
public class TemplateRenderer {
    private static final int MAX_SUBJECT_LENGTH = 1000;

    private final Mustache.Compiler plain = Mustache.compiler().escapeHTML(false);
    private final Mustache.Compiler html = Mustache.compiler().escapeHTML(true);

    public RenderedMessage render(TemplateVersionResponse template, Map<String, Object> model) {
        try {
            String subject = singleLine(plain.compile(template.subject()).execute(model));
            String text = plain.compile(template.textBody()).execute(model);
            String htmlBody = template.htmlBody() == null ? null : html.compile(template.htmlBody()).execute(model);
            return new RenderedMessage(subject, text, htmlBody);
        } catch (MustacheException exception) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "TEMPLATE_RENDER_FAILED",
                    "Template " + template.key() + " v" + template.version() + " could not be rendered: "
                            + exception.getMessage());
        }
    }

    /** Rejects templates with syntax errors before they are stored. */
    public void validateSyntax(String subject, String textBody, String htmlBody) {
        try {
            plain.compile(subject);
            plain.compile(textBody);
            if (htmlBody != null) html.compile(htmlBody);
        } catch (MustacheException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_SYNTAX_INVALID",
                    "Template syntax is invalid: " + exception.getMessage());
        }
    }

    // Subjects become a mail header: line breaks would allow header injection.
    private String singleLine(String value) {
        String collapsed = value.replaceAll("[\\r\\n]+", " ").strip();
        return collapsed.length() > MAX_SUBJECT_LENGTH ? collapsed.substring(0, MAX_SUBJECT_LENGTH) : collapsed;
    }
}
