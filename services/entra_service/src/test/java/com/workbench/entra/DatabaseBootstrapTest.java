package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/** A separate disposable Postgres instance avoids global-login interference with other fixtures. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_BOOTSTRAP_DATABASE_URL",matches=".+")
class DatabaseBootstrapTest {
  @TempDir Path temp;
  @Test void deploymentCreatesOnlyRestrictedWriterAndPreservesExistingPasswordAndPolicy()throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_BOOTSTRAP_DATABASE_URL"));String[] auth=uri.getUserInfo().split(":",2);
    String base="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    String tenant="10000000-0000-0000-0000-000000000001",password="a".repeat(64);
    Files.writeString(temp.resolve("username"),auth[0]);Files.writeString(temp.resolve("password"),auth[1]);Files.writeString(temp.resolve("sync.password"),password);
    var env=Map.of("ENTRA_BOOTSTRAP_ADMIN_DIRECTORY",temp.toString(),"ENTRA_SYNC_JDBC_URL",base+"entra_access",
      "ENTRA_SYNC_DB_PASSWORD_FILE",temp.resolve("sync.password").toString(),"ENTRA_GRAPH_TENANT_ID",tenant,"ENTRA_BOOTSTRAP_SQL_DIRECTORY","database");
    try(var admin=DriverManager.getConnection(base+"postgres",auth[0],auth[1])) {
      try(var role=admin.createStatement().executeQuery("SELECT 1 FROM pg_roles WHERE rolname='workbench_entra_sync'")) {
        assertFalse(role.next(),"Use a clean disposable PostgreSQL instance for the unprefixed bootstrap test");
      }
      admin.createStatement().execute("CREATE DATABASE entra_access");
      try(var c=DriverManager.getConnection(base+"entra_access",auth[0],auth[1])) {
        var empty=assertThrows(DatabaseBootstrap.Failure.class,()->DatabaseBootstrap.run(env),"Cannot bootstrap an empty replacement database");
        assertTrue(DatabaseBootstrap.diagnostic(empty).contains("step=VERIFY_RBAC_SCHEMA code=RBAC_TABLE_COUNT_MISMATCH"));
        // EKS can have the existing RBAC schema without the separately installed local cache migration.
        for(String resource:List.of("rbac-fixture.sql","freshness-fixture.sql")) {
          String sql=new String(getClass().getResourceAsStream("/"+resource).readAllBytes(),StandardCharsets.UTF_8).replace("\uFEFF","").replaceAll("(?m)^\\\\.*$","");
          c.createStatement().execute(sql);
        }
        c.createStatement().execute("INSERT INTO rbac.sync_state(tenant_id,enforce_directory_freshness) VALUES('"+tenant+"',false); INSERT INTO rbac.groups(tenant_id,source,display_name) VALUES('"+tenant+"','LOCAL','Preserved local group')");
        Path incomplete=temp.resolve("incomplete");Files.createDirectory(incomplete);
        Files.copy(Path.of("database/000_access_cache.sql"),incomplete.resolve("000_access_cache.sql"));
        Files.copy(Path.of("database/001_directory_sync.sql"),incomplete.resolve("001_directory_sync.sql"));
        var missingFiles=new HashMap<>(env);missingFiles.put("ENTRA_BOOTSTRAP_SQL_DIRECTORY",incomplete.toString());
        var missing=assertThrows(DatabaseBootstrap.Failure.class,()->DatabaseBootstrap.run(missingFiles));
        assertTrue(DatabaseBootstrap.diagnostic(missing).contains("step=VERIFY_MIGRATION_FILES code=REQUIRED_FILE_MISSING"));
        try(var row=c.createStatement().executeQuery("SELECT count(*) FROM pg_roles WHERE rolname='workbench_entra_sync'")){row.next();assertEquals(0,row.getInt(1),"Missing image files must be detected before creating a login");}
        DatabaseBootstrap.run(env);
        try(var row=c.createStatement().executeQuery("SELECT count(*) FROM pg_trigger WHERE tgname='notify_access_cache' AND tgrelid IN (SELECT oid FROM pg_class WHERE relnamespace='rbac'::regnamespace)")){row.next();assertEquals(6,row.getInt(1));}
        // Directory writes must invalidate existing gateway role caches after commit.
        try(var listener=DriverManager.getConnection(base+"entra_access",auth[0],auth[1]);
            var sync=DriverManager.getConnection(base+"entra_access","workbench_entra_sync",password)) {
          listener.createStatement().execute("LISTEN workbench_rbac_changed");
          var notifications=listener.unwrap(org.postgresql.PGConnection.class);
          sync.setAutoCommit(false);
          sync.createStatement().execute("UPDATE rbac.sync_state SET sync_failures=sync_failures WHERE tenant_id='"+tenant+"'");
          sync.rollback();
          var rolledBack=notifications.getNotifications(200);
          assertTrue(rolledBack==null||rolledBack.length==0,"Rolled-back changes must not invalidate caches");
          sync.createStatement().execute("UPDATE rbac.sync_state SET sync_failures=sync_failures WHERE tenant_id='"+tenant+"'");
          sync.commit();
          var events=notifications.getNotifications(2000);
          assertNotNull(events);assertEquals(1,events.length);assertEquals("workbench_rbac_changed",events[0].getName());assertEquals("v1",events[0].getParameter());
        }
        String hash;try(var row=c.createStatement().executeQuery("SELECT rolpassword FROM pg_authid WHERE rolname='workbench_entra_sync'")){row.next();hash=row.getString(1);}
        // Hardened databases revoke PUBLIC CONNECT. A prior failed install can leave
        // the sync login created, but without the later privilege migration's grant.
        c.createStatement().execute("REVOKE CONNECT ON DATABASE entra_access FROM PUBLIC; REVOKE CONNECT ON DATABASE entra_access FROM workbench_entra_sync");
        try(var row=c.createStatement().executeQuery("SELECT has_database_privilege('workbench_entra_sync','entra_access','CONNECT')")){row.next();assertFalse(row.getBoolean(1));}
        DatabaseBootstrap.run(env);
        try(var row=c.createStatement().executeQuery("SELECT has_database_privilege('workbench_entra_sync','entra_access','CONNECT')")){row.next();assertTrue(row.getBoolean(1));}
        try(var row=c.createStatement().executeQuery("SELECT rolpassword,rolsuper OR rolcreatedb OR rolcreaterole OR rolbypassrls FROM pg_authid WHERE rolname='workbench_entra_sync'")){row.next();assertEquals(hash,row.getString(1));assertFalse(row.getBoolean(2));}
        // Preserve the original migration error instead of replacing it with unlock's 25P02.
        Path broken=temp.resolve("broken");Files.createDirectory(broken);
        Files.copy(Path.of("database/000_access_cache.sql"),broken.resolve("000_access_cache.sql"));
        Files.copy(Path.of("database/002_sync_privileges.sql"),broken.resolve("002_sync_privileges.sql"));
        Files.writeString(broken.resolve("001_directory_sync.sql"),"BEGIN; DO $$ BEGIN RAISE EXCEPTION 'synthetic-private-database-message' USING ERRCODE='42501'; END $$;");
        var badMigration=new HashMap<>(env);badMigration.put("ENTRA_BOOTSTRAP_SQL_DIRECTORY",broken.toString());
        var migration=assertThrows(DatabaseBootstrap.Failure.class,()->DatabaseBootstrap.run(badMigration));
        String diagnostic=DatabaseBootstrap.diagnostic(migration);
        assertTrue(diagnostic.contains("step=APPLY_DIRECTORY_MIGRATION"));assertTrue(diagnostic.contains("sqlstate=42501"));
        assertFalse(diagnostic.contains("25P02"));assertFalse(diagnostic.contains("synthetic-private-database-message"));
        DatabaseBootstrap.run(env);
        Files.writeString(temp.resolve("sync.password"),"b".repeat(64));
        var mismatch=assertThrows(DatabaseBootstrap.Failure.class,()->DatabaseBootstrap.run(env),"Mismatched retained credentials cannot trigger password rotation");
        assertTrue(DatabaseBootstrap.diagnostic(mismatch).contains("step=AUTHENTICATE_EXISTING_SYNC_LOGIN code=DATABASE_AUTHENTICATION_FAILED"));
        try(var ignored=DriverManager.getConnection(base+"entra_access","workbench_entra_sync",password)){}
        try(var row=c.createStatement().executeQuery("SELECT count(*) FROM rbac.groups WHERE source='LOCAL'")){row.next();assertEquals(1,row.getInt(1));}
        try(var row=c.createStatement().executeQuery("SELECT enforce_directory_freshness FROM rbac.sync_state")){row.next();assertFalse(row.getBoolean(1));}
        try(var row=c.createStatement().executeQuery("SELECT count(*) FROM information_schema.tables WHERE table_schema='rbac' AND table_type='BASE TABLE'")){row.next();assertEquals(7,row.getInt(1));}
      } finally {admin.createStatement().execute("DROP DATABASE entra_access WITH (FORCE)");admin.createStatement().execute("DROP ROLE IF EXISTS workbench_entra_sync");}
    }
  }
}
