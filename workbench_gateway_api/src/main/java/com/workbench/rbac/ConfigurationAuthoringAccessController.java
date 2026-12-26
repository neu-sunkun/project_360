package com.workbench.rbac;

import com.workbench.gateway.GatewayController;
import com.workbench.security.*;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** User-scoped introspection for independently owned configuration services.
 * No actor selector, service credential, cookie login or session creation is accepted here.
 */
@RestController
public class ConfigurationAuthoringAccessController {
  private static final Map<String,String> DOMAINS = Map.of(
      "CASE_CONFIGURATION", "case-configuration", "EMAIL_TEMPLATE", "email-template");
  private final Env env;
  private final TokenVerifier tokens;
  private final Sessions sessions;
  private final WorkflowRbacController rbac;

  public ConfigurationAuthoringAccessController(Env env, TokenVerifier tokens,
      Sessions sessions, WorkflowRbacController rbac) {
    this.env=env;this.tokens=tokens;this.sessions=sessions;this.rbac=rbac;
  }

  public record AccessRequest(String domain) {}

  @PostMapping("/api/rbac/authoring-access")
  public Map<String,Object> access(
      @RequestHeader(name="Authorization",required=false) String bearer,
      @RequestHeader(name="X-Session-Id",required=false) String sessionId,
      @RequestBody AccessRequest request) {
    String prefix=request==null||request.domain()==null?null:DOMAINS.get(request.domain());
    if(prefix==null)throw ApiException.bad("Unknown configuration authoring domain");
    if(env.flag("BYPASS_AUTH"))throw new ApiException(403,"Verified Entra authentication is required");
    if(bearer==null||!bearer.startsWith("Bearer ")||bearer.length()>32768||bearer.substring(7).isBlank())
      throw new ApiException(401,"An Entra user access token is required");
    if(sessionId==null||!sessionId.matches("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
      throw new ApiException(403,"An exact active Workbench session is required");
    User identity=tokens.verify(bearer.substring(7),true);
    if(!"entra".equals(identity.provider()))throw new ApiException(403,"Entra user authentication is required");
    String actor=GatewayController.actor(identity);
    if(actor==null)throw new ApiException(403,"A stable verified identity is required");
    var session=sessions.read(sessionId);
    if(session==null||!sessions.valid(session,identity)||!sessionId.equals(Json.text(session.get("sessionId"))))
      throw new ApiException(403,"An exact active Workbench session is required");
    // Uses the owning database resolver on every call, not token/session role claims.
    var context=rbac.context(actor);
    if(!actor.equals(context.get("actor")))throw new ApiException(403,"Authoring identity mismatch");
    var roles=Json.array(context.get("roles"));
    return Json.map("domain",request.domain(),"actor",actor,"sessionId",sessionId,
        "editor",roles.contains(prefix+"-editor"),"publisher",roles.contains(prefix+"-publisher"));
  }
}
