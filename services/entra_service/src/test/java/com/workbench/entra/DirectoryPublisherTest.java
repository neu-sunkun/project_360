package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class DirectoryPublisherTest {
  static final String T="10000000-0000-0000-0000-000000000001", ACTOR="90000000-0000-0000-0000-000000000001";
  static final String USER="20000000-0000-0000-0000-000000000001", OTHER="20000000-0000-0000-0000-000000000002", GROUP="30000000-0000-0000-0000-000000000001";
  GraphClient.Snapshot snapshot(List<Map<String,Object>> users,List<Map<String,Object>> groups,List<Map<String,Object>> members,boolean baseline) {
    return new GraphClient.Snapshot(users,groups,members,"https://graph.microsoft.com/v1.0/users/delta?$deltatoken=private-users", "https://graph.microsoft.com/v1.0/groups/delta?$deltatoken=private-groups",baseline,baseline,ACTOR,Instant.now());
  }
  Map<String,Object> user(String id){return Map.of("id",id,"displayName","Synthetic","accountEnabled",true);}
  Map<String,Object> group(){return Map.of("id",GROUP,"displayName","Synthetic group","securityEnabled",true,"mailEnabled",false,"groupTypes",List.of());}
  @Test void synchronizationPreservesPolicyAppliesExplicitChangesAndCommitsCheckpointsAtomically() throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));String[] auth=uri.getUserInfo().split(":",2);
    String jdbc="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/",name="entra_sync_"+UUID.randomUUID().toString().replace("-","");
    try(Connection admin=DriverManager.getConnection(jdbc+"postgres",auth[0],auth[1])) {
      admin.createStatement().execute("CREATE DATABASE "+name);
      try(Connection c=DriverManager.getConnection(jdbc+name,auth[0],auth[1])) {
        for(String resource:List.of("rbac-fixture.sql","freshness-fixture.sql","cache-fixture.sql")) {
          String sql=new String(getClass().getResourceAsStream("/"+resource).readAllBytes(),StandardCharsets.UTF_8).replace("\uFEFF","").replaceAll("(?m)^\\\\.*$","");
          c.createStatement().execute(sql);
        }
        c.createStatement().execute(Files.readString(Path.of("database/001_directory_sync.sql")));
        c.createStatement().execute(Files.readString(Path.of("database/001_directory_sync.sql"))); // Additive/idempotent.
        c.createStatement().execute("DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_roles WHERE rolname='workbench_entra_sync') THEN CREATE ROLE workbench_entra_sync; END IF; END $$");
        c.createStatement().execute(Files.readString(Path.of("database/002_sync_privileges.sql")).replace("ON DATABASE entra_access","ON DATABASE "+name));
        var db=new JdbcTemplate(new SingleConnectionDataSource(c,true));
        db.update("INSERT INTO rbac.sync_state(tenant_id,enforce_directory_freshness) VALUES(?::uuid,false)",T);
        for(String code:List.of("reviewer","maker","superadmin"))db.update("INSERT INTO rbac.roles(tenant_id,code,display_name) VALUES(?::uuid,?,?)",T,code,code);
        var settings=mock(Settings.class);when(settings.number("ENTRA_SYNC_INTERVAL_SECONDS",300)).thenReturn(300);
        var publisher=new DirectoryPublisher(settings);
        c.createStatement().execute("SET ROLE workbench_entra_sync");
        publisher.publish(c,T,snapshot(List.of(user(USER),user(OTHER)),List.of(group()),List.of(Map.of("groupId",GROUP,"userId",USER)),true),0);
        String id=db.queryForObject("SELECT id::text FROM rbac.users WHERE entra_object_id=?::uuid",String.class,USER);
        String gid=db.queryForObject("SELECT id::text FROM rbac.groups WHERE entra_object_id=?::uuid",String.class,GROUP);
        assertEquals(2L,db.queryForObject("SELECT count(*) FROM rbac.users",Long.class));
        c.createStatement().execute("RESET ROLE");
        assertEquals(2L,db.queryForObject("SELECT count(*) FROM rbac.role_assignments",Long.class),"New users receive the reviewer default");
        db.update("DELETE FROM rbac.role_assignments WHERE user_id=(SELECT id FROM rbac.users WHERE entra_object_id=?::uuid)",OTHER);
        String local=db.queryForObject("INSERT INTO rbac.groups(tenant_id,source,display_name) VALUES(?::uuid,'LOCAL','Local') RETURNING id::text",String.class,T);
        db.update("INSERT INTO rbac.memberships(tenant_id,group_id,user_id,source) VALUES(?::uuid,?::uuid,?::uuid,'LOCAL')",T,local,id);
        db.update("UPDATE rbac.users SET is_suspended=true,suspension_reason='Synthetic suspension' WHERE id=?::uuid",id);
        db.update("UPDATE rbac.role_assignments SET effect='DENY' WHERE user_id=?::uuid",id);
        db.update("INSERT INTO rbac.role_assignments(tenant_id,role_id,group_id,effect,reason,created_by_object_id,updated_by_object_id) SELECT ?::uuid,id,?::uuid,'GRANT','Synthetic',?::uuid,?::uuid FROM rbac.roles WHERE code='maker'",T,gid,ACTOR,ACTOR);
        c.createStatement().execute("SET ROLE workbench_entra_sync");
        publisher.publish(c,T,snapshot(List.of(Map.of("id",USER,"displayName","Renamed")),List.of(group()),List.of(),false),0);
        assertEquals("Renamed",db.queryForObject("SELECT display_name FROM rbac.users WHERE id=?::uuid",String.class,id));
        assertEquals(true,db.queryForObject("SELECT is_suspended FROM rbac.users WHERE id=?::uuid",Boolean.class,id));
        assertEquals(true,db.queryForObject("SELECT account_enabled FROM rbac.users WHERE id=?::uuid",Boolean.class,id));
        assertEquals(2L,db.queryForObject("SELECT count(*) FROM rbac.users WHERE directory_deleted_at IS NULL",Long.class),"Delta absence is not deletion");
        assertEquals(1L,db.queryForObject("SELECT count(*) FROM rbac.memberships WHERE source='LOCAL'",Long.class));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM rbac.memberships WHERE source='ENTRA'",Long.class));
        assertEquals(false,db.queryForObject("SELECT enforce_directory_freshness FROM rbac.sync_state",Boolean.class));
        c.createStatement().execute("RESET ROLE");
        assertEquals("DENY",db.queryForObject("SELECT effect FROM rbac.role_assignments WHERE user_id=?::uuid",String.class,id));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM rbac.role_assignments WHERE user_id=(SELECT id FROM rbac.users WHERE entra_object_id=?::uuid)",Long.class,OTHER),"Sync must preserve an administrator's removed reviewer grant");
        String checkpoint=db.queryForObject("SELECT users_delta_link FROM rbac.sync_state",String.class);
        long version=db.queryForObject("SELECT directory_version FROM rbac.sync_state",Long.class);
        c.createStatement().execute("SET ROLE workbench_entra_sync");
        assertThrows(Settings.Failure.class,()->publisher.publish(c,T,snapshot(List.of(Map.of("id",USER,"@removed",Map.of("reason","changed"))),List.of(group()),List.of(Map.of("groupId",GROUP,"userId","20000000-0000-0000-0000-000000000099")),false),0));
        assertEquals(version,db.queryForObject("SELECT directory_version FROM rbac.sync_state",Long.class));
        assertEquals(checkpoint,db.queryForObject("SELECT users_delta_link FROM rbac.sync_state",String.class));
        assertEquals(true,db.queryForObject("SELECT directory_deleted_at IS NULL FROM rbac.users WHERE id=?::uuid",Boolean.class,id));
        publisher.publish(c,T,snapshot(List.of(Map.of("id",USER,"@removed",Map.of("reason","changed"))),List.of(),List.of(),false),0);
        assertEquals(false,db.queryForObject("SELECT account_enabled FROM rbac.users WHERE id=?::uuid",Boolean.class,id));
        assertThrows(Exception.class,()->db.update("UPDATE rbac.users SET is_suspended=false WHERE id=?::uuid",id));
        assertThrows(Exception.class,()->db.update("DELETE FROM rbac.memberships WHERE source='LOCAL'"));
        assertThrows(Exception.class,()->db.update("UPDATE rbac.sync_state SET enforce_directory_freshness=true"));
        assertThrows(Exception.class,()->db.update("UPDATE rbac.roles SET code='admin' WHERE code='maker'"));
        assertThrows(Settings.Failure.class,()->publisher.publish(c,T,snapshot(List.of(user(OTHER)),List.of(),List.of(),true),0));
        c.createStatement().execute("RESET ROLE");
        assertEquals(7L,db.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema='rbac' AND table_type='BASE TABLE'",Long.class));
        assertEquals(0L,db.queryForObject("SELECT count(*) FROM rbac.access_audit_events WHERE before_data?'users_delta_link' OR after_data?'users_delta_link'",Long.class));
        assertEquals(1L,db.queryForObject("SELECT count(*) FROM rbac.role_assignments a JOIN rbac.roles r ON r.id=a.role_id WHERE r.code='maker'",Long.class));
        // Failed reads are persisted independently, without advancing publication or losing pending events.
        db.update("UPDATE rbac.sync_state SET next_sync_at=clock_timestamp()-interval '1 second',sync_requested_version=2 WHERE tenant_id=?::uuid",T);
        var graph=mock(GraphClient.class);when(graph.tenant()).thenReturn(T);
        when(settings.flag("ENTRA_SYNC_ENABLED")).thenReturn(true);
        when(graph.snapshot(anyString(),anyString())).thenThrow(new Settings.Failure(503,"GRAPH_HTTP_503"));
        var worker=new DirectoryWorker(settings,new SingleConnectionDataSource(c,true),graph,publisher);
        String committed=db.queryForObject("SELECT last_successful_sync_at::text FROM rbac.sync_state",String.class);
        worker.tick();assertEquals("FAILED",db.queryForObject("SELECT last_run_status FROM rbac.sync_state",String.class));
        assertEquals(committed,db.queryForObject("SELECT last_successful_sync_at::text FROM rbac.sync_state",String.class));
        assertEquals(2L,db.queryForObject("SELECT sync_requested_version FROM rbac.sync_state",Long.class));
        worker.tick();verify(graph,times(1)).snapshot(anyString(),anyString());
      } finally {admin.createStatement().execute("DROP DATABASE "+name+" WITH (FORCE)");}
    }
  }
}
