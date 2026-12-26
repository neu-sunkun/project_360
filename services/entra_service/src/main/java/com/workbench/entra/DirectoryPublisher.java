package com.workbench.entra;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import org.postgresql.PGConnection;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Component;

/** Applies complete staged changes atomically, preserving UUIDs, local policy and failed-run checkpoints. */
@Component
public class DirectoryPublisher {
  private final Settings settings;
  public DirectoryPublisher(Settings settings){this.settings=settings;}
  void publish(Connection c,String tenant,GraphClient.Snapshot snapshot,long requested) throws Exception {
    validate(snapshot);
    c.setAutoCommit(false);
    try {
      var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));var named=new NamedParameterJdbcTemplate(jdbc);
      jdbc.execute("SET LOCAL statement_timeout='180s'; SET LOCAL lock_timeout='10s'; SET LOCAL TIME ZONE 'Asia/Singapore'");
      jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended('rbac:policy:'||?,0)) IS NULL",Boolean.class,tenant);
      jdbc.queryForObject("SELECT set_config('rbac.actor_object_id',?,true)",String.class,snapshot.actor());
      jdbc.execute("SET LOCAL rbac.actor_kind='ENTRA_SYNC'; SET LOCAL rbac.change_reason='Incremental Entra directory synchronization'");
      for(String table:List.of("users","groups","members"))jdbc.execute("CREATE TEMP TABLE entra_"+table+"(payload jsonb NOT NULL) ON COMMIT DROP");
      copy(c,"entra_users",snapshot.users());copy(c,"entra_groups",snapshot.groups());copy(c,"entra_members",snapshot.memberships());
      jdbc.execute("CREATE UNIQUE INDEX ON entra_users((payload->>'id')); CREATE UNIQUE INDEX ON entra_groups((payload->>'id')); CREATE UNIQUE INDEX ON entra_members(((payload->>'groupId')::uuid),((payload->>'userId')::uuid)); CREATE INDEX ON entra_users(((payload->>'id')::uuid)); CREATE INDEX ON entra_groups(((payload->>'id')::uuid)); ANALYZE entra_users; ANALYZE entra_groups; ANALYZE entra_members");
      // New user records must include a readable account status; omitted fields on existing delta rows are preserved.
      long incomplete=jdbc.queryForObject("SELECT count(*) FROM entra_users i LEFT JOIN rbac.users u ON u.tenant_id=?::uuid AND u.entra_object_id=(i.payload->>'id')::uuid WHERE NOT jsonb_exists(i.payload,'@removed') AND u.id IS NULL AND jsonb_typeof(i.payload->'accountEnabled') IS DISTINCT FROM 'boolean'",Long.class,tenant);
      if(incomplete>0)throw new Settings.Failure(409,"ACCOUNT_STATUS_UNREADABLE");
      if(!settings.flag("ENTRA_ALLOW_LARGE_BASELINE_REMOVAL")) {
        if(snapshot.usersBaseline())guardRemoval(jdbc,tenant,"users");
        if(snapshot.groupsBaseline())guardRemoval(jdbc,tenant,"groups");
      }
      Map<String,Object> params=new HashMap<>();params.put("tenant",tenant);params.put("actor",snapshot.actor());params.put("started",snapshot.started().toString());
      params.put("usersBaseline",snapshot.usersBaseline());params.put("groupsBaseline",snapshot.groupsBaseline());params.put("usersLink",snapshot.usersLink());params.put("groupsLink",snapshot.groupsLink());
      params.put("requested",requested);params.put("intervalSeconds",Math.max(60,settings.number("ENTRA_SYNC_INTERVAL_SECONDS",300)));
      String sql=new String(getClass().getResourceAsStream("/publish.sql").readAllBytes(),StandardCharsets.UTF_8);
      for(String statement:sql.split(";"))if(!statement.isBlank())named.execute(statement,params,PreparedStatement::execute);
      long unresolved=jdbc.queryForObject("SELECT count(*) FROM entra_members i WHERE NOT EXISTS(SELECT 1 FROM rbac.users u WHERE u.tenant_id=?::uuid AND u.entra_object_id=(i.payload->>'userId')::uuid)",Long.class,tenant);
      if(unresolved>0)throw new Settings.Failure(409,"MEMBERSHIP_IDENTITY_PENDING");
      c.commit();
    }catch(Exception failure){
      c.rollback();
      for(Throwable cause=failure;cause!=null;cause=cause.getCause())if(cause instanceof SQLException sql) {
        // SQLSTATE identifies the failure without leaking SQL, directory rows or credentials.
        throw new Settings.Failure(503,"DIRECTORY_SQL_"+Objects.toString(sql.getSQLState(),"UNKNOWN"));
      }
      throw failure;
    }
    finally{c.setAutoCommit(true);}
  }
  private void guardRemoval(JdbcTemplate jdbc,String tenant,String table) {
    String source=table.equals("groups")?" AND d.source='ENTRA'":"";
    long existing=jdbc.queryForObject("SELECT count(*) FROM rbac."+table+" d WHERE d.tenant_id=?::uuid AND d.directory_deleted_at IS NULL"+source,Long.class,tenant);
    long removed=jdbc.queryForObject("SELECT count(*) FROM rbac."+table+" d WHERE d.tenant_id=?::uuid AND d.directory_deleted_at IS NULL"+source+
      " AND NOT EXISTS(SELECT 1 FROM entra_"+table+" i WHERE (i.payload->>'id')::uuid=d.entra_object_id AND NOT jsonb_exists(i.payload,'@removed'))",Long.class,tenant);
    if(existing>0&&removed*100>existing*20)throw new Settings.Failure(409,"DIRECTORY_REMOVAL_REQUIRES_REVIEW");
  }
  private static void copy(Connection c,String table,List<Map<String,Object>> rows)throws Exception {
    var csv=new StringBuilder();
    for(var row:rows)csv.append('"').append(GraphClient.JSON.writeValueAsString(row).replace("\"","\"\"")).append("\"\n");
    c.unwrap(PGConnection.class).getCopyAPI().copyIn("COPY pg_temp."+table+"(payload) FROM STDIN WITH (FORMAT csv)",new StringReader(csv.toString()));
  }
  static void validate(GraphClient.Snapshot snapshot) {
    if(snapshot.users().size()>200000 || snapshot.groups().size()>50000 || snapshot.memberships().size()>2000000)throw new Settings.Failure(409,"DIRECTORY_LIMIT");
    for(var row:snapshot.users())if(!row.containsKey("@removed")&&row.containsKey("accountEnabled")&&!(row.get("accountEnabled") instanceof Boolean))throw new Settings.Failure(409,"ACCOUNT_STATUS_UNREADABLE");
    for(var row:snapshot.groups())if(!row.containsKey("@removed")&&(!(row.get("displayName") instanceof String name)||name.isBlank()||!(row.get("securityEnabled") instanceof Boolean)||!(row.get("mailEnabled") instanceof Boolean)||!(row.get("groupTypes") instanceof List<?>)))throw new Settings.Failure(409,"GROUP_METADATA_UNREADABLE");
  }
}
