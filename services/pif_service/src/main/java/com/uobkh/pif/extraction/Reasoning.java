package com.uobkh.pif.extraction;

import com.uobkh.pif.common.ApiException;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.core.document.Document;

import java.util.List;
import java.util.Locale;

/**
 * How much the model thinks before it answers: thinking ({@code adaptive} or {@code disabled}) and effort
 * ({@code low} to {@code max}), each null for the model's default (Claude Sonnet 5: adaptive thinking at high
 * effort). Thinking is billed as output tokens, so these trade accuracy against output. They are Anthropic request
 * fields, passed through Converse's additionalModelRequestFields and only when set: other models reject them.
 */
public record Reasoning(String thinking, String effort) {
    public static final List<String> THINKING = List.of("adaptive", "disabled");
    public static final List<String> EFFORT = List.of("low", "medium", "high", "xhigh", "max");
    public static final Reasoning DEFAULT = new Reasoning(null, null);

    /** The choices the pages offer; none chosen is the model's default. */
    public record Options(List<String> thinking, List<String> effort) { }

    public static final Options OPTIONS = new Options(THINKING, EFFORT);

    /** A blank value is the model's default; anything outside the choices is a 400. */
    public static Reasoning of(String thinking, String effort) {
        return new Reasoning(choice(thinking, THINKING, "thinking"), choice(effort, EFFORT, "effort"));
    }

    /** The fields Converse passes to the model, or null when both are left to the model. */
    public Document fields() {
        if (thinking == null && effort == null) return null;
        var fields = Document.mapBuilder();
        if (thinking != null) fields.putDocument("thinking", Document.mapBuilder().putString("type", thinking).build());
        if (effort != null) fields.putDocument("output_config", Document.mapBuilder().putString("effort", effort).build());
        return fields.build();
    }

    private static String choice(String value, List<String> allowed, String name) {
        if (value == null || value.isBlank()) return null;
        String chosen = value.strip().toLowerCase(Locale.ROOT);
        if (!allowed.contains(chosen)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_" + name.toUpperCase(Locale.ROOT),
                    "The " + name + " must be one of " + allowed + ", or left to the model");
        }
        return chosen;
    }
}
