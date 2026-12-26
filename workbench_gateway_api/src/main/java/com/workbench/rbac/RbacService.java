package com.workbench.rbac;

import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

/** Resolves Workbench application roles and maintains tenant-scoped access policy. */
@Service
public class RbacService {
  private static final Logger LOG = LoggerFactory.getLogger(RbacService.class);
  private static final int PUBLISHER_CAP = 500;
  private final Database db;
  private final Env env;
  private final RbacAccessCache cache;
  static final Set<String> PRIVILEGED = Set.of("admin", "superadmin");
  private static final String UUID_PATTERN = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
  private static final Pattern WORKFLOW_ACTOR =
      Pattern.compile("entra-(" + UUID_PATTERN + ")-(" + UUID_PATTERN + ")", Pattern.CASE_INSENSITIVE);
  public RbacService(Database db, Env env) { this(db,env,null); }
  @Autowired
  public RbacService(Database db, Env env, RbacAccessCache cache) { this.db=db; this.env=env; this.cache=cache; }
  public boolean configured() { return !env.get("ENTRA_ACCESS_DATABASE_URL").isBlank(); }
  public record Actor(User user, String tenant, boolean superadmin, boolean bootstrap) {}

  public List<String> publisherRecipients(String role, List<String> excludedActors) {
    String tenant = env.get("ENTRA_TENANT_ID").toLowerCase(Locale.ROOT);
    if (!configured() || !tenant.matches(UUID_PATTERN))
      throw new ApiException(503, "Publisher RBAC is not configured");
    List<String> excludedOids = new ArrayList<>();
    for (String actor : excludedActors) {
      var match = WORKFLOW_ACTOR.matcher(actor);
      if (match.matches() && tenant.equalsIgnoreCase(match.group(1)))
        excludedOids.add(match.group(2).toLowerCase(Locale.ROOT));
    }
    List<Map<String, Object>> rows;
    try {
      rows = db.query("entra_access", """
          WITH candidates AS (
            SELECT DISTINCT coalesce(a.user_id,m.user_id) AS user_id
            FROM rbac.roles r
            JOIN rbac.role_assignments a ON a.tenant_id=r.tenant_id AND a.role_id=r.id
            LEFT JOIN rbac.memberships m ON m.tenant_id=a.tenant_id AND m.group_id=a.group_id
            WHERE r.tenant_id=$1::uuid AND r.code=$2 AND r.is_active AND a.effect='GRANT'
              AND a.valid_from<=statement_timestamp() AND (a.expires_at IS NULL OR a.expires_at>statement_timestamp())
          )
          SELECT 'entra:'||u.entra_object_id::text AS recipient_key
          FROM candidates c JOIN rbac.users u ON u.tenant_id=$1::uuid AND u.id=c.user_id
          CROSS JOIN LATERAL rbac.resolve_user_access(u.tenant_id,u.entra_object_id) e
          WHERE e.access_enabled AND $2=ANY(e.role_codes) AND u.entra_object_id<>ALL($3::uuid[])
          ORDER BY u.entra_object_id LIMIT $4
          """, tenant, role, excludedOids, PUBLISHER_CAP + 1);
    } catch (Database.DatabaseFailure unavailable) {
      throw new ApiException(503, "RBAC data is temporarily unavailable");
    }
    var recipients = rows.stream().map(row -> Json.text(row.get("recipient_key"))).toList();
    if (recipients.size() <= PUBLISHER_CAP) return recipients;
    LOG.warn("Publication alert recipient limit reached: kind={}, eligibleAtLeast={}, selected={}",
        "workflow-publisher".equals(role) ? "WORKFLOW" : "DECISION", recipients.size(), PUBLISHER_CAP);
    return recipients.subList(0, PUBLISHER_CAP);
  }

  public User applicationUser(User identity) {
    if (!"entra".equals(identity.provider())) throw new ApiException(403,"Entra authentication is required for Workbench RBAC");
    if (!configured()) throw new ApiException(503,"RBAC database is not configured");
    String tenant=uuid(identity.claims().get("tid")),oid=uuid(identity.oid());
    Access access=cache==null?loadAccess(tenant,oid).value():cache.get("access:"+tenant+":"+oid,()->loadAccess(tenant,oid));
    if (!access.enabled())
      throw new ApiException(403,"Workbench access is disabled or directory data needs refreshing");
    return new User(identity.provider(),identity.oid(),identity.name(),identity.username(),access.roles(),identity.claims(),identity.sessionKey());
  }
  private record Access(boolean enabled,List<String> roles) {}
  private RbacAccessCache.Loaded<Access> loadAccess(String tenant,String oid) {
    var row=translate(()->db.query("entra_access","""
      WITH subject AS (
        SELECT id FROM rbac.users WHERE tenant_id=$1::uuid AND entra_object_id=$2::uuid
      ), assignments AS MATERIALIZED (
        SELECT valid_from,expires_at FROM rbac.role_assignments
        WHERE tenant_id=$1::uuid AND (user_id IN (SELECT id FROM subject)
          OR group_id IN (SELECT group_id FROM rbac.memberships WHERE tenant_id=$1::uuid AND user_id IN (SELECT id FROM subject)))
      ), boundaries AS (
        SELECT valid_from AS at FROM assignments UNION ALL SELECT expires_at FROM assignments
        UNION ALL SELECT last_successful_sync_at+max_directory_age FROM rbac.sync_state
          WHERE tenant_id=$1::uuid AND enforce_directory_freshness
        UNION ALL SELECT last_successful_sync_at FROM rbac.sync_state
          WHERE tenant_id=$1::uuid AND enforce_directory_freshness
      )
      SELECT access_enabled,to_json(role_codes) AS roles,
        greatest(0,least(300000,COALESCE((SELECT floor(extract(epoch FROM (min(at)-statement_timestamp()))*1000)-25
          FROM boundaries WHERE at>statement_timestamp()),300000)))::bigint AS cache_for_ms
      FROM rbac.resolve_user_access($1::uuid,$2::uuid)
      """,tenant,oid)).getFirst();
    boolean enabled=Boolean.TRUE.equals(row.get("access_enabled"));
    var access=new Access(enabled,Json.array(row.get("roles")).stream().map(Json::text).toList());
    return new RbacAccessCache.Loaded<>(access,enabled?((Number)row.get("cache_for_ms")).longValue():0);
  }
  public Object roleCatalogue(User user) {
    String tenant=uuid(user.claims().get("tid"));
    java.util.function.Supplier<RbacAccessCache.Loaded<List<Map<String,Object>>>> load=()->new RbacAccessCache.Loaded<>(
      translate(()->db.query("entra_access","SELECT code AS key,display_name AS label FROM rbac.roles WHERE tenant_id=$1::uuid AND is_active ORDER BY code",tenant)).stream().map(Map::copyOf).toList(),300_000);
    return cache==null?load.get().value():cache.get("catalogue:"+tenant,load);
  }

  static String uuid(Object value) {
    String text=Json.text(value);
    if (!text.matches("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
      throw new ApiException(400,"A valid identifier is required");
    return text.toLowerCase(Locale.ROOT);
  }
  static String text(Map<String,Object> body,String key,int max,boolean required) {
    Object value=body.get(key);
    if (value!=null && !(value instanceof String)) throw new ApiException(400,"Invalid "+key);
    String result=Json.text(value).trim();
    if ((required && result.isEmpty()) || result.length()>max || result.indexOf('\0')>=0)
      throw new ApiException(400,"Invalid "+key);
    return result;
  }
  static boolean flag(Map<String,Object> body,String key) {
    if (!(body.get(key) instanceof Boolean b)) throw new ApiException(400,"Invalid "+key);
    return b;
  }
  static boolean workflowTaskRole(Map<String,Object> body,String code,boolean current) {
    boolean enabled=body.containsKey("workflowTaskRole")?flag(body,"workflowTaskRole"):current;
    if(enabled && PRIVILEGED.contains(code))
      throw ApiException.bad("Administrative roles cannot be workflow task roles");
    return enabled;
  }
  static String auditNote(Map<String,Object> body) {
    // Accept older field names, but never accept an empty note from any client.
    Object value=body.get(body.containsKey("auditNote")?"auditNote":body.containsKey("remarks")?"remarks":"reason");
    if (!(value instanceof String note) || note.trim().isEmpty() || note.trim().length()>500 || note.indexOf('\0')>=0)
      throw new ApiException(400,"Audit Note is required and must contain 1 to 500 characters");
    return note.trim();
  }
  static List<String> identifiers(Map<String,Object> body,String plural,String singular) {
    if (!body.containsKey(plural)) return List.of(uuid(body.get(singular)));
    if (!(body.get(plural) instanceof List<?> values) || values.isEmpty() || values.size()>100)
      throw new ApiException(400,"Choose between 1 and 100 records per field");
    return new ArrayList<>(new LinkedHashSet<>(values.stream().map(RbacService::uuid).toList()));
  }
  static String version(Map<String,Object> body) {
    String value=text(body,"version",80,true);
    try { OffsetDateTime.parse(value); } catch(Exception e) { throw new ApiException(400,"A valid record version is required"); }
    return value;
  }
  static String expiry(Map<String,Object> body) {
    String value=text(body,"expiresAt",80,false);
    if (value.isEmpty()) return null;
    try {
      if (!OffsetDateTime.parse(value).toInstant().isAfter(Instant.now())) throw new IllegalArgumentException();
    } catch(Exception e) { throw new ApiException(400,"Expiry must be a future date with a timezone"); }
    return value;
  }
  Actor authorize(Database.Session s,User user) {
    if (!"entra".equals(user.provider())) throw new ApiException(403,"Entra authentication is required");
    String tenant=uuid(user.claims().get("tid"));
    String oid=uuid(user.oid());
    var identities=s.query("SELECT u.account_enabled,u.is_suspended,u.directory_deleted_at,s.is_active AS tenant_active FROM rbac.users u JOIN rbac.sync_state s ON s.tenant_id=u.tenant_id WHERE u.tenant_id=$1::uuid AND u.entra_object_id=$2::uuid",tenant,oid);
    if (identities.isEmpty() || !Boolean.TRUE.equals(identities.getFirst().get("account_enabled"))
        || !Boolean.TRUE.equals(identities.getFirst().get("tenant_active"))
        || Boolean.TRUE.equals(identities.getFirst().get("is_suspended")) || identities.getFirst().get("directory_deleted_at")!=null)
      throw new ApiException(403,"This account cannot administer access");
    var effective=s.query("SELECT access_enabled,to_json(role_codes) AS roles FROM rbac.resolve_user_access($1::uuid,$2::uuid)",tenant,oid).getFirst();
    var roles=Json.array(effective.get("roles"));
    boolean enabled=Boolean.TRUE.equals(effective.get("access_enabled"));
    boolean root=enabled && roles.contains("superadmin");
    boolean admin=enabled && roles.contains("admin");
    if (!root && !admin) throw new ApiException(403,"An RBAC administrator is required");
    return new Actor(user,tenant,root,false);
  }
  public List<String> managementRoles(User user) {
    if (!configured() || !"entra".equals(user.provider())) return List.of();
    try { return read(user,s->{ var a=authorize(s,user); return a.superadmin()?List.of("superadmin"):List.of("admin"); }); }
    catch (Exception unavailable) { return List.of(); }
  }
  <T> T read(User user,Function<Database.Session,T> work) {
    if (!configured()) throw new ApiException(503,"RBAC database is not configured");
    return translate(()->db.transaction("entra_access",true,s->{authorize(s,user);return work.apply(s);}));
  }
  interface Task<T> { T run(); }
  private <T> T translate(Task<T> task) {
    try { return task.run(); }
    catch(Database.DatabaseFailure error) {
      if ("23505".equals(error.code)) throw new ApiException(409,"A selected record or relationship already exists. No changes were saved");
      if (Set.of("23503","23514","22P02","22007").contains(Objects.toString(error.code,"")))
        throw new ApiException(400,"The requested relationship or value is invalid");
      if (Set.of("40001","40P01","55P03").contains(Objects.toString(error.code,"")))
        throw new ApiException(409,"Access changed concurrently. Refresh and try again");
      throw new ApiException(503,"RBAC data is temporarily unavailable");
    }
  }
  <T> T write(User user,String requestId,Map<String,Object> body,java.util.function.BiFunction<Database.Session,Actor,T> work) {
    if (!"entra".equals(user.provider())) throw new ApiException(403,"Entra authentication is required");
    String reason=auditNote(body);
    if (!configured()) throw new ApiException(503,"RBAC database is not configured");
    T committed=translate(()->db.transaction("entra_access",false,s->{
      String tenant=uuid(user.claims().get("tid"));
      s.query("SELECT pg_advisory_xact_lock(hashtextextended('rbac:policy:'||$1,0))",tenant);
      Actor a=authorize(s,user); // Re-evaluate inside the serialized mutation transaction.
      s.query("SELECT set_config('rbac.actor_object_id',$1,true),set_config('rbac.actor_kind','ENTRA_RBAC_ADMIN',true),set_config('rbac.request_id',$2,true),set_config('rbac.change_reason',$3,true)",uuid(user.oid()),requestId,reason);
      long before=superadminCount(s,tenant);
      T result=work.apply(s,a);
      if (before>0 && superadminCount(s,tenant)==0) throw new ApiException(409,"Keep at least one enabled superadmin before changing this access");
      s.update("UPDATE rbac.sync_state SET policy_version=policy_version+1 WHERE tenant_id=$1::uuid",tenant);
      return result;
    }));
    if(cache!=null) cache.invalidate();
    return committed;
  }
  long superadminCount(Database.Session s,String tenant) {
    return ((Number)s.query("SELECT count(*) AS n FROM rbac.users u WHERE u.tenant_id=$1::uuid AND EXISTS (SELECT 1 FROM rbac.role_assignments a JOIN rbac.roles r ON r.tenant_id=a.tenant_id AND r.id=a.role_id WHERE a.tenant_id=u.tenant_id AND r.code='superadmin' AND (a.user_id=u.id OR a.group_id IN (SELECT group_id FROM rbac.memberships WHERE tenant_id=u.tenant_id AND user_id=u.id))) AND EXISTS(SELECT 1 FROM rbac.resolve_user_access(u.tenant_id,u.entra_object_id) e WHERE e.access_enabled AND 'superadmin'=ANY(e.role_codes))",tenant).getFirst().get("n")).longValue();
  }
  void protectRole(Actor a,Map<String,Object> role) {
    if (!a.superadmin() && PRIVILEGED.contains(Json.text(role.get("code")))) throw new ApiException(403,"Only superadmin can change administrative roles");
  }
  void protectTarget(Database.Session s,Actor a,String kind,String id) {
    if (a.superadmin()) return;
    String condition=kind.equals("group")?"a.group_id=$2::uuid":"(a.user_id=$2::uuid OR a.group_id IN (SELECT group_id FROM rbac.memberships WHERE tenant_id=$1::uuid AND user_id=$2::uuid))";
    if (!s.query("SELECT 1 FROM rbac.role_assignments a JOIN rbac.roles r ON r.tenant_id=a.tenant_id AND r.id=a.role_id WHERE a.tenant_id=$1::uuid AND r.code IN ('admin','superadmin') AND "+condition+" LIMIT 1",a.tenant(),id).isEmpty())
      throw new ApiException(403,"Only superadmin can maintain privileged users or groups");
  }
  static Map<String,Object> require(List<Map<String,Object>> rows) {
    if (rows.isEmpty()) throw new ApiException(404,"Record not found");
    return rows.getFirst();
  }
  static void changed(int rows) { if(rows!=1) throw new ApiException(409,"This record changed. Refresh before saving"); }

  public Map<String, Object> directoryFreshness(User user) {
    return read(user, s -> {
      var actor = authorize(s, user);
      return require(s.query("""
          SELECT last_successful_sync_at AS "completedAt",
                 last_successful_sync_at BETWEEN now()-max_directory_age AND now() AS fresh
          FROM rbac.sync_state WHERE tenant_id=$1::uuid
          """, actor.tenant()));
    });
  }

  public Object dashboard(User user) { return read(user,s->{
    Actor a=authorize(s,user);
    var metrics=s.query("""
      SELECT
      (SELECT count(*) FROM rbac.users WHERE tenant_id=$1::uuid AND directory_deleted_at IS NULL) AS users,
      (SELECT count(*) FROM rbac.users WHERE tenant_id=$1::uuid AND account_enabled AND directory_deleted_at IS NULL) AS enabled_users,
      (SELECT count(*) FROM rbac.users WHERE tenant_id=$1::uuid AND NOT account_enabled AND directory_deleted_at IS NULL) AS disabled_users,
      (SELECT count(*) FROM rbac.users WHERE tenant_id=$1::uuid AND is_suspended) AS suspended_users,
      (SELECT count(*) FROM rbac.groups WHERE tenant_id=$1::uuid AND directory_deleted_at IS NULL) AS groups,
      (SELECT count(*) FROM rbac.groups WHERE tenant_id=$1::uuid AND source='LOCAL') AS local_groups,
      (SELECT count(*) FROM rbac.roles WHERE tenant_id=$1::uuid AND is_active) AS roles,
      (SELECT count(*) FROM rbac.memberships WHERE tenant_id=$1::uuid) AS memberships,
      (SELECT count(*) FROM rbac.role_assignments WHERE tenant_id=$1::uuid AND effect='GRANT' AND valid_from<=now() AND (expires_at IS NULL OR expires_at>now())) AS grants,
      (SELECT count(*) FROM rbac.role_assignments WHERE tenant_id=$1::uuid AND effect='DENY' AND valid_from<=now() AND (expires_at IS NULL OR expires_at>now())) AS denials
      """,a.tenant()).getFirst();
    var sync=require(s.query("SELECT tenant_id,display_name,is_active,last_run_status,last_run_started_at,last_run_finished_at,last_successful_sync_at,last_error_code,directory_version,policy_version,max_directory_age,enforce_directory_freshness,updated_at,last_successful_sync_at IS NOT NULL AND last_successful_sync_at<=now() AND last_successful_sync_at>=now()-max_directory_age AS is_fresh FROM rbac.sync_state WHERE tenant_id=$1::uuid",a.tenant()));
    return Json.map("metrics",metrics,"sync",sync,"capabilities",Json.map("manage",true,"managePrivileged",a.superadmin(),"bootstrap",a.bootstrap()),
      "roleDistribution",s.query("SELECT r.code,r.display_name,count(a.id) AS assignments FROM rbac.roles r LEFT JOIN rbac.role_assignments a ON a.tenant_id=r.tenant_id AND a.role_id=r.id AND a.effect='GRANT' WHERE r.tenant_id=$1::uuid GROUP BY r.id,r.code,r.display_name ORDER BY assignments DESC,r.code",a.tenant()),
      "recentChanges",s.query("SELECT id,occurred_at,actor_kind,table_name,operation,change_reason FROM rbac.access_audit_events WHERE tenant_id=$1::uuid ORDER BY id DESC LIMIT 6",a.tenant()));
  }); }

  public Object list(User user,String type,String query,int page,int size,String groupId,String userId,String source) {
    if (page<1 || page>100000 || size<1 || size>100 || query.length()>100) throw new ApiException(400,"Invalid page or search");
    return read(user,s->{
      Actor a=authorize(s,user);
      String base=switch(type) {
        case "users" -> "SELECT u.*,to_json(e.role_codes) AS effective_roles,e.access_enabled FROM rbac.users u CROSS JOIN LATERAL rbac.resolve_user_access(u.tenant_id,u.entra_object_id) e WHERE u.tenant_id=$1::uuid";
        case "groups" -> "SELECT g.*,(SELECT count(*) FROM rbac.memberships m WHERE m.tenant_id=g.tenant_id AND m.group_id=g.id) AS member_count,(SELECT count(*) FROM rbac.role_assignments a WHERE a.tenant_id=g.tenant_id AND a.group_id=g.id) AS role_count FROM rbac.groups g WHERE g.tenant_id=$1::uuid";
        case "roles" -> "SELECT r.*,(SELECT count(*) FROM rbac.role_assignments a WHERE a.tenant_id=r.tenant_id AND a.role_id=r.id) AS assignment_count FROM rbac.roles r WHERE r.tenant_id=$1::uuid";
        case "memberships" -> "SELECT m.*,g.display_name AS group_name,u.display_name AS user_name,u.user_principal_name FROM rbac.memberships m JOIN rbac.groups g ON g.tenant_id=m.tenant_id AND g.id=m.group_id JOIN rbac.users u ON u.tenant_id=m.tenant_id AND u.id=m.user_id WHERE m.tenant_id=$1::uuid";
        case "assignments" -> """
          SELECT a.*, r.code AS role_code, r.display_name AS role_name, r.is_active AS role_is_active,
                 COALESCE(g.display_name,u.display_name,u.user_principal_name,u.entra_object_id::text) AS target_name,
                 CASE WHEN a.user_id IS NULL THEN 'GROUP' ELSE 'USER' END AS target_type
          FROM rbac.role_assignments a
          JOIN rbac.roles r ON r.tenant_id=a.tenant_id AND r.id=a.role_id
          LEFT JOIN rbac.groups g ON g.tenant_id=a.tenant_id AND g.id=a.group_id
          LEFT JOIN rbac.users u ON u.tenant_id=a.tenant_id AND u.id=a.user_id
          WHERE a.tenant_id=$1::uuid
          """;
        case "audit" -> "SELECT id,occurred_at,actor_object_id,actor_kind,table_name,operation,change_reason,before_data,after_data FROM rbac.access_audit_events WHERE tenant_id=$1::uuid";
        default -> throw new ApiException(404,"Unknown RBAC resource");
      };
      // Search selected human-facing fields, not unbounded raw JSON/PII snapshots.
      String columns=switch(type) {
        case "users" -> "COALESCE(display_name,'')||' '||COALESCE(user_principal_name,'')||' '||entra_object_id::text";
        case "groups" -> "display_name||' '||source";
        case "roles" -> "code||' '||display_name";
        case "memberships" -> "COALESCE(group_name,'')||' '||COALESCE(user_name,'')||' '||COALESCE(user_principal_name,'')";
        case "assignments" -> "COALESCE(target_name,'')||' '||role_code||' '||effect";
        default -> "table_name||' '||operation||' '||COALESCE(change_reason,'')";
      };
      List<Object> args=new ArrayList<>(List.of(a.tenant(),query));
      String filtered="SELECT * FROM ("+base+") q WHERE ("+columns+") ILIKE '%'||$2||'%'";
      if (type.equals("groups") && !source.isBlank()) {
        if(!Set.of("LOCAL","ENTRA").contains(source)) throw new ApiException(400,"Invalid group source");
        args.add(source); filtered+=" AND source=$"+args.size();
      }
      if (!groupId.isBlank() && Set.of("memberships","assignments").contains(type)) { args.add(uuid(groupId)); filtered+=" AND group_id=$"+args.size()+"::uuid"; }
      if (!userId.isBlank() && Set.of("memberships","assignments").contains(type)) { args.add(uuid(userId)); filtered+=" AND user_id=$"+args.size()+"::uuid"; }
      Object total=s.queryValues("SELECT count(*) AS total FROM ("+filtered+") counted",args).getFirst().get("total");
      String order=type.equals("audit")?"id DESC":type.equals("assignments")?"created_at DESC,id":type.equals("memberships")?"group_name,user_name,group_id,user_id":"lower(COALESCE(display_name,'')),id";
      args.add(size); args.add((page-1)*size);
      var items=s.queryValues(filtered+" ORDER BY "+order+" LIMIT $"+(args.size()-1)+" OFFSET $"+args.size(),args);
      return Json.map("items",items,"total",total,"page",page,"size",size);
    });
  }

  public Object create(User user,String requestId,String type,Map<String,Object> body) {
    return write(user,requestId,body,(s,a)-> {
      int affected=1;
      switch(type) {
        case "roles" -> {
          String code=text(body,"code",100,true);
          if(!code.matches("[a-z][a-z0-9_.:-]{0,99}")) throw new ApiException(400,"Use a lowercase role code");
          if(PRIVILEGED.contains(code) && !a.superadmin()) throw new ApiException(403,"Administrative roles are protected");
          s.update("INSERT INTO rbac.roles(tenant_id,code,display_name,description,workflow_task_role) VALUES($1::uuid,$2,$3,$4,$5)",
              a.tenant(),code,text(body,"displayName",160,true),text(body,"description",1000,false),workflowTaskRole(body,code,false));
        }
        case "groups" -> s.update("INSERT INTO rbac.groups(tenant_id,source,display_name,description) VALUES($1::uuid,'LOCAL',$2,$3)",a.tenant(),text(body,"displayName",160,true),text(body,"description",1000,false));
        case "memberships" -> {
          var groups=identifiers(body,"groupIds","groupId");
          var users=identifiers(body,"userIds","userId");
          affected=groups.size()*users.size();
          if(affected>500) throw new ApiException(400,"Choose at most 500 membership relationships per save");
          for(String group:groups) {
            localGroup(s,a,group); protectTarget(s,a,"group",group);
            for(String target:users) {
              protectTarget(s,a,"user",target); activeUser(s,a,target);
              s.update("INSERT INTO rbac.memberships(tenant_id,group_id,user_id,source) VALUES($1::uuid,$2::uuid,$3::uuid,'LOCAL')",a.tenant(),group,target);
            }
          }
        }
        case "assignments" -> {
          String role=uuid(body.get("roleId")),kind=text(body,"targetType",10,true);
          var targets=identifiers(body,"targetIds","targetId");
          affected=targets.size();
          var r=require(s.query("SELECT * FROM rbac.roles WHERE tenant_id=$1::uuid AND id=$2::uuid",a.tenant(),role));
          protectRole(a,r);
          if(!Boolean.TRUE.equals(r.get("is_active"))) throw new ApiException(400,"Choose an active role");
          String effect=text(body,"effect",5,true);
          if(!Set.of("GROUP","USER").contains(kind) || !Set.of("GRANT","DENY").contains(effect) || kind.equals("GROUP")&&effect.equals("DENY")) throw new ApiException(400,"Invalid assignment target or effect");
          String expires=expiry(body);
          for(String target:targets) {
            if(kind.equals("GROUP")) {
              var g=require(s.query("SELECT * FROM rbac.groups WHERE tenant_id=$1::uuid AND id=$2::uuid",a.tenant(),target));
              if(!Boolean.TRUE.equals(g.get("is_active")) || g.get("directory_deleted_at")!=null) throw new ApiException(400,"Choose an active group");
            } else activeUser(s,a,target);
            protectTarget(s,a,kind.equals("GROUP")?"group":"user",target);
            s.update("INSERT INTO rbac.role_assignments(tenant_id,role_id,group_id,user_id,effect,reason,created_by_object_id,updated_by_object_id,expires_at) VALUES($1::uuid,$2::uuid,$3::uuid,$4::uuid,$5,$6,$7::uuid,$7::uuid,$8::timestamptz)",a.tenant(),role,kind.equals("GROUP")?target:null,kind.equals("USER")?target:null,effect,auditNote(body),uuid(user.oid()),expires);
          }
        }
        default -> throw new ApiException(404,"Unknown RBAC resource");
      }
      return Json.map("saved",true,"affected",affected);
    });
  }
  void activeUser(Database.Session s,Actor a,String id) {
    var target=require(s.query("SELECT * FROM rbac.users WHERE tenant_id=$1::uuid AND id=$2::uuid",a.tenant(),id));
    if(target.get("directory_deleted_at")!=null) throw new ApiException(400,"This user has left the directory");
  }
  void localGroup(Database.Session s,Actor a,String id) {
    var group=require(s.query("SELECT * FROM rbac.groups WHERE tenant_id=$1::uuid AND id=$2::uuid",a.tenant(),id));
    if(!"LOCAL".equals(group.get("source"))) throw new ApiException(403,"Entra groups and memberships are managed in Entra");
  }
  public Object update(User user,String requestId,String type,String id,Map<String,Object> body) {
    uuid(id); String expected=version(body);
    return write(user,requestId,body,(s,a)-> {
      int changed;
      switch(type) {
        case "roles" -> {
          var role=require(s.query("SELECT * FROM rbac.roles WHERE tenant_id=$1::uuid AND id=$2::uuid",a.tenant(),id)); protectRole(a,role);
          boolean taskRole=workflowTaskRole(body,Json.text(role.get("code")),Boolean.TRUE.equals(role.get("workflow_task_role")));
          changed=s.update("UPDATE rbac.roles SET display_name=$3,description=$4,is_active=$5,workflow_task_role=$6 WHERE tenant_id=$1::uuid AND id=$2::uuid AND updated_at=$7::timestamptz",
              a.tenant(),id,text(body,"displayName",160,true),text(body,"description",1000,false),flag(body,"active"),taskRole,expected);
        }
        case "groups" -> {
          localGroup(s,a,id); protectTarget(s,a,"group",id);
          changed=s.update("UPDATE rbac.groups SET display_name=$3,description=$4,is_active=$5 WHERE tenant_id=$1::uuid AND id=$2::uuid AND updated_at=$6::timestamptz",a.tenant(),id,text(body,"displayName",160,true),text(body,"description",1000,false),flag(body,"active"),expected);
        }
        case "users" -> {
          protectTarget(s,a,"user",id);
          var target=require(s.query("SELECT entra_object_id FROM rbac.users WHERE tenant_id=$1::uuid AND id=$2::uuid",a.tenant(),id));
          if(uuid(user.oid()).equals(Json.text(target.get("entra_object_id"))) && flag(body,"suspended")) throw new ApiException(409,"Another administrator must suspend your account");
          changed=s.update("UPDATE rbac.users SET is_suspended=$3,suspension_reason=$4,suspended_by_object_id=$5::uuid WHERE tenant_id=$1::uuid AND id=$2::uuid AND updated_at=$6::timestamptz",a.tenant(),id,flag(body,"suspended"),auditNote(body),uuid(user.oid()),expected);
        }
        case "assignments" -> {
          var assignment=require(s.query("SELECT a.*,r.code FROM rbac.role_assignments a JOIN rbac.roles r ON r.tenant_id=a.tenant_id AND r.id=a.role_id WHERE a.tenant_id=$1::uuid AND a.id=$2::uuid",a.tenant(),id));
          protectRole(a,assignment);
          boolean group=assignment.get("group_id")!=null;
          protectTarget(s,a,group?"group":"user",Json.text(assignment.get(group?"group_id":"user_id")));
          String effect=text(body,"effect",5,true);
          if(!Set.of("GRANT","DENY").contains(effect) || group&&effect.equals("DENY")) throw new ApiException(400,"Groups can only grant roles");
          changed=s.update("UPDATE rbac.role_assignments SET effect=$3,reason=$4,updated_by_object_id=$5::uuid,expires_at=$6::timestamptz WHERE tenant_id=$1::uuid AND id=$2::uuid AND updated_at=$7::timestamptz",a.tenant(),id,effect,auditNote(body),uuid(user.oid()),expiry(body),expected);
        }
        default -> throw new ApiException(404,"Unknown RBAC resource");
      }
      changed(changed); return Json.map("saved",true);
    });
  }
  public Object remove(User user,String requestId,String type,String id,Map<String,Object> body) {
    uuid(id); String expected=version(body);
    return write(user,requestId,body,(s,a)-> {
      if(type.equals("assignments")) {
        var record=require(s.query("SELECT a.*,r.code FROM rbac.role_assignments a JOIN rbac.roles r ON r.tenant_id=a.tenant_id AND r.id=a.role_id WHERE a.tenant_id=$1::uuid AND a.id=$2::uuid",a.tenant(),id));
        protectRole(a,record); boolean group=record.get("group_id")!=null;
        protectTarget(s,a,group?"group":"user",Json.text(record.get(group?"group_id":"user_id")));
        changed(s.update("DELETE FROM rbac.role_assignments WHERE tenant_id=$1::uuid AND id=$2::uuid AND updated_at=$3::timestamptz",a.tenant(),id,expected));
      } else if(type.equals("memberships")) {
        String target=uuid(body.get("userId"));localGroup(s,a,id);protectTarget(s,a,"group",id);protectTarget(s,a,"user",target);
        changed(s.update("DELETE FROM rbac.memberships WHERE tenant_id=$1::uuid AND group_id=$2::uuid AND user_id=$3::uuid AND source='LOCAL' AND updated_at=$4::timestamptz",a.tenant(),id,target,expected));
      } else throw new ApiException(400,"Deactivate roles/groups to preserve their history");
      return Json.map("removed",true);
    });
  }
}
