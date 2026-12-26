package com.uobkh.pif.intake;

import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.common.EntraActor;
import com.uobkh.pif.directory.Directory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Checks synchronized Entra identity/status only. Mastersearch remains the source of every TR/EAM dealer code. */
@Component
@EnableConfigurationProperties(EntraSenderCheck.Settings.class)
public class EntraSenderCheck {
    @ConfigurationProperties("pif.sender-directory")
    public record Settings(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("") String entraUrl,
            @DefaultValue("false") boolean insecureHttp,
            @DefaultValue("3s") Duration connectTimeout,
            @DefaultValue("10s") Duration readTimeout,
            UUID tenantId
    ) { }

    private record User(UUID objectId, String status, String name) { }

    private final Settings settings;
    private final ServiceTokens tokens;
    private final JsonMapper json;
    private final HttpClient http;
    private final URI endpoint;

    public EntraSenderCheck(Settings settings, ServiceTokens tokens, JsonMapper json) {
        this.settings = settings;
        this.tokens = tokens;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(settings.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
        this.endpoint = settings.enabled() ? endpoint(settings) : null;
    }

    /** Empty means this gate passes (or is disabled for local fixtures); it never supplies or invents dealer codes. */
    public Optional<SenderCheck.Rejected> check(String email) {
        if (!settings.enabled()) return Optional.empty();
        User matched;
        try {
            matched = resolve(email);
        } catch (AmbiguousEmail exception) {
            return Optional.of(ambiguous());
        }
        if (matched == null) return Optional.of(new SenderCheck.Rejected("SENDER_NOT_IN_DIRECTORY",
                "The sender was not found in the Entra directory"));
        if ("ACTIVE".equals(matched.status())) return Optional.empty();
        return Optional.of(new SenderCheck.Rejected("SENDER_" + matched.status(),
                "The sender's directory account is " + matched.status().toLowerCase(Locale.ROOT)));
    }

    /** Whether the Entra directory is configured (pif.sender-directory.enabled); off for local fixtures. */
    public boolean enabled() {
        return settings.enabled();
    }

    /**
     * The Entra display name of the account this email resolves to (same alias, ambiguity and consistency rules as
     * {@link #check}). Empty when Entra is disabled, the email matches no account or several, or the account has no
     * name; a lookup that cannot be made throws {@link Directory.Unavailable}.
     */
    public Optional<String> displayName(String email) {
        if (!settings.enabled()) return Optional.empty();
        try {
            User user = resolve(email);
            return user == null ? Optional.empty() : Optional.ofNullable(user.name());
        } catch (AmbiguousEmail exception) {
            return Optional.empty();
        }
    }

    /** Resolve the selected verifier, including a dev override, through the same directory alias rules as intake. */
    public String workflowVerifier(String email) {
        if (!settings.enabled()) return email; // Standalone fixture mode without Entra.
        if (settings.tenantId() == null) throw new IllegalStateException("Configure the workflow verifier's Entra tenant");
        User user;
        try {
            user = resolve(email);
        } catch (AmbiguousEmail exception) {
            throw new IllegalStateException("The workflow verifier matches multiple Entra identities");
        }
        if (user == null || !"ACTIVE".equals(user.status()))
            throw new IllegalStateException("The workflow verifier needs an active Entra identity");
        return EntraActor.of(settings.tenantId().toString(), user.objectId().toString());
    }

    private User resolve(String email) {
        User matched = null;
        for (String candidate : candidates(email)) {
            Optional<User> found = lookup(candidate);
            if (found.isEmpty()) continue;
            User user = found.get();
            if (matched != null && !matched.objectId().equals(user.objectId())) throw new AmbiguousEmail();
            if (matched != null && !matched.status().equals(user.status())) {
                throw new Directory.Unavailable("Entra returned inconsistent account status");
            }
            matched = user;
        }
        return matched;
    }

    private Optional<User> lookup(String email) {
        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(settings.readTimeout())
                    .header(ServiceTokens.HEADER, tokens.authorization("entra", "directory.lookup.service"))
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("email", email)))).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 409) throw new AmbiguousEmail();
            if (response.statusCode() != 200) throw new Directory.Unavailable("Entra directory lookup failed");
            JsonNode body = json.readTree(response.body());
            if (body == null || !body.path("found").isBoolean()) throw new IllegalStateException("Invalid response");
            if (!body.path("found").asBoolean()) return Optional.empty();
            String status = body.path("status").asString("");
            if (!List.of("ACTIVE", "DISABLED", "SUSPENDED", "DELETED").contains(status)) {
                throw new IllegalStateException("Invalid account status");
            }
            String name = body.path("name").asString("").strip();
            return Optional.of(new User(UUID.fromString(body.path("entraObjectId").asString("")), status,
                    name.isEmpty() ? null : name));
        } catch (AmbiguousEmail | Directory.Unavailable failure) {
            throw failure;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Directory.Unavailable("Interrupted while checking the Entra directory");
        } catch (Exception failure) {
            // No email, response body, service token or downstream exception text reaches logs/API errors.
            throw new Directory.Unavailable("The Entra directory could not be checked");
        }
    }

    private static SenderCheck.Rejected ambiguous() {
        return new SenderCheck.Rejected("SENDER_AMBIGUOUS", "The sender matches multiple Entra directory accounts");
    }

    /** Only the two agreed corporate domains are interchangeable, with the entire local part kept unchanged. */
    private static List<String> candidates(String email) {
        String original = email.strip().toLowerCase(Locale.ROOT);
        int at = original.lastIndexOf('@');
        String domain = at < 0 ? "" : original.substring(at + 1);
        String alias = switch (domain) {
            case "uobkh.com" -> "uobkayhian.com";
            case "uobkayhian.com" -> "uobkh.com";
            default -> null;
        };
        return alias == null ? List.of(original) : List.of(original, original.substring(0, at + 1) + alias);
    }

    private static URI endpoint(Settings settings) {
        URI base = URI.create(settings.entraUrl());
        if (base.getHost() == null || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null
                || !("https".equals(base.getScheme()) || (settings.insecureHttp() && "http".equals(base.getScheme())))
                || !(base.getPath().isEmpty() || "/".equals(base.getPath()))) {
            throw new IllegalArgumentException("pif.sender-directory.entra-url must be an HTTPS origin; HTTP needs explicit testing configuration");
        }
        return base.resolve("/internal/directory/users/lookup");
    }

    private static final class AmbiguousEmail extends RuntimeException { }
}
