package com.uobkh.notification.template.authoring;

import com.uobkh.notification.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Resolves only the original user's current permissions and exact existing Gateway session. */
@Component
public class TemplateAuthoringAccess {
    public static final String DOMAIN = "EMAIL_TEMPLATE";
    private final String gatewayUrl;
    private final Environment environment;
    private final RestClient client;

    public TemplateAuthoringAccess(@Value("${authoring.gateway-url:}") String gatewayUrl, Environment environment) {
        this.gatewayUrl = gatewayUrl;
        this.environment = environment;
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    public record Actor(String actor, boolean editor, boolean publisher) {
        public void requireEditor() { if (!editor) throw denied("Email Template Editor role required"); }
        public void requirePublisher() { if (!publisher) throw denied("Email Template Publisher role required"); }
        public void requireAccess() { if (!editor && !publisher) throw denied("Email Template authoring role required"); }
    }

    public record AccessResponse(String domain, String actor, boolean editor, boolean publisher, String sessionId) { }

    /** No actor, role or owner supplied by the browser is used as authority. */
    public Actor current(HttpServletRequest request) {
        String bearer = request.getHeader("Authorization"), session = request.getHeader("X-Session-Id");
        if (bearer == null || !bearer.startsWith("Bearer ") || bearer.length() > 32768
                || bearer.substring(7).isBlank() || session == null || session.isBlank() || session.length() > 100) {
            throw denied("A verified user token and active Workbench session are required");
        }
        try {
            URI target = target();
            AccessResponse result = client.post().uri(target)
                    .header("Authorization", bearer).header("X-Session-Id", session)
                    .body(Map.of("domain", DOMAIN)).retrieve().body(AccessResponse.class);
            if (result == null || !DOMAIN.equals(result.domain()) || !session.equals(result.sessionId())
                    || result.actor() == null || !result.actor().matches("entra-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")) {
                throw denied("Gateway authoring identity does not match the requested domain and session");
            }
            Actor actor = new Actor(result.actor(), result.editor(), result.publisher());
            actor.requireAccess();
            return actor;
        } catch (org.springframework.web.client.RestClientResponseException failure) {
            if (failure.getStatusCode().value() == 401 || failure.getStatusCode().value() == 403)
                throw denied("Workbench authoring access is not permitted");
            throw unavailable();
        } catch (ApiException failure) { throw failure; }
        catch (Exception failure) { throw unavailable(); }
    }

    URI target() {
        try {
            URI origin = URI.create(gatewayUrl.trim());
            if (!validOrigin(origin) || !(origin.getPath().isEmpty() || origin.getPath().equals("/"))
                    || !("https".equals(origin.getScheme()) || allowDevelopmentHttp(origin))) {
                throw unavailable();
            }
            return origin.resolve("/api/rbac/authoring-access");
        } catch (ApiException failure) { throw failure; }
        catch (Exception failure) { throw unavailable(); }
    }

    private boolean allowDevelopmentHttp(URI origin) {
        if (!"http".equals(origin.getScheme()) || origin.getPort() < 1
                || !"insecure-http-test".equals(environment.getProperty("SERVICE_AUTH_TRANSPORT", ""))
                || !"dev".equals(environment.getProperty("SERVICE_AUTH_HTTP_TEST_NAMESPACE", ""))) return false;
        var allowed = new HashSet<String>();
        for (String entry : environment.getProperty("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS", "").split(",", -1)) {
            URI candidate = URI.create(entry.trim());
            if (!validOrigin(candidate) || !"http".equals(candidate.getScheme()) || candidate.getPort() < 1
                    || !candidate.getPath().isEmpty()) return false;
            allowed.add(originKey(candidate));
        }
        return allowed.size() <= 10 && allowed.contains(originKey(origin));
    }

    private static boolean validOrigin(URI uri) {
        return uri.getHost() != null && uri.getUserInfo() == null && uri.getQuery() == null
                && uri.getFragment() == null && uri.getPort() != 0 && uri.getPort() <= 65535;
    }

    private static String originKey(URI uri) {
        return uri.getScheme() + "://" + uri.getHost().toLowerCase(Locale.ROOT) + ":" + uri.getPort();
    }

    static ApiException denied(String message) { return new ApiException(HttpStatus.FORBIDDEN, "TEMPLATE_AUTHORING_FORBIDDEN", message); }
    static ApiException unavailable() { return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
            "TEMPLATE_AUTHORING_ACCESS_UNAVAILABLE", "Gateway authoring verification is unavailable or not configured"); }
}
