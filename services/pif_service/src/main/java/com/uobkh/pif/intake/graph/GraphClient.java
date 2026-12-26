package com.uobkh.pif.intake.graph;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The few Microsoft Graph calls mailbox intake makes, with an app-only token: a message's MIME, the inbox delta, and
 * the change-notification subscription. Reads only; nothing in the mailbox is marked or moved. 429 and 503 are retried
 * after Graph's Retry-After, at most three times. Tokens, secrets and message content are never logged.
 */
public class GraphClient {
    private static final int ATTEMPTS = 3;
    private static final Duration MAX_WAIT = Duration.ofSeconds(30);

    private final GraphProperties settings;
    private final JsonMapper json;
    private final HttpClient http;
    private final Clock clock;
    private String token;
    private Instant tokenExpires = Instant.EPOCH;

    public GraphClient(GraphProperties settings, JsonMapper json, Clock clock) {
        this(settings, json, clock, HttpClient.newBuilder().connectTimeout(settings.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build());
    }

    GraphClient(GraphProperties settings, JsonMapper json, Clock clock, HttpClient http) {
        this.settings = settings;
        this.json = json;
        this.clock = clock;
        this.http = http;
    }

    /** A message the delta reports as added, with when it was received. */
    public record Arrival(String id, Instant receivedAt) { }

    /** One page of inbox changes: arrivals, and the next page or the cursor for the next poll. */
    public record DeltaPage(List<Arrival> created, String nextLink, String deltaLink) { }

    /** The delta cursor expired (410): start again from an empty cursor. */
    public static final class DeltaExpired extends RuntimeException {
        DeltaExpired() { super("The Graph delta cursor expired"); }
    }

    public record Subscription(String id, Instant expires) { }

    /** The message's full MIME (headers and all), or empty when it no longer exists. */
    public Optional<byte[]> mime(String messageId) {
        HttpResponse<byte[]> response = send(get(mailboxUrl("/messages/" + segment(messageId) + "/$value")));
        if (response.statusCode() == 404) return Optional.empty();
        expect(response, 200, "message");
        return Optional.of(response.body());
    }

    /** The first delta page for the inbox (link null), or the page a nextLink or deltaLink names. */
    public DeltaPage delta(String link) {
        String url = link == null ? mailboxUrl("/mailFolders('inbox')/messages/delta?$select=id,receivedDateTime") : sameOrigin(link);
        HttpResponse<byte[]> response = send(authorized(HttpRequest.newBuilder(URI.create(url)))
                .header("Prefer", "odata.maxpagesize=50").GET().build());
        if (response.statusCode() == 410) throw new DeltaExpired();
        expect(response, 200, "delta");
        JsonNode page = json.readTree(response.body());
        List<Arrival> created = new ArrayList<>();
        for (JsonNode item : page.path("value")) {
            // Deleted or moved-away messages come back as @removed; only arrivals matter here.
            if (item.has("@removed")) continue;
            String id = item.path("id").asString("");
            String received = item.path("receivedDateTime").asString("");
            if (!id.isBlank()) created.add(new Arrival(id, received.isBlank() ? null : Instant.parse(received)));
        }
        return new DeltaPage(created, text(page.get("@odata.nextLink")), text(page.get("@odata.deltaLink")));
    }

    public Subscription subscribe(String clientState) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("changeType", "created");
        body.put("notificationUrl", settings.webhookUrl());
        body.put("lifecycleNotificationUrl", settings.lifecycleUrl());
        body.put("resource", "users/" + segment(settings.mailbox()) + "/mailFolders('inbox')/messages");
        body.put("expirationDateTime", expiry().toString());
        body.put("clientState", clientState);
        HttpResponse<byte[]> response = send(authorized(HttpRequest.newBuilder(URI.create(settings.graphUrl() + "/subscriptions")))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build());
        expect(response, 201, "subscription");
        return subscription(response.body());
    }

    /** Extends the subscription; empty when Graph no longer has it (create a new one). */
    public Optional<Subscription> renew(String subscriptionId) {
        HttpResponse<byte[]> response = send(authorized(HttpRequest.newBuilder(
                URI.create(settings.graphUrl() + "/subscriptions/" + segment(subscriptionId))))
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(
                        json.writeValueAsString(Map.of("expirationDateTime", expiry().toString())))).build());
        if (response.statusCode() == 404) return Optional.empty();
        expect(response, 200, "subscription renewal");
        return Optional.of(subscription(response.body()));
    }

    private Subscription subscription(byte[] body) {
        JsonNode created = json.readTree(body);
        return new Subscription(created.path("id").asString(""), Instant.parse(created.path("expirationDateTime").asString()));
    }

    private Instant expiry() {
        return clock.instant().plus(settings.subscriptionLifetime());
    }

    private HttpRequest get(String url) {
        return authorized(HttpRequest.newBuilder(URI.create(url))).GET().build();
    }

    private HttpRequest.Builder authorized(HttpRequest.Builder builder) {
        return builder.timeout(settings.readTimeout()).header("Authorization", "Bearer " + token());
    }

    /** App-only token for Graph, cached until a minute before it expires. */
    private synchronized String token() {
        if (token != null && clock.instant().isBefore(tokenExpires.minusSeconds(60))) return token;
        String secret;
        try {
            secret = Files.readString(Path.of(settings.clientSecretFile())).strip();
        } catch (IOException unreadable) {
            throw new GraphUnavailable("The Graph client secret could not be read");
        }
        String form = "grant_type=client_credentials&scope=" + encode("https://graph.microsoft.com/.default")
                + "&client_id=" + encode(settings.clientId()) + "&client_secret=" + encode(secret);
        HttpRequest request = HttpRequest.newBuilder(URI.create(settings.loginUrl() + "/" + segment(settings.tenantId())
                        + "/oauth2/v2.0/token"))
                .timeout(settings.readTimeout()).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        HttpResponse<byte[]> response = send(request);
        expect(response, 200, "token");
        JsonNode body = json.readTree(response.body());
        token = body.path("access_token").asString("");
        tokenExpires = clock.instant().plusSeconds(body.path("expires_in").asLong(0));
        if (token.isBlank()) throw new GraphUnavailable("Graph returned no access token");
        return token;
    }

    private HttpResponse<byte[]> send(HttpRequest request) {
        for (int attempt = 1; ; attempt++) {
            HttpResponse<byte[]> response;
            try {
                response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            } catch (IOException failure) {
                if (attempt >= ATTEMPTS) throw new GraphUnavailable("Graph could not be reached");
                pause(Duration.ofSeconds(attempt));
                continue;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new GraphUnavailable("Interrupted while calling Graph");
            }
            int status = response.statusCode();
            if ((status == 429 || status == 503 || status == 504) && attempt < ATTEMPTS) {
                pause(retryAfter(response).orElse(Duration.ofSeconds(2L * attempt)));
                continue;
            }
            return response;
        }
    }

    private static Optional<Duration> retryAfter(HttpResponse<?> response) {
        try {
            return response.headers().firstValue("Retry-After").map(Long::parseLong).map(Duration::ofSeconds)
                    .map(wait -> wait.compareTo(MAX_WAIT) > 0 ? MAX_WAIT : wait);
        } catch (NumberFormatException unparseable) {
            return Optional.empty();
        }
    }

    private static void pause(Duration wait) {
        try {
            Thread.sleep(wait.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new GraphUnavailable("Interrupted while waiting to retry Graph");
        }
    }

    private static void expect(HttpResponse<?> response, int status, String what) {
        // The status and Graph's request id only: bodies can hold message content.
        if (response.statusCode() != status) {
            throw new GraphUnavailable("Graph " + what + " call failed with HTTP " + response.statusCode()
                    + response.headers().firstValue("request-id").map(id -> " (request-id " + id + ")").orElse(""));
        }
    }

    private String mailboxUrl(String path) {
        return settings.graphUrl() + "/users/" + segment(settings.mailbox()) + path;
    }

    // A nextLink/deltaLink must point back at the configured Graph origin (HTTPS, checked at startup); the token is
    // never sent elsewhere.
    private String sameOrigin(String link) {
        URI configured = URI.create(settings.graphUrl()), given = URI.create(link);
        if (!configured.getScheme().equals(given.getScheme()) || !configured.getHost().equalsIgnoreCase(given.getHost())
                || given.getPort() != configured.getPort() || given.getUserInfo() != null) {
            throw new GraphUnavailable("Graph returned a link to another origin");
        }
        return link;
    }

    private static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() ? null : node.asString();
    }

    /** Graph could not answer now; the caller retries later. */
    public static final class GraphUnavailable extends RuntimeException {
        public GraphUnavailable(String message) { super(message); }
    }
}
