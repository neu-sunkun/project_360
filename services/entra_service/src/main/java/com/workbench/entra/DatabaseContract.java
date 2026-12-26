package com.workbench.entra;

import java.sql.*;
import java.util.*;

/** Read-only checks against the agreed RBAC schema. Reports known identifiers, never row data. */
final class DatabaseContract {
  static final List<String> MIGRATIONS=List.of("000_access_cache.sql","001_directory_sync.sql","002_sync_privileges.sql");
  private static final Map<String,String> BASE=Map.of(
    "users","tenant_id:uuid id:uuid entra_object_id:uuid display_name:text user_principal_name:text mail:text account_enabled:bool directory_deleted_at:timestamptz is_suspended:bool suspension_reason:text last_synced_at:timestamptz created_at:timestamptz updated_at:timestamptz",
    "groups","tenant_id:uuid id:uuid source:text entra_object_id:uuid display_name:text description:text security_enabled:bool mail_enabled:bool group_types:_text is_active:bool directory_deleted_at:timestamptz last_synced_at:timestamptz created_at:timestamptz updated_at:timestamptz",
    "memberships","tenant_id:uuid group_id:uuid user_id:uuid source:text last_synced_at:timestamptz created_at:timestamptz updated_at:timestamptz",
    "roles","tenant_id:uuid id:uuid code:text display_name:text description:text is_active:bool created_at:timestamptz updated_at:timestamptz",
    "role_assignments","tenant_id:uuid id:uuid role_id:uuid group_id:uuid user_id:uuid effect:text reason:text created_by_object_id:uuid updated_by_object_id:uuid valid_from:timestamptz expires_at:timestamptz created_at:timestamptz updated_at:timestamptz",
    "sync_state","tenant_id:uuid policy_version:int8 directory_version:int8 last_successful_sync_at:timestamptz max_directory_age:interval enforce_directory_freshness:bool updated_at:timestamptz is_active:bool last_run_status:text last_run_started_at:timestamptz last_run_finished_at:timestamptz last_error_code:text",
    "access_audit_events","id:int8 tenant_id:uuid occurred_at:timestamptz actor_object_id:uuid actor_kind:text request_id:text change_reason:text table_name:text operation:text before_data:jsonb after_data:jsonb");
  private static final List<String> POLICY_TABLES=List.of("users","groups","memberships","roles","role_assignments","sync_state");
  private static final List<String> BASE_FUNCTIONS=List.of("protect_directory_identity()","touch_updated_at()","reject_audit_mutation()","resolve_user_access(uuid,uuid)");
  private static final List<String> INSTALLED_FUNCTIONS=List.of("audit_change()","notify_access_change()","protect_local_from_sync()","ensure_default_reviewers(uuid,uuid)");

  static void verifyBase(Connection c)throws Exception {verifyBase(c,"workbench_entra_sync");}
  /** syncRole: this environment's sync login, which may already exist or which the owner must be able to create. */
  static void verifyBase(Connection c,String syncRole)throws Exception {
    verifyBase(c, syncRole, false);
  }
  static void verifyBase(Connection c,String syncRole,boolean iam)throws Exception {
    var issues=new TreeSet<String>();
    for(var table:BASE.entrySet()) {
      columns(c,table.getKey(),table.getValue(),issues);
      try(var q=c.prepareStatement("SELECT pg_has_role(current_user,relowner,'USAGE') FROM pg_class WHERE oid=to_regclass(?)")) {
        q.setString(1,"rbac."+table.getKey());try(var r=q.executeQuery()){if(!r.next()||!r.getBoolean(1))issues.add("owner:rbac."+table.getKey());}
      }
    }
    functions(c,BASE_FUNCTIONS,issues);
    try(var r=c.createStatement().executeQuery("SELECT has_schema_privilege('rbac','CREATE')")){r.next();if(!r.getBoolean(1))issues.add("owner:rbac.CREATE");}
    // Only these existing functions are replaced by the bundled migrations.
    for(String function:INSTALLED_FUNCTIONS)try(var q=c.prepareStatement("SELECT pg_has_role(current_user,proowner,'USAGE') FROM pg_proc WHERE oid=to_regprocedure(?)")) {
      q.setString(1,"rbac."+function);try(var r=q.executeQuery()){if(r.next()&&!r.getBoolean(1))issues.add("owner:rbac."+function);}
    }
    try(var r=c.createStatement().executeQuery("SELECT CASE WHEN EXISTS(SELECT 1 FROM pg_attribute WHERE attrelid=to_regclass('rbac.access_audit_events') AND attname='id' AND NOT attisdropped) THEN pg_get_serial_sequence('rbac.access_audit_events','id') IS NOT NULL ELSE false END")){r.next();if(!r.getBoolean(1))issues.add("sequence:access_audit_events.id");}
    unique(c,"users",List.of("tenant_id","entra_object_id"),false,issues);
    unique(c,"groups",List.of("tenant_id","entra_object_id"),false,issues);
    unique(c,"memberships",List.of("tenant_id","group_id","user_id"),false,issues);
    unique(c,"role_assignments",List.of("tenant_id","user_id","role_id"),true,issues);
    baseTriggers(c,issues);
    if (!iam) try(var q=c.prepareStatement("SELECT EXISTS(SELECT 1 FROM pg_roles WHERE rolname=?) OR (SELECT rolsuper OR rolcreaterole FROM pg_roles WHERE rolname=current_user)")){q.setString(1,syncRole);var r=q.executeQuery();r.next();if(!r.getBoolean(1))issues.add("owner:CREATEROLE-for-new-sync-login");}
    if (!iam) for(String privilege:List.of("CONNECT","TEMPORARY"))try(var q=c.prepareStatement("SELECT has_database_privilege(current_user,current_database(),?)")) {
      q.setString(1,privilege+" WITH GRANT OPTION");try(var r=q.executeQuery()){r.next();if(!r.getBoolean(1))issues.add("owner:database."+privilege+"-grant-option");}
    }
    fail(issues);
  }

  static void verifyInstalled(Connection c)throws Exception {
    var issues=new TreeSet<String>();functions(c,INSTALLED_FUNCTIONS,issues);
    columns(c,"sync_state","users_delta_link:text groups_delta_link:text sync_requested_version:int8 sync_processed_version:int8 next_sync_at:timestamptz sync_failures:int4 graph_subscriptions:jsonb last_subscription_error_code:text",issues);
    baseTriggers(c,issues);
    for(String table:POLICY_TABLES)trigger(c,table,"notify_access_cache","notify_access_change()",60,issues);
    for(String table:List.of("groups","memberships"))trigger(c,table,"protect_local_from_sync","protect_local_from_sync()",31,issues);
    fail(issues);
  }

  private static void baseTriggers(Connection c,Set<String> issues)throws SQLException {
    for(String table:POLICY_TABLES) {
      trigger(c,table,"audit_change","audit_change()",29,issues);
      if(!table.equals("sync_state"))trigger(c,table,"touch_updated_at","touch_updated_at()",19,issues);
    }
    for(String table:List.of("users","groups"))trigger(c,table,"protect_directory_identity","protect_directory_identity()",19,issues);
    trigger(c,"access_audit_events","access_audit_append_only","reject_audit_mutation()",27,issues);
  }

  private static void columns(Connection c,String table,String contract,Set<String> issues)throws SQLException {
    for(String field:contract.split(" ")) {
      String[] pair=field.split(":");
      try(var q=c.prepareStatement("SELECT t.typname FROM pg_attribute a JOIN pg_type t ON t.oid=a.atttypid WHERE a.attrelid=to_regclass(?) AND a.attname=? AND a.attnum>0 AND NOT a.attisdropped")) {
        q.setString(1,"rbac."+table);q.setString(2,pair[0]);try(var r=q.executeQuery()){if(!r.next()||!pair[1].equals(r.getString(1)))issues.add("column:"+table+"."+pair[0]+":"+pair[1]);}
      }
    }
  }
  private static void functions(Connection c,List<String> functions,Set<String> issues)throws SQLException {
    for(String function:functions)try(var q=c.prepareStatement("SELECT prorettype='pg_catalog.trigger'::regtype,prosecdef,pg_get_function_result(oid) FROM pg_proc WHERE oid=to_regprocedure(?) AND prokind='f'")) {
      q.setString(1,"rbac."+function);try(var r=q.executeQuery()) {
        if(!r.next())issues.add("function:rbac."+function);
        else {
          if(function.endsWith("()")&&!r.getBoolean(1))issues.add("return-type:rbac."+function);
          if(function.startsWith("resolve_user_access")&&!"TABLE(access_enabled boolean, role_ids uuid[], role_codes text[])".equals(r.getString(3)))issues.add("return-type:rbac."+function);
          if(function.startsWith("ensure_default_reviewers")&&(!r.getBoolean(2)||!"void".equals(r.getString(3))))issues.add("security-definer:rbac."+function);
        }
      }
    }
  }
  private static void unique(Connection c,String table,List<String> columns,boolean partial,Set<String> issues)throws SQLException {
    boolean found=false;
    try(var q=c.prepareStatement("""
      SELECT array_agg(a.attname::text ORDER BY a.attname),pg_get_expr(i.indpred,i.indrelid)
      FROM pg_index i CROSS JOIN LATERAL unnest(i.indkey) WITH ORDINALITY k(attnum,n)
      JOIN pg_attribute a ON a.attrelid=i.indrelid AND a.attnum=k.attnum
      WHERE i.indrelid=to_regclass(?) AND i.indisunique AND i.indisvalid AND i.indimmediate AND k.n<=i.indnkeyatts
      GROUP BY i.indexrelid,i.indpred,i.indrelid
      """)) {
      q.setString(1,"rbac."+table);try(var r=q.executeQuery()){while(r.next()) {
        var actual=Arrays.asList((String[])r.getArray(1).getArray());
        String predicate=r.getString(2);
        if(actual.equals(columns.stream().sorted().toList()) && (partial?predicate!=null&&predicate.replaceAll("[()\\s]","").equalsIgnoreCase("user_idISNOTNULL"):predicate==null))found=true;
      }}
    }
    if(!found)issues.add("unique-index:"+table+"("+String.join(",",columns)+")"+(partial?":user_id-not-null":""));
  }
  private static void trigger(Connection c,String table,String name,String function,int type,Set<String> issues)throws SQLException {
    // PostgreSQL tgtype bits: ROW=1 BEFORE=2 INSERT=4 DELETE=8 UPDATE=16 TRUNCATE=32.
    try(var q=c.prepareStatement("SELECT 1 FROM pg_trigger WHERE tgrelid=to_regclass(?) AND tgname=? AND tgfoid=to_regprocedure(?) AND tgenabled IN ('O','A') AND tgtype=?")) {
      q.setString(1,"rbac."+table);q.setString(2,name);q.setString(3,"rbac."+function);q.setInt(4,type);try(var r=q.executeQuery()){if(!r.next())issues.add("trigger:"+table+"."+name);}
    }
  }
  private static void fail(Set<String> issues)throws Incomplete {if(!issues.isEmpty())throw new Incomplete(List.copyOf(issues));}
  static final class Incomplete extends Exception {
    final List<String> issues;
    private Incomplete(List<String> issues){super("RBAC_CONTRACT_INCOMPLETE");this.issues=issues;}
  }
}
