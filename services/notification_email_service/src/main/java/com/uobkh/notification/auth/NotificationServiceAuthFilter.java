package com.uobkh.notification.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.notification.common.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
final class NotificationServiceAuthFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationServiceAuthFilter.class);
    private static final String HEADER = "X-Service-Authorization";
    private static final String GATEWAY = "notification.gateway";
    private static final PathPattern API = pattern("/api/v1/**");
    private static final PathPattern SEND = pattern("/api/v1/notifications");
    private static final PathPattern READ = pattern("/api/v1/notifications/{id}");
    private static final PathPattern OUTCOMES = pattern("/api/v1/notifications/outcomes");
    private static final List<PathPattern> TEMPLATES = List.of(
            pattern("/api/v1/templates"), pattern("/api/v1/templates/published-page"),
            pattern("/api/v1/templates/{key}/versions"), pattern("/api/v1/templates/{key}/versions/{version}"));
    private static final List<PathPattern> RECIPIENTS = List.of(
            pattern("/api/v1/recipient-groups"), pattern("/api/v1/recipient-groups/{key}"));
    private final NotificationServiceJwt jwt;
    private final ObjectMapper json;

    NotificationServiceAuthFilter(NotificationServiceJwt jwt, ObjectMapper json) {
        this.jwt = jwt;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (jwt.enabled()) {
            // Use the same decoded path segments and servlet mapping as Spring MVC.
            PathContainer path = ServletRequestPathUtils.parse(request).pathWithinApplication();
            if (API.matches(path)) {
                var headers = request.getHeaders(HEADER);
                String header = headers.hasMoreElements() ? headers.nextElement() : null;
                var caller = headers.hasMoreElements() ? null : jwt.verify(header);
                if (caller == null) {
                    refuse(response, 401, "NOTIFICATION_SERVICE_AUTH_REQUIRED", "A valid service token is required");
                    return;
                }
                String scope = requiredScope(request.getMethod(), path);
                boolean gatewaySubject = "workbench-api".equals(caller.subject());
                boolean gateway = gatewaySubject && caller.scopes().contains(GATEWAY);
                boolean allowed = switch (scope) {
                    case GATEWAY -> gateway;
                    case "notification.send", "notification.read" -> caller.scopes().contains(scope);
                    default -> gateway || caller.scopes().contains(scope);
                };
                if (!allowed || (gatewaySubject && !matchesRequest(caller, request))) {
                    LOG.warn("Notification service authorization refused for subject={} requiredScope={}", caller.subject(), scope);
                    refuse(response, 403, "NOTIFICATION_SERVICE_SCOPE_FORBIDDEN", "Service scope is forbidden for this endpoint");
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean matchesRequest(NotificationServiceJwt.Caller caller, HttpServletRequest request) {
        return request.getMethod().equals(caller.method())
                && request.getRequestURI().equals(caller.path())
                && Objects.toString(request.getQueryString(), "").equals(caller.query())
                && Objects.equals(request.getHeader("X-Actor"), caller.actor())
                && (caller.userTokenHash() == null
                    || matchesAuthorization(request.getHeader("Authorization"), caller.userTokenHash()));
    }

    private static boolean matchesAuthorization(String authorization, Object expectedHash) {
        if (authorization == null) return false;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(authorization.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).equals(expectedHash);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is not available", unavailable);
        }
    }

    private void refuse(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), new ApiError(Instant.now(), status, code, message, List.of()));
    }

    private static String requiredScope(String method, PathContainer path) {
        if ("POST".equals(method)) {
            if (OUTCOMES.matches(path)) return "notification.outcomes.read";
            if (SEND.matches(path)) return "notification.send";
        }
        if ("GET".equals(method) || "HEAD".equals(method)) {
            if (READ.matches(path)) return "notification.read";
            if (TEMPLATES.stream().anyMatch(pattern -> pattern.matches(path))) return "notification.templates.read";
            if (RECIPIENTS.stream().anyMatch(pattern -> pattern.matches(path))) return "notification.recipient-groups.read";
        }
        return GATEWAY;
    }

    private static PathPattern pattern(String path) {
        return PathPatternParser.defaultInstance.parse(path);
    }
}
