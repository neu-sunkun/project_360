package com.workbench.entra;

import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
public class DirectoryController {
  private final Settings settings;private final GraphClient graph;private final JdbcTemplate db;private final DirectoryWorker worker;
  private final Map<String,Map<String,Object>> cache=new LinkedHashMap<>();
  public DirectoryController(Settings settings,GraphClient graph,JdbcTemplate db,DirectoryWorker worker){this.settings=settings;this.graph=graph;this.db=db;this.worker=worker;}
  void allow(String app){if(!settings.app(app).directoryRead()||!settings.app(app).tenantId().equalsIgnoreCase(graph.tenant()))throw new Settings.Failure(403,"DIRECTORY_ACCESS_NOT_GRANTED");}
  @GetMapping("/internal/sync-status/{app}") public Object status(@PathVariable String app) {
    allow(app);
    return db.queryForMap("SELECT last_run_status,last_run_started_at,last_run_finished_at,last_successful_sync_at,last_error_code,last_subscription_error_code,directory_version,sync_failures,next_sync_at FROM rbac.sync_state WHERE tenant_id=?::uuid",graph.tenant());
  }
  @PostMapping("/internal/sync-request/{app}") public Object request(@PathVariable String app) {
    allow(app);db.update("UPDATE rbac.sync_state SET sync_requested_version=sync_requested_version+1 WHERE tenant_id=?::uuid",graph.tenant());return Map.of("queued",true);
  }
  @GetMapping("/internal/groups/{app}") public Object groups(@PathVariable String app) {
    allow(app);return cached("groups",()->envelope(graph.pages("https://graph.microsoft.com/v1.0/groups?$select="+GraphClient.GROUP_FIELDS+"&$top=999","groups",false).rows()));
  }
  @GetMapping("/internal/group-users/{app}") public Object members(@PathVariable String app,@RequestParam String groupId) {
    allow(app);String id=UUID.fromString(groupId).toString();
    return cached("group:"+id,()-> {
      var users=graph.pages("https://graph.microsoft.com/v1.0/groups/"+id+"/members/microsoft.graph.user?$select="+GraphClient.USER_FIELDS+"&$top=999&$count=true","groups",false).rows();
      var nested=graph.pages("https://graph.microsoft.com/v1.0/groups/"+id+"/members/microsoft.graph.group?$select="+GraphClient.GROUP_FIELDS+"&$top=999&$count=true","groups",false).rows();
      var result=envelope(users);result.put("group",graph.request("GET","https://graph.microsoft.com/v1.0/groups/"+id+"?$select="+GraphClient.GROUP_FIELDS,null));
      result.put("groups",nested);result.put("groupCount",nested.size());result.put("membership","direct");
      result.put("limitedProfileCount",users.stream().filter(user->user.get("displayName")==null&&user.get("mail")==null&&user.get("userPrincipalName")==null).count());return result;
    });
  }
  @GetMapping("/internal/graph-status/{app}") public Object graphStatus(@PathVariable String app){allow(app);return Map.of("enabled",true,"configured",true,"tenantId",graph.tenant(),"authentication","client_credentials","permissionVerified",false);}
  private LinkedHashMap<String,Object> envelope(List<Map<String,Object>> rows) {
    var result=new LinkedHashMap<String,Object>();var now=java.time.Instant.now();result.put("items",rows);result.put("total",rows.size());
    result.put("tenantId",graph.tenant());result.put("source","microsoft-graph");result.put("fetchedAt",now.toString());
    result.put("cacheExpiresAt",now.plusSeconds(300).toString());result.put("cached",false);return result;
  }
  private synchronized Map<String,Object> cached(String key,java.util.function.Supplier<Map<String,Object>> loader) {
    var value=cache.get(key);
    if(value!=null&&java.time.Instant.parse(String.valueOf(value.get("cacheExpiresAt"))).isAfter(java.time.Instant.now())){var result=new LinkedHashMap<>(value);result.put("cached",true);return result;}
    value=loader.get();cache.put(key,value);while(cache.size()>32)cache.remove(cache.keySet().iterator().next());return value;
  }
  @PostMapping("/webhooks/graph/{tenant}")
  public ResponseEntity<?> notification(@PathVariable String tenant,@RequestParam(required=false) String validationToken,@RequestBody(required=false) String raw)throws Exception {
    if(!settings.flag("ENTRA_WEBHOOK_ENABLED")||!graph.tenant().equalsIgnoreCase(tenant))return ResponseEntity.notFound().build();
    if(validationToken!=null) {
      if(validationToken.length()>1000)return ResponseEntity.badRequest().build();
      return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(validationToken);
    }
    if(raw==null||raw.length()>1_000_000)return ResponseEntity.badRequest().build();
    Map<String,Object> body;try{body=GraphClient.JSON.readValue(raw,Map.class);}catch(Exception invalid){return ResponseEntity.badRequest().build();}
    if(!(body.get("value") instanceof List<?> values)||values.isEmpty()||values.size()>1000)return ResponseEntity.badRequest().build();
    var state=db.queryForMap("SELECT graph_subscriptions FROM rbac.sync_state WHERE tenant_id=?::uuid",tenant);
    Map<String,Map<String,Object>> registered=GraphClient.JSON.readValue(String.valueOf(state.get("graph_subscriptions")),Map.class);
    Set<String> ids=new HashSet<>();for(var value:registered.values())ids.add(String.valueOf(value.get("id")));
    byte[] expected=Settings.secret(settings.get("ENTRA_WEBHOOK_CLIENT_STATE_FILE","")).getBytes(StandardCharsets.UTF_8);
    boolean renew=false;
    for(Object value:values) {
      if(!(value instanceof Map<?,?> item)||!tenant.equalsIgnoreCase(String.valueOf(item.get("tenantId")))
          ||!ids.contains(String.valueOf(item.get("subscriptionId")))
          ||!MessageDigest.isEqual(expected,String.valueOf(item.get("clientState")).getBytes(StandardCharsets.UTF_8)))return ResponseEntity.status(403).build();
      renew|=item.containsKey("lifecycleEvent");
    }
    // Durable acknowledgement: commit a pending generation before returning 202. No raw notification/profile storage.
    db.update("UPDATE rbac.sync_state SET sync_requested_version=sync_requested_version+1 WHERE tenant_id=?::uuid",tenant);
    if(renew)worker.renewSoon();
    return ResponseEntity.accepted().build();
  }
  @ExceptionHandler(Settings.Failure.class) public ResponseEntity<?> failure(Settings.Failure failure){return ResponseEntity.status(failure.status).body(Map.of("error",failure.code));}
}
