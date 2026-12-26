package com.workbench.rbac;

import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class RequestTypeAccessService {
  private static final Pattern TYPE_CODE = Pattern.compile("[A-Z0-9_]{2,40}");
  private final RbacService rbac;

  public RequestTypeAccessService(RbacService rbac) {
    this.rbac = rbac;
  }

  public Object list(User user) {
    return rbac.read(user, session -> {
      var actor = rbac.authorize(session, user);
      var policy = policy(session, actor.tenant());
      var rules = Json.object(policy.get("request_type_access_rules"));
      String policyHash = Json.hash(policy);
      var roles = session.query("SELECT code,display_name,is_active FROM rbac.roles WHERE tenant_id=$1::uuid ORDER BY code", actor.tenant());
      var items = new ArrayList<Map<String,Object>>();
      for (var role : roles) {
        Object rule = rules.get(role.get("code"));
        var entry = Json.object(rule);
        var item = new LinkedHashMap<>(role);
        item.put("grants", Json.object(entry.get("grants")));
        item.put("updatedAt", entry.get("updatedAt"));
        item.put("version", version(Json.text(role.get("code")), rule, policyHash));
        items.add(item);
      }
      return Json.map("roles", items, "canManage", actor.superadmin());
    });
  }

  public Object update(User user, String requestId, String roleCode, Map<String,Object> body) {
    return rbac.write(user, requestId, body, (session, actor) -> {
      if (!actor.superadmin()) throw new ApiException(403, "Only superadmin can change request type access");
      if (session.query("SELECT 1 FROM rbac.roles WHERE tenant_id=$1::uuid AND code=$2", actor.tenant(), roleCode).isEmpty())
        throw new ApiException(404, "Role not found");
      var policy = policy(session, actor.tenant());
      var rules = new LinkedHashMap<>(Json.object(policy.get("request_type_access_rules")));
      if (!version(roleCode, rules.get(roleCode), Json.hash(policy)).equals(RbacService.text(body, "version", 64, true)))
        throw new ApiException(409, "Request type access changed. Refresh before saving");
      var grants = checkedGrants(body.get("grants"));
      if (grants.isEmpty()) rules.remove(roleCode);
      else rules.put(roleCode, Json.map("grants", grants, "revision", UUID.randomUUID().toString(),
          "updatedAt", OffsetDateTime.now(ZoneId.of("Asia/Singapore")).toString()));
      RbacService.changed(session.update("UPDATE rbac.sync_state SET request_type_access_rules=$2::jsonb WHERE tenant_id=$1::uuid",
          actor.tenant(), Json.encode(rules)));
      return Json.map("saved", true);
    });
  }

  static Map<String,String> effectiveGrants(Object storedRules, List<Object> roleCodes) {
    var rules = Json.object(storedRules);
    var grants = new TreeMap<String,String>();
    for (Object code : roleCodes) {
      var roleGrants = Json.object(Json.object(rules.get(code)).get("grants"));
      roleGrants.forEach((type, level) -> {
        if (validGrant(type, level)) {
          if ("WRITE".equals(level)) grants.put(type, "WRITE");
          else grants.putIfAbsent(type, "READ");
        }
      });
    }
    return grants;
  }

  private static Map<String,Object> checkedGrants(Object value) {
    if (!(value instanceof Map<?,?> grants) || grants.size() > 100)
      throw ApiException.bad("Supply an object with at most 100 request type grants");
    if (grants.entrySet().stream().anyMatch(entry -> !validGrant(entry.getKey(), entry.getValue())))
      throw ApiException.bad("Supply valid request type codes and READ or WRITE grants");
    return Json.object(grants);
  }

  private static boolean validGrant(Object type, Object level) {
    return type instanceof String code && TYPE_CODE.matcher(code).matches()
        && ("READ".equals(level) || "WRITE".equals(level));
  }

  private static String version(String roleCode, Object rule, String policyHash) {
    // The policy can return to the same JSON after clearing a grant. Its audit event cannot.
    return Json.hash(rule == null ? Json.map("role", roleCode, "policy", policyHash) : rule);
  }

  private static Map<String,Object> policy(Database.Session session, String tenant) {
    return RbacService.require(session.query(
        """
        SELECT s.request_type_access_rules, (
          SELECT max(a.id) FROM rbac.access_audit_events a
          WHERE a.tenant_id=s.tenant_id AND a.table_name='sync_state' AND a.operation='UPDATE'
            AND (a.before_data->'request_type_access_rules') IS DISTINCT FROM (a.after_data->'request_type_access_rules')
        ) AS request_type_access_revision
        FROM rbac.sync_state s WHERE s.tenant_id=$1::uuid
        """, tenant));
  }
}
