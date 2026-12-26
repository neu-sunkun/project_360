package com.workbench.rbac;

import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Component;

/** Tenant policy shared by navigation and existing module-aware server consumers. */
@Component
public class ModuleAccessStore {
  private final Database db;
  private final Env env;
  private final RbacAccessCache cache;
  public ModuleAccessStore(Database db,Env env,RbacAccessCache cache){this.db=db;this.env=env;this.cache=cache;}

  public Map<String,Object> forUser(User user) {
    if(!"entra".equals(user.provider()) || env.get("ENTRA_ACCESS_DATABASE_URL").isBlank())return Map.of();
    String tenant=RbacService.uuid(user.claims().get("tid"));
    return cache.get("module-access:"+tenant,()-> {
      try {
        var rows=db.query("entra_access","SELECT module_access_rules FROM rbac.sync_state WHERE tenant_id=$1::uuid AND is_active",tenant);
        if(rows.size()!=1)throw new ApiException(503,"Module access policy is unavailable");
        return new RbacAccessCache.Loaded<>(rules(rows.getFirst().get("module_access_rules")),300_000);
      }catch(Database.DatabaseFailure failure){throw new ApiException(503,"Module access policy is unavailable. Check its database migration");}
    });
  }
  static Map<String,Object> rules(Object value) {
    if(!(value instanceof Map<?,?>))throw new ApiException(503,"Module access policy is invalid");
    var rules=Json.object(value);
    for(Object entry:rules.values()) {
      if(!(entry instanceof Map<?,?>) || !(Json.object(entry).get("roles") instanceof List<?> roles)
          || roles.stream().anyMatch(r->!(r instanceof String s)||!s.matches("\\*|[a-z][a-z0-9_.:-]{0,99}"))
          || roles.contains("*")&&roles.size()!=1)throw new ApiException(503,"Module access policy is invalid");
    }
    return rules;
  }
  static Map<String,Object> read(Database.Session s,String tenant) {
    return rules(RbacService.require(s.query("SELECT module_access_rules FROM rbac.sync_state WHERE tenant_id=$1::uuid",tenant)).get("module_access_rules"));
  }
  public static List<String> roles(Map<String,Object> module,Map<String,Object> overrides) {
    if(protectedModule(Json.text(module.get("key"))))return List.of("admin","superadmin");
    Object override=overrides.get(Json.text(module.get("key")));
    return override==null?defaults(module):Json.array(Json.object(override).get("roles")).stream().map(Json::text).toList();
  }
  public static List<String> defaults(Map<String,Object> module) {
    return module.containsKey("roles")?Json.array(module.get("roles")).stream().map(Json::text).toList():List.of("*");
  }
  public static boolean protectedModule(String key) {
    return Set.of("access", "daily-processing").contains(key);
  }
}
