package com.workbench.rbac;

import com.workbench.configuration.Database;
import com.workbench.gateway.GatewayController;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.TokenVerifier;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** Private, read-only workflow/case integration; never grants roles or accepts browser actors. */
@RestController
@RequestMapping("/api/rbac/internal/workflow")
public class WorkflowRbacController {
  final Database db;
  final Env env;
  final TokenVerifier tokens;
  private final ModuleRegistry modules;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  com.workbench.security.Sessions sessions;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  com.workbench.security.ServiceTokens serviceTokens;
  public WorkflowRbacController(Database db, Env env, TokenVerifier tokens) {
    this(db, env, tokens, new ModuleRegistry(env));
  }
  @org.springframework.beans.factory.annotation.Autowired
  public WorkflowRbacController(Database db, Env env, TokenVerifier tokens, ModuleRegistry modules) {
    this.db=db; this.env=env; this.tokens=tokens;
    this.modules=modules;
  }
  @PostMapping
  public Object lookup(@RequestHeader(name="X-Workflow-Service-Key",required=false) String key,
      @RequestHeader(name="Authorization",required=false) String bearer, @RequestBody Map<String,Object> body) {
    String action=Json.text(body.get("action"));
    if("jwt".equals(env.get("SERVICE_AUTH_MODE","shared-key"))) {
      if(serviceTokens==null)throw new ApiException(503,"Service authentication unavailable");
      String permission=switch(action){case "identity"->"rbac.identity";case "context","task-roles"->"rbac.context";case "group","groups"->"rbac.groups";case "case-session"->"case-session.verify";default->throw ApiException.bad("Unknown workflow RBAC operation");};
      serviceTokens.requireRequest(permission);
    } else requireKey(key);
    if(action.equals("case-session")) {
      String sessionId=uuid(Json.text(body.get("sessionId"))),actor=Json.text(body.get("actor"));
      if(!actor.matches("entra-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
          ||!actor.substring(6,42).equalsIgnoreCase(env.get("ENTRA_TENANT_ID")))throw ApiException.bad("Invalid case session owner");
      if(sessions==null)throw new ApiException(503,"Session verification unavailable");
      var record=sessions.read(sessionId);
      var user=new com.workbench.security.User("entra",actor.substring(43),"","",List.of(),Map.of(),actor.substring(43));
      boolean valid=sessions.valid(record,user);
      return Json.map("sessionId",sessionId,"valid",valid,"absoluteExpiresAt",valid?record.get("absoluteExpiresAt"):0);
    }
    if (action.equals("identity")) {
      if(bearer==null || !bearer.startsWith("Bearer ")) throw new ApiException(401,"Entra user token required");
      var identity=tokens.verify(bearer.substring(7),true);
      String actor=GatewayController.actor(identity);
      if(!"entra".equals(identity.provider()) || actor==null) throw new ApiException(403,"Entra identity required");
      return context(actor);
    }
    if(action.equals("context")) return context(Json.text(body.get("actor")));
    String tenant=env.get("ENTRA_TENANT_ID");
    uuid(tenant);
    if(action.equals("task-roles")) {
      return db.query("entra_access","""
        SELECT r.code,r.display_name AS label
        FROM rbac.roles r JOIN rbac.sync_state s ON s.tenant_id=r.tenant_id
        WHERE r.tenant_id=$1::uuid AND s.is_active AND r.is_active AND r.workflow_task_role
        ORDER BY r.code
        """,tenant);
    }
    if(action.equals("groups")) {
      String search=Json.text(body.get("search")).trim();
      int page=Json.integer(body.get("page"),0), size=Json.integer(body.get("size"),50);
      if(search.length()>120 || page<0 || page>100000 || size<1 || size>100) throw ApiException.bad("Invalid group search");
      return db.query("entra_access","""
        SELECT g.id,g.display_name AS name,voters."memberCount"
        FROM rbac.groups g JOIN rbac.sync_state s ON s.tenant_id=g.tenant_id
        CROSS JOIN LATERAL (
          SELECT count(*) AS "memberCount" FROM rbac.memberships m
          JOIN rbac.users u ON u.tenant_id=m.tenant_id AND u.id=m.user_id
          WHERE m.tenant_id=g.tenant_id AND m.group_id=g.id
            AND u.account_enabled AND NOT u.is_suspended AND u.directory_deleted_at IS NULL
        ) voters
        WHERE g.tenant_id=$1::uuid AND s.is_active AND g.source='LOCAL' AND g.is_active AND g.directory_deleted_at IS NULL
          AND voters."memberCount">0
          AND strpos(lower(g.display_name),lower($2))>0
        ORDER BY lower(g.display_name),g.id LIMIT $3 OFFSET $4
        """,tenant,search,size,(long)page*size);
    }
    if(action.equals("group")) {
      String id=uuid(Json.text(body.get("groupId")));
      var groups=db.query("entra_access","SELECT g.id,g.display_name AS name FROM rbac.groups g JOIN rbac.sync_state s ON s.tenant_id=g.tenant_id WHERE g.tenant_id=$1::uuid AND g.id=$2::uuid AND s.is_active AND g.is_active AND g.directory_deleted_at IS NULL",tenant,id);
      if(groups.isEmpty()) throw new ApiException(404,"RBAC group unavailable");
      var members=db.query("entra_access","""
        SELECT 'entra-'||u.tenant_id::text||'-'||u.entra_object_id::text AS id,u.display_name AS name
        FROM rbac.memberships m JOIN rbac.users u ON u.tenant_id=m.tenant_id AND u.id=m.user_id
        CROSS JOIN LATERAL rbac.resolve_user_access(u.tenant_id,u.entra_object_id) e
        WHERE m.tenant_id=$1::uuid AND m.group_id=$2::uuid AND e.access_enabled
        ORDER BY u.entra_object_id LIMIT 102
        """,tenant,id);
      if(members.size()>100) throw new ApiException(409,"Approval groups support at most 100 eligible members");
      return Json.map("id",id,"name",groups.getFirst().get("name"),"members",members);
    }
    throw ApiException.bad("Unknown workflow RBAC operation");
  }
  public Map<String,Object> context(String actor) {
    if(actor==null || !actor.matches("entra-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))
      throw ApiException.bad("Invalid Entra identity");
    String tenant=actor.substring(6,42),oid=actor.substring(43);
    if(!tenant.equalsIgnoreCase(env.get("ENTRA_TENANT_ID"))) throw new ApiException(403,"Tenant not permitted");
    // Read grants in the same snapshot as the roles, including during an owner migration rollout.
    var access=db.query("entra_access","""
      SELECT e.access_enabled,to_json(e.role_codes) AS roles,
        to_jsonb(s)->'request_type_access_rules' AS request_type_access_rules
      FROM rbac.resolve_user_access($1::uuid,$2::uuid) e
      LEFT JOIN rbac.sync_state s ON s.tenant_id=$1::uuid
      """,tenant,oid).getFirst();
    if(!Boolean.TRUE.equals(access.get("access_enabled"))) throw new ApiException(403,"Workbench access is disabled or directory data needs refreshing");
    var groups=db.query("entra_access","""
      SELECT g.id,g.entra_object_id FROM rbac.memberships m JOIN rbac.groups g ON g.tenant_id=m.tenant_id AND g.id=m.group_id
      JOIN rbac.users u ON u.tenant_id=m.tenant_id AND u.id=m.user_id
      WHERE u.tenant_id=$1::uuid AND u.entra_object_id=$2::uuid AND g.is_active AND g.directory_deleted_at IS NULL
      """,tenant,oid);
    var roles = Json.array(access.get("roles"));
    var grants = RequestTypeAccessService.effectiveGrants(access.get("request_type_access_rules"), roles);
    if (!grants.isEmpty()) {
      var user = new User("entra", oid, null, null, roles.stream().map(Json::text).toList(), Map.of("tid", tenant), oid);
      if (!modules.allows(user, Set.of("cases"))) grants = Map.of();
    }
    return Json.map("actor",actor,"roles",access.get("roles"),"groups",groups,"requestTypes",grants);
  }
  void requireKey(String supplied) {
    try {
      String expected=Files.readString(Path.of(env.get("EXECUTION_RECOVERY_GATEWAY_KEY_FILE"))).trim();
      if(expected.length()<32) throw new IllegalArgumentException();
      if(supplied==null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
        throw new ApiException(403,"Workflow service credential required");
    } catch(ApiException failure) {throw failure;}
    catch(Exception failure) {throw new ApiException(503,"Workflow RBAC integration is not configured");}
  }
  static String uuid(String value) {
    try {if(!UUID.fromString(value).toString().equalsIgnoreCase(value))throw new IllegalArgumentException();return value;}
    catch(Exception invalid) {throw ApiException.bad("Invalid identifier");}
  }
}
