package com.uobkh.pif.common;

import com.uobkh.pif.config.PifProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Portal APIs accept only Gateway-signed, request/app-bound feature-v2 assertions.
 * Other APIs retain the legacy key/identity channel; browser actor headers grant no authority.
 * Local header mode applies only to those legacy routes, never to portal authentication.
 */
@Component
public class GatewayAuthentication extends OncePerRequestFilter {
    public static final String VERIFIED_IDENTITY = "pif.gateway.identity";
    public static final String ACTOR = "pif.actor";
    private static final String WORKFLOW_ACTOR = "pif.workflowActor";

    public static String workflowActor(HttpServletRequest request) {
        return requireWorkflowActor(workflowActorIfPresent(request));
    }

    public static String workflowActorIfPresent(HttpServletRequest request) {
        return request.getAttribute(WORKFLOW_ACTOR) instanceof String actor ? actor : null;
    }

    public static String requireWorkflowActor(String actor) {
        if (actor != null) return actor;
        throw new ApiException(HttpStatus.FORBIDDEN, "WORKFLOW_IDENTITY_REQUIRED",
                "A verified Entra identity is required for this workflow command");
    }
    public static final String ROLES = "pif.roles";
    public static final String KEY = "X-Workbench-Service-Key";
    public static final String IDENTITY = "X-Workbench-Identity";
    public static final String USER_PROOF = "X-Workbench-User-Proof";
    private static final Pattern BEARER = Pattern.compile("Bearer [A-Za-z0-9._~+/-]+=*");
    private static final int MAX_USER_PROOF = 16_000;

    public static String userProof(HttpServletRequest request) {
        return requireUserProof(forwardedUserProof(request));
    }

    // Carry the header to the command boundary. Repeats and edits without a task can proceed without it.
    public static String forwardedUserProof(HttpServletRequest request) {
        var values = request.getHeaders(USER_PROOF);
        if (values == null || !values.hasMoreElements()) return null;
        String value = values.nextElement();
        return values.hasMoreElements() || !validUserProof(value) ? null : value;
    }

    public static String requireUserProof(String value) {
        if (validUserProof(value)) return value;
        throw new ApiException(HttpStatus.FORBIDDEN, "USER_PROOF_REQUIRED", "Please sign in again and retry.");
    }

    private static boolean validUserProof(String value) {
        return value != null && value.length() <= MAX_USER_PROOF && BEARER.matcher(value).matches();
    }

    public static final String LOCAL_ACTOR = "X-Actor";
    public static final String LOCAL_ROLES = "X-Roles";
    private static final Pattern KEY_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43,200}");
    private static final int MAX_IDENTITY = 12_000;
    private static final int MAX_ACTOR = 200;
    private static final int MAX_ROLES = 100;

    private final PifProperties.Gateway settings;
    private final JsonMapper json;
    private final com.uobkh.pif.portal.PortalAssertions portals;

    public GatewayAuthentication(PifProperties properties, JsonMapper json) {
        this(properties,json,new com.uobkh.pif.portal.PortalAssertions(new org.springframework.core.env.StandardEnvironment(),json));
    }
    @org.springframework.beans.factory.annotation.Autowired
    public GatewayAuthentication(PifProperties properties, JsonMapper json,com.uobkh.pif.portal.PortalAssertions portals) {
        this.settings = properties.gateway();
        this.json = json;
        this.portals = portals;
    }

    /** The calling user's RBAC roles, as the gateway resolved them. */
    @SuppressWarnings("unchecked")
    public static List<String> roles(HttpServletRequest request) {
        Object roles = request.getAttribute(ROLES);
        return roles instanceof List<?> list ? (List<String>) list : List.of();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") && !portalRoute(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Caller caller;
        try {
            caller = portalRoute(request.getRequestURI()) ? fromPortal(request)
                    : graphNotification(request) ? fromGraphForward(request)
                    : settings.required() ? fromGateway(request) : fromLocalHeaders(request);
        } catch (ApiException rejected) {
            reject(response, rejected);
            return;
        }
        request.setAttribute(ACTOR, caller.actor());
        if (caller.identity() != null && "entra".equals(text(caller.identity().get("provider")))) {
            try {
                request.setAttribute(WORKFLOW_ACTOR, EntraActor.of(text(caller.identity().path("claims").get("tid")),
                        text(caller.identity().get("oid"))));
            } catch (IllegalArgumentException invalidIdentity) {
                // Other review operations can use the username. Submit requires a canonical workflow actor.
            }
        }
        request.setAttribute(ROLES, caller.roles());
        chain.doFilter(request, response);
    }

    private static boolean portalRoute(String rawPath) {
        // Normalize only to select the stronger guard; assertion checks still bind/reject the raw path.
        try {
            String path=org.springframework.web.util.UriUtils.decode(rawPath,StandardCharsets.UTF_8).replaceAll(";[^/]*","");
            return org.springframework.util.StringUtils.cleanPath(path).startsWith("/api/portal/");
        } catch(IllegalArgumentException malformed) { return rawPath.startsWith("/api/portal/"); }
    }

    // Microsoft Graph's mailbox notifications reach these two paths through the gateway's public route: the key
    // proves the gateway forwarded them, but there is no user. MailboxWebhookController checks Graph's clientState.
    private static boolean graphNotification(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "POST".equals(request.getMethod())
                && (path.equals("/api/v1/mailbox/notifications") || path.equals("/api/v1/mailbox/lifecycle"));
    }

    private Caller fromGraphForward(HttpServletRequest request) {
        if (settings.required()) verifyKey(request);
        return new Caller("microsoft-graph", List.of(), null);
    }

    private Caller fromGateway(HttpServletRequest request) {
        verifyKey(request);
        return identity(request.getHeader(IDENTITY));
    }

    private Caller fromPortal(HttpServletRequest request) {
        var identity=portals.authenticate(request);
        request.setAttribute(VERIFIED_IDENTITY,identity);
        return new Caller(identity.path("oid").asString(""),List.of(),identity);
    }

    private void verifyKey(HttpServletRequest request) {
        byte[] expected = key().getBytes(StandardCharsets.UTF_8);
        String supplied = request.getHeader(KEY);
        if (supplied == null || supplied.length() > 200
                || !MessageDigest.isEqual(expected, supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "GATEWAY_AUTHENTICATION_REQUIRED",
                    "Only the Workbench gateway may call this API");
        }
    }

    private String key() {
        try {
            String key = Files.readString(Path.of(settings.keyFile())).strip();
            if (!KEY_FORMAT.matcher(key).matches()) throw new IllegalArgumentException("malformed key");
            return key;
        } catch (Exception unavailable) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GATEWAY_CHANNEL_NOT_CONFIGURED",
                    "The gateway channel key is not configured");
        }
    }

    /** The gateway's identity is base64url JSON; the actor is its username, else its object id. */
    private Caller identity(String header) {
        try {
            if (header == null || header.isBlank() || header.length() > MAX_IDENTITY) {
                throw new IllegalArgumentException("missing identity");
            }
            JsonNode identity = json.readTree(Base64.getUrlDecoder().decode(header));
            String username = text(identity.get("username"));
            String actor = checked(username.isBlank() ? text(identity.get("oid")) : username);
            List<String> roles = new ArrayList<>();
            JsonNode list = identity.get("roles");
            if (list != null && !list.isNull()) {
                if (!list.isArray() || list.size() > MAX_ROLES) throw new IllegalArgumentException("invalid roles");
                for (JsonNode role : list) roles.add(checked(text(role)));
            }
            return new Caller(actor, List.copyOf(roles), identity);
        } catch (Exception invalid) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_IDENTITY",
                    "The request carries no valid user identity");
        }
    }

    private static Caller fromLocalHeaders(HttpServletRequest request) {
        String actor;
        try {
            actor = checked(request.getHeader(LOCAL_ACTOR));
        } catch (IllegalArgumentException missing) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ACTOR_REQUIRED", "Send the acting user in X-Actor");
        }
        String roles = request.getHeader(LOCAL_ROLES);
        return new Caller(actor, roles == null ? List.of()
                : Arrays.stream(roles.split(",")).map(String::strip).filter(role -> !role.isEmpty()).limit(MAX_ROLES)
                        .toList(), null);
    }

    private static String checked(String value) {
        String stripped = value == null ? "" : value.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_ACTOR || stripped.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("invalid value");
        }
        return stripped;
    }

    private static String text(JsonNode node) {
        return node == null || !node.isString() ? "" : node.asString();
    }

    private void reject(HttpServletResponse response, ApiException rejected) throws IOException {
        response.setStatus(rejected.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getOutputStream().write(json.writeValueAsBytes(new ApiError(Instant.now(), rejected.status().value(),
                rejected.code(), rejected.getMessage(), List.of())));
    }

    private record Caller(String actor, List<String> roles, JsonNode identity) { }
}
