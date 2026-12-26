package com.uobkh.pif.common;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Service credentials for calls no user makes (mailbox intake): a short-lived JWT for one audience and one scope,
 * minted by the Workbench gateway ({@code POST /api/service-auth/token}) in exchange for this pod's Kubernetes
 * service-account token, the same wire contract Case API and Workflow Service use. Sent as
 * {@code X-Service-Authorization}; the receiver verifies it against the gateway's JWKS. Tokens are cached until shortly
 * before they expire and never logged.
 */
@Component
public class ServiceTokens {
    public static final String HEADER = "X-Service-Authorization";

    /** {@code pif.service-auth}: off unless enabled; the gateway URL must be HTTPS unless insecure-http is set (dev). */
    @ConfigurationProperties("pif.service-auth")
    public record Settings(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("") String gatewayUrl,
            @DefaultValue("/var/run/secrets/workbench/serviceaccount/token") String workloadTokenFile,
            // EKS dev runs the gateway over plain HTTP inside the cluster (its serviceAuth.transport).
            @DefaultValue("false") boolean insecureHttp,
            @DefaultValue("5s") Duration timeout
    ) { }

    private record Cached(String token, Instant expires) { }

    private final Settings settings;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;
    private final Map<String, Cached> cache = new HashMap<>();

    @Autowired
    public ServiceTokens(Settings settings, JsonMapper json, Clock clock) {
        this(settings, json, clock, HttpClient.newBuilder().connectTimeout(settings.timeout())
                .followRedirects(HttpClient.Redirect.NEVER).build());
    }

    ServiceTokens(Settings settings, JsonMapper json, Clock clock, HttpClient http) {
        this.settings = settings;
        this.json = json;
        this.clock = clock;
        this.http = http;
    }

    /** Whether service JWTs are configured at all (pif.service-auth.enabled). */
    public boolean enabled() {
        return settings.enabled();
    }

    /** {@code Bearer <jwt>} for this audience and scope; throws {@link ServiceUnavailable} when none can be had. */
    public synchronized String authorization(String audience, String scope) {
        if (!settings.enabled()) throw new ServiceUnavailable("Service authentication is not enabled (pif.service-auth)");
        String key = audience + " " + scope;
        Cached cached = cache.get(key);
        if (cached != null && cached.expires().isAfter(clock.instant().plusSeconds(30))) return "Bearer " + cached.token();
        try {
            String workload = Files.readString(Path.of(settings.workloadTokenFile())).strip();
            if (workload.isEmpty() || workload.length() > 16_384) throw new IllegalStateException("workload token");
            HttpRequest request = HttpRequest.newBuilder(gateway("/api/service-auth/token")).timeout(settings.timeout())
                    .header("Authorization", "Bearer " + workload).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                            Map.of("audience", audience, "scopes", List.of(scope))))).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException("HTTP " + response.statusCode());
            String token = json.readTree(response.body()).path("access_token").asString("");
            if (token.isBlank()) throw new IllegalStateException("no token");
            cache.put(key, new Cached(token, expiry(token)));
            return "Bearer " + token;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ServiceUnavailable("Interrupted while getting a service token");
        } catch (Exception failure) {
            throw new ServiceUnavailable("No service token for " + audience + " (" + failure.getMessage() + ")");
        }
    }

    /** The token's exp claim, read only to size the cache: the receiver does the verifying. */
    private Instant expiry(String token) {
        String[] parts = token.split("\\.");
        if (parts.length != 3) throw new IllegalStateException("malformed token");
        JsonNode claims = json.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
        return Instant.ofEpochSecond(claims.path("exp").asLong(0));
    }

    private URI gateway(String path) {
        URI uri = URI.create(settings.gatewayUrl().replaceAll("/+$", "") + path);
        boolean secure = "https".equals(uri.getScheme()) || (settings.insecureHttp() && "http".equals(uri.getScheme()));
        if (!secure || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new IllegalStateException("pif.service-auth.gateway-url must be HTTPS");
        }
        return uri;
    }

    /** No service credential now; the caller retries later. */
    public static final class ServiceUnavailable extends RuntimeException {
        public ServiceUnavailable(String message) { super(message); }
    }
}
