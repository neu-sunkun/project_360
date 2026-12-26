package com.workbench.security;

import com.workbench.shared.Json;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;

public record User(
    String provider,
    String oid,
    String name,
    String username,
    List<String> roles,
    Map<String, Object> claims,
    String sessionKey) {
  public String ownerKey() {
    return provider + ":" + oid;
  }

  /** Human-readable action stamp from the verified identity, never a contact email. */
  public String actionName() {
    return name == null || name.isBlank() ? oid : name.strip();
  }

  public boolean has(String... allowed) {
    return Arrays.stream(allowed)
        .anyMatch(
            wanted ->
                "*".equals(wanted)
                    || roles.stream().anyMatch(role -> role.equalsIgnoreCase(wanted)));
  }

  public static User from(HttpServletRequest request) {
    User user = (User) request.getAttribute("user");
    if (user == null)
      throw new com.workbench.shared.ApiException(401, "Authenticated user required");
    return user;
  }

  public Map<String, Object> profile(String sessionId) {
    return Json.map(
        "oid",
        oid,
        "name",
        name,
        "username",
        username,
        "roles",
        roles,
        "provider",
        provider,
        "sessionId",
        sessionId);
  }
}
