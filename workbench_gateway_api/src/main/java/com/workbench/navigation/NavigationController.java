package com.workbench.navigation;

import com.workbench.security.*;
import com.workbench.rbac.RbacService;
import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class NavigationController {
  private final Env env;
  private final Sessions sessions;
  private final ModuleRegistry registry;
  private final RbacService rbac;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  EntraServiceClient entra;

  public NavigationController(Env env, Sessions sessions, ModuleRegistry registry, RbacService rbac) {
    this.env = env;
    this.sessions = sessions;
    this.registry = registry;
    this.rbac = rbac;
  }

  public Map<String, Object> registry() {
    return registry.load();
  }

  @GetMapping("/api/modules")
  public Object modules(HttpServletRequest request) {
    User user = User.from(request);
    List<Map<String, Object>> visible =
        registry.all(user).stream()
            .filter(
                m ->
                    !m.containsKey("roles")
                        || Json.array(m.get("roles")).stream()
                            .anyMatch(r -> user.has(Json.text(r))))
            .sorted(
                Comparator.comparingDouble(
                    m -> m.get("order") instanceof Number n ? n.doubleValue() : 999))
            .toList();
    return Json.map("modules", visible, "personas", rbac.roleCatalogue(user));
  }

  @GetMapping("/api/me")
  public Object me(HttpServletRequest request) {
    User user = User.from(request);
    return user.profile(Json.text(session(request).get("sessionId")));
  }

  @GetMapping("/api/auth/session")
  public Object sessionInfo(HttpServletRequest request) {
    User user = User.from(request);
    Map<String, Object> record = session(request);
    return Json.map(
        "sessionId",
        record.get("sessionId"),
        "provider",
        user.provider(),
        "user",
        Json.map("name", user.name(), "username", user.username(), "roles", user.roles()),
        "createdAt",
        record.get("createdAt"),
        "lastActivityAt",
        record.get("lastActivityAt"),
        "absoluteExpiresAt",
        record.get("absoluteExpiresAt"),
        "idleTimeoutMs",
        sessions.idleMs());
  }

  @GetMapping("/api/auth/sessions")
  public Object list(HttpServletRequest request) {
    return Json.map("sessions", sessions.list(Json.text(session(request).get("sub"))));
  }

  @PostMapping("/api/auth/logout")
  public Object logout(HttpServletRequest request,jakarta.servlet.http.HttpServletResponse servletResponse) {
    User user = User.from(request);
    sessions.revoke(Json.text(session(request).get("sessionId")));
    Map<String, Object> response = Json.map("loggedOut", true, "provider", user.provider());
    if(entra!=null&&entra.enabled())response.putAll(entra.privateJson("POST","logout",request,servletResponse));
    if (user.provider().equals("keycloak") && !env.get("KEYCLOAK_END_SESSION_ENDPOINT").isEmpty())
      response.put("endSessionEndpoint", env.get("KEYCLOAK_END_SESSION_ENDPOINT"));
    return response;
  }

  @PostMapping("/api/auth/sessions/revoke-all")
  public Object all(HttpServletRequest request) {
    return Json.map("revoked", sessions.revokeAll(Json.text(session(request).get("sub"))));
  }

  public static Map<String, Object> session(HttpServletRequest request) {
    return Json.object(request.getAttribute("session"));
  }
}
