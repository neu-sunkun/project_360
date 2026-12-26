package com.workbench.security;

import com.workbench.gateway.NotificationRoute;
import com.workbench.shared.*;
import com.workbench.rbac.RbacService;
import com.workbench.servicebridge.GraphMailWebhookController;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

@Component
@Order(1)
public class ApiSecurity extends OncePerRequestFilter {
  private static final PathPattern API = PathPatternParser.defaultInstance.parse("/api/**");
  // Encoded letters, digits, separators and percent signs are never needed; other encoded characters stay valid in identifiers.
  private static final Pattern DISGUISED_PATH = Pattern.compile(
      "[;\\\\]|//|/\\.{1,2}(?:/|$)|%(?:2[DEF5]|3[0-9B]|4[1-9A-F]|5[0-9ACF]|6[1-9A-F]|7[0-9A])",
      Pattern.CASE_INSENSITIVE);

  final Env env;
  final TokenVerifier verifier;
  final Sessions sessions;
  final RbacService rbac;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  EntraServiceClient entra;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  com.workbench.portal.PortalSettings portals;
  final Map<String, long[]> hits = new ConcurrentHashMap<>();

  public ApiSecurity(Env env, TokenVerifier verifier, Sessions sessions, RbacService rbac) {
    this.env = env;
    this.verifier = verifier;
    this.sessions = sessions;
    this.rbac = rbac;
  }

  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String supplied = request.getHeader("x-request-id");
    String id =
        supplied != null && supplied.matches("[A-Za-z0-9._:-]{8,100}")
            ? supplied
            : UUID.randomUUID().toString();
    request.setAttribute("requestId", id);
    response.setHeader("x-request-id", id);
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("X-Frame-Options", "DENY");
    response.setHeader("Referrer-Policy", "no-referrer");
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Cross-Origin-Resource-Policy", "same-site");
    response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
    if (env.flag("GATEWAY_HSTS"))
      response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
    if (!request.getRequestURI().equals("/health")
        && !request.getRequestURI().equals("/ready")
        && !request.getRequestURI().equals("/metrics")) {
      long now = System.currentTimeMillis();
      long[] entry =
          hits.compute(
              request.getRemoteAddr(),
              (key, old) ->
                  old == null || old[1] <= now
                      ? new long[] {1, now + env.number("GATEWAY_GLOBAL_WINDOW_MS", 60000)}
                      : new long[] {old[0] + 1, old[1]});
      if (entry[0] > env.number("GATEWAY_GLOBAL_MAX", 6000)) {
        response.setHeader(
            "Retry-After", String.valueOf(Math.max(1, (entry[1] - now + 999) / 1000)));
        error(response, new ApiException(429, "Too many requests"));
        return;
      }
      if (hits.size() > 10000) hits.entrySet().removeIf(e -> e.getValue()[1] < now);
    }
    String origin = request.getHeader("Origin");
    String originPath = request.getRequestURI();
    // Reject ambiguous portal paths before the auth exemption; proxy and MVC must see the same route.
    // PortalController's call to PortalAuthentication.identity() is the real authentication guard.
    if (originPath.startsWith("/api/portal/") && (originPath.contains("%") || originPath.contains(";")
        || originPath.contains("\\") || originPath.contains("//")
        || java.util.Arrays.asList(originPath.split("/")).stream().anyMatch(p -> p.equals(".") || p.equals("..")))) {
      error(response,new ApiException(400,"INVALID_PORTAL_PATH","invalid portal path"));return;
    }
    // Every guard here and in the controllers compares the raw path; upstreams route the decoded one.
    if (DISGUISED_PATH.matcher(originPath).find()) {
      error(response, new ApiException(400, "Invalid path"));
      return;
    }
    if (origin != null) {
      boolean portalRoute=originPath.startsWith("/api/portal/");
      boolean portalOrigin=portals!=null && portals.enabled() && portals.apps().stream().anyMatch(app ->
          app.origin().equals(origin) && (originPath.startsWith("/api/portal/"+app.portal()+"/")
              || originPath.equals("/api/auth/entra/callback/"+app.application())));
      if (portalOrigin || !portalRoute && env.list("CORS_ORIGIN", "http://localhost:5173").contains(origin)) {
        response.setHeader("Access-Control-Allow-Origin", origin);
        response.setHeader("Vary", "Origin");
        response.setHeader("Access-Control-Allow-Credentials", "true");
        response.setHeader(
            "Access-Control-Expose-Headers",
            "x-session-id,x-request-id,x-csrf-token,Content-Disposition,RateLimit-Limit,RateLimit-Remaining,RateLimit-Reset,Retry-After");
      } else {
        error(response, portalRoute ? new ApiException(403,"REQUEST_VERIFICATION_REQUIRED","request verification required")
            : new ApiException(403, "Origin not permitted"));
        return;
      }
    }
    if ("OPTIONS".equals(request.getMethod())) {
      String requestedMethod = request.getHeader("Access-Control-Request-Method");
      if (NotificationRoute.matchesRoutePath(originPath)
          && (origin == null || requestedMethod == null || requestedMethod.isBlank())) {
        error(response, NotificationRoute.forbidden());
        return;
      }
      response.setHeader("Access-Control-Allow-Methods", "GET,POST,PUT,PATCH,DELETE,HEAD,OPTIONS");
      response.setHeader(
          "Access-Control-Allow-Headers",
          "Authorization,Content-Type,x-session-id,x-request-id,x-csrf-token,If-Match,If-None-Match,Range");
      response.setStatus(204);
      return;
    }
    String path = request.getRequestURI();
    // Use the same parsed path as Spring MVC to decide which requests require sign-in.
    if (!API.matches(ServletRequestPathUtils.parse(request).pathWithinApplication())
        || path.equals("/api/uam/jwks.json")
        || path.equals("/api/service-auth/token")
        || path.equals("/api/service-auth/jwks.json")
        // PortalController independently verifies the fixed app cookie/token and request CSRF.
        // These external guests must never resolve Workbench RBAC or create Workbench sessions.
        || path.startsWith("/api/portal/")
        || path.equals("/api/auth/config")
        || path.equals("/api/auth/entra/login")
        || path.equals("/api/auth/entra/status")
        || path.startsWith("/api/auth/entra/callback/")
        || path.startsWith("/api/entra-sync/notifications/")
        || ("POST".equals(request.getMethod()) && path.equals(GraphMailWebhookController.PATH))
        // Graph mailbox webhooks for pif-service: exactly these two POST paths; pif-service checks clientState.
        || ("POST".equals(request.getMethod())
            && (path.equals("/api/pif-mailbox/notifications") || path.equals("/api/pif-mailbox/lifecycle")))
        || path.startsWith("/api/notifications/internal/")
        || path.equals("/api/rbac/internal/workflow")
        // This user-scoped endpoint verifies the original bearer plus an exact
        // existing session itself; backend callers have no browser login cookie.
        || path.equals("/api/rbac/authoring-access")) {
      chain.doFilter(request, response);
      return;
    }
    try {
      EntraServiceClient.Identity serviceIdentity=null;
      if(entra!=null && entra.enabled()) {
        serviceIdentity=entra.resolve(request,response);
        String suppliedSession=request.getHeader("x-session-id");
        if(suppliedSession!=null&&!suppliedSession.isBlank()&&!suppliedSession.equals(serviceIdentity.bindingId()))
          throw new ApiException(401,"The signed-in account or session changed; reload Workbench");
        request=EntraServiceClient.authorized(request,serviceIdentity.accessToken());
        response.setHeader("x-csrf-token",serviceIdentity.csrf());
      }
      String auth = request.getHeader("Authorization");
      User user = env.flag("BYPASS_AUTH") ? verifier.mock() : verifier.verify(bearer(auth), true);
      // Logout/session revocation stays available even when local access is disabled.
      if (!List.of("/api/auth/logout","/api/auth/sessions/revoke-all").contains(path))
        user = rbac.applicationUser(user);
      boolean stream=path.equals("/api/notifications/stream")
                  || path.equals("/api/services/workflow-platform/api/v1/changes")
                  || path.equals("/api/services/workflow-platform-cases/api/v1/cases/changes");
      Map<String, Object> session = serviceIdentity==null?sessions.authenticate(user,request.getHeader("x-session-id"),stream)
        :sessions.authenticateBound(user,serviceIdentity.bindingId(),stream);
      request.setAttribute("user", user);
      request.setAttribute("session", session);
      response.setHeader("x-session-id", Json.text(session.get("sessionId")));
    } catch (ApiException e) {
      error(response, e);
      return;
    } catch (Exception e) {
      error(response, new ApiException(401, "Invalid, expired, or revoked session"));
      return;
    }
    chain.doFilter(request, response);
  }

  public static String bearer(String header) {
    if (header == null || !header.startsWith("Bearer ") || header.substring(7).isBlank())
      throw new ApiException(401, "Missing bearer token");
    return header.substring(7);
  }

  private static void error(HttpServletResponse response, ApiException error) throws IOException {
    response.setStatus(error.status);
    response.setContentType("application/json");
    response.getWriter().write(Json.encode(error.code==null?Json.map("error", error.getMessage()):ApiErrors.portalError(error)));
  }
}
