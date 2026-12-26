package com.workbench.rbac;

import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ModuleAccessService {
  private final RbacService rbac;
  private final ModuleRegistry registry;
  public ModuleAccessService(RbacService rbac,ModuleRegistry registry){this.rbac=rbac;this.registry=registry;}

  static String version(Map<String,Object> module,Map<String,Object> rules) {
    return Json.sha256(Json.encode(Json.map("defaults",ModuleAccessStore.defaults(module),"override",rules.get(Json.text(module.get("key"))))));
  }
  public Object list(User user) {
    return rbac.read(user,s->{
      var actor=rbac.authorize(s,user);var rules=ModuleAccessStore.read(s,actor.tenant());
      var items=new ArrayList<Map<String,Object>>();
      for(var module:registry.all()) {
        String key=Json.text(module.get("key"));var override=Json.object(rules.get(key));
        items.add(Json.map("key",key,"label",module.get("label"),"group",module.get("group"),"path",module.get("path"),
          "type",module.get("type"),"defaultRoles",ModuleAccessStore.defaults(module),"roles",ModuleAccessStore.roles(module,rules),
          "customized",!ModuleAccessStore.protectedModule(key)&&rules.containsKey(key),"protected",ModuleAccessStore.protectedModule(key),
          "editable",actor.superadmin()&&!ModuleAccessStore.protectedModule(key),"updatedAt",override.get("updatedAt"),"version",version(module,rules)));
      }
      return Json.map("items",items,"roles",s.query("SELECT code,display_name,is_active FROM rbac.roles WHERE tenant_id=$1::uuid ORDER BY code",actor.tenant()),
        "canManage",actor.superadmin());
    });
  }
  public Object update(User user,String requestId,String key,Map<String,Object> body) {
    return rbac.write(user,requestId,body,(s,actor)->{
      if(!actor.superadmin())throw new ApiException(403,"Only superadmin can change module access");
      var module=registry.all().stream().filter(m->key.equals(m.get("key"))).findFirst().orElseThrow(()->new ApiException(404,"Module not found"));
      if(key.equals("access"))throw new ApiException(409,"Access Rights is protected so administrators can maintain access");
      if(ModuleAccessStore.protectedModule(key))throw new ApiException(409,"Daily Processing is restricted to administrators");
      var rules=new LinkedHashMap<>(ModuleAccessStore.read(s,actor.tenant()));
      if(!version(module,rules).equals(RbacService.text(body,"version",64,true)))throw new ApiException(409,"Module access changed. Refresh before saving");
      if(RbacService.flag(body,"reset"))rules.remove(key);
      else {
        if(!(body.get("roles") instanceof List<?> values)||values.size()>100||values.stream().anyMatch(r->!(r instanceof String)))
          throw new ApiException(400,"Choose at most 100 role codes");
        var selected=values.stream().map(Json::text).distinct().sorted().toList();
        if(selected.contains("*")&&selected.size()!=1)throw new ApiException(400,"All signed-in users cannot be combined with individual roles");
        var active=s.query("SELECT code FROM rbac.roles WHERE tenant_id=$1::uuid AND is_active",actor.tenant()).stream().map(r->Json.text(r.get("code"))).toList();
        var current=ModuleAccessStore.roles(module,rules);
        var catalogue=s.query("SELECT code FROM rbac.roles WHERE tenant_id=$1::uuid",actor.tenant()).stream().map(r->Json.text(r.get("code"))).toList();
        for(String code:selected)if(!code.equals("*")&&(!catalogue.contains(code)||!active.contains(code)&&!current.contains(code)))
          throw new ApiException(400,"Choose active roles from this tenant's role catalogue");
        rules.put(key,Json.map("roles",selected,"revision",UUID.randomUUID().toString(),"updatedAt",OffsetDateTime.now(ZoneId.of("Asia/Singapore")).toString()));
      }
      RbacService.changed(s.update("UPDATE rbac.sync_state SET module_access_rules=$2::jsonb WHERE tenant_id=$1::uuid",actor.tenant(),Json.encode(rules)));
      return Json.map("saved",true);
    });
  }
}
