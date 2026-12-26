package com.workbench.rbac;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class RbacCachePostgresTest {
  static final String T="10000000-0000-0000-0000-000000000001", OTHER="10000000-0000-0000-0000-000000000002";
  static final String ROOT="20000000-0000-0000-0000-000000000001", MEMBER="20000000-0000-0000-0000-000000000002";
  static User user(String tenant,String oid) { return new User("entra",oid,"Synthetic",null,List.of("superadmin"),Json.map("tid",tenant),"fixture"); }
  static class CountingDatabase extends Database {
    final AtomicInteger resolutions=new AtomicInteger(), catalogues=new AtomicInteger();
    CountingDatabase(Env env) { super(env); }
    @Override public List<Map<String,Object>> query(String name,String sql,Object... values) {
      if(sql.contains("AS cache_for_ms")) resolutions.incrementAndGet();
      if(sql.contains("SELECT code AS key")) catalogues.incrementAndGet();
      return super.query(name,sql,values);
    }
  }
  static class ObservedCache extends RbacAccessCache {
    final AtomicInteger changes=new AtomicInteger();
    ObservedCache(Database db,Env env) { super(db,env); }
    @Override public void invalidate() { super.invalidate(); changes.incrementAndGet(); }
  }
  static void await(BooleanSupplier condition) throws Exception {
    long until=System.nanoTime()+8_000_000_000L;
    while(!condition.getAsBoolean() && System.nanoTime()<until) Thread.sleep(20);
    assertTrue(condition.getAsBoolean(),"Expected cache/listener state within eight seconds");
  }
  static void change(ObservedCache a,ObservedCache b,Runnable mutation) throws Exception {
    int ac=a.changes.get(),bc=b.changes.get(); mutation.run();
    await(()->a.changes.get()>ac && b.changes.get()>bc);
  }
  static void denied(Runnable action) { assertEquals(403,assertThrows(ApiException.class,action::run).status); }

  @Test void cachesRolesAndCatalogueInvalidatesAcrossInstancesAndHonorsTimeBoundaries() throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name="wb_rbac_cache_"+UUID.randomUUID().toString().replace("-","");
    String[] credentials=uri.getUserInfo().split(":",2);
    String jdbc="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    try(Connection admin=DriverManager.getConnection(jdbc+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("CREATE DATABASE "+name);
      try {
        try(Connection c=DriverManager.getConnection(jdbc+name,credentials[0],credentials[1])) {
          String schema=new String(getClass().getResourceAsStream("/rbac-schema.sql").readAllBytes(),StandardCharsets.UTF_8)
            .replace("\uFEFF","").replaceAll("(?m)^\\\\.*$","");
          c.createStatement().execute(schema);
          for(String migration:List.of("rbac-optional-remarks.sql","rbac-freshness-policy.sql","rbac-access-cache.sql","rbac-access-cache.sql"))
            c.createStatement().execute(new String(getClass().getResourceAsStream("/sql/"+migration).readAllBytes(),StandardCharsets.UTF_8));
        }
        Env env=new Env(new MockEnvironment().withProperty("ENTRA_ACCESS_DATABASE_URL",
          "postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+name));
        try(var db=new ClosingDatabase(env)) {
          db.update("entra_access","INSERT INTO rbac.sync_state(tenant_id,last_successful_sync_at,enforce_directory_freshness) VALUES($1::uuid,now(),false),($2::uuid,now(),false)",T,OTHER);
          for(String oid:List.of(ROOT,MEMBER)) db.update("entra_access","INSERT INTO rbac.users(tenant_id,id,entra_object_id,display_name,account_enabled) VALUES($1::uuid,$2::uuid,$2::uuid,'Synthetic',true)",T,oid);
          for(String role:List.of("reviewer","maker","superadmin")) db.update("entra_access","INSERT INTO rbac.roles(tenant_id,code,display_name) VALUES($1::uuid,$2,$2)",T,role);
          for(var pair:List.of(List.of(ROOT,"superadmin"),List.of(MEMBER,"reviewer")))
            db.update("entra_access","INSERT INTO rbac.role_assignments(tenant_id,role_id,user_id,effect,reason,created_by_object_id,updated_by_object_id) SELECT $1::uuid,id,$2::uuid,'GRANT','Fixture',$3::uuid,$3::uuid FROM rbac.roles WHERE tenant_id=$1::uuid AND code=$4",T,pair.get(0),ROOT,pair.get(1));
          db.update("entra_access","INSERT INTO rbac.groups(tenant_id,source,display_name) VALUES($1::uuid,'LOCAL','Synthetic local')",T);
          String group=Json.text(db.query("entra_access","SELECT id FROM rbac.groups").getFirst().get("id"));
          String maker=Json.text(db.query("entra_access","SELECT id FROM rbac.roles WHERE code='maker'").getFirst().get("id"));
          try(var a=new ClosingCache(db,env);var b=new ClosingCache(db,env)) {
            a.start();b.start(); await(()->a.ready()&&b.ready());
            var first=new RbacService(db,env,a);var second=new RbacService(db,env,b);
            User member=user(T,MEMBER),root=user(T,ROOT);
            for(int i=0;i<20;i++) {
              assertEquals(List.of("reviewer"),first.applicationUser(member).roles());
              assertEquals(List.of("reviewer"),second.applicationUser(member).roles());
              first.roleCatalogue(member);second.roleCatalogue(member);
            }
            assertEquals(2,db.resolutions.get(),"One role query per API cache, not per request");
            assertEquals(2,db.catalogues.get());
            var renamed=new User("entra",MEMBER,"New profile",null,List.of("admin"),Json.map("tid",T),"another-session");
            var principal=first.applicationUser(renamed);
            assertEquals("New profile",principal.name());assertEquals("another-session",principal.sessionKey());
            assertEquals(List.of("reviewer"),principal.roles());assertEquals(2,db.resolutions.get());
            denied(()->first.applicationUser(user(OTHER,MEMBER))); // Same OID cannot share another tenant's entry.

            change(a,b,()->db.transaction("entra_access",false,s->{
              s.update("INSERT INTO rbac.memberships(tenant_id,group_id,user_id,source) VALUES($1::uuid,$2::uuid,$3::uuid,'LOCAL')",T,group,MEMBER);
              s.update("INSERT INTO rbac.role_assignments(tenant_id,role_id,group_id,effect,reason,created_by_object_id,updated_by_object_id) VALUES($1::uuid,$2::uuid,$3::uuid,'GRANT','Fixture',$4::uuid,$4::uuid)",T,maker,group,ROOT);
              return null;
            }));
            assertEquals(List.of("maker","reviewer"),first.applicationUser(member).roles());
            assertEquals(List.of("maker","reviewer"),second.applicationUser(member).roles());

            int ac=a.changes.get(),bc=b.changes.get(),reads=db.resolutions.get();
            assertThrows(IllegalStateException.class,()->db.transaction("entra_access",false,s->{
              s.update("UPDATE rbac.users SET is_suspended=true WHERE id=$1::uuid",MEMBER);
              throw new IllegalStateException("Rollback fixture");
            }));
            Thread.sleep(1200); // Cross a listener poll to prove rollback sends no event.
            assertEquals(ac,a.changes.get());assertEquals(bc,b.changes.get());
            assertEquals(List.of("maker","reviewer"),first.applicationUser(member).roles());
            assertEquals(reads,db.resolutions.get());

            bc=b.changes.get();int beforeOther=bc;
            first.create(root,"cache-fixture","assignments",Json.map("roleId",maker,"targetType","USER","targetId",MEMBER,"effect","DENY","auditNote","Synthetic denial"));
            assertEquals(List.of("reviewer"),first.applicationUser(member).roles(),"Writer is invalidated before API returns");
            await(()->b.changes.get()>beforeOther);
            assertEquals(List.of("reviewer"),second.applicationUser(member).roles());
            change(a,b,()->db.update("entra_access","UPDATE rbac.users SET account_enabled=false WHERE id=$1::uuid",MEMBER));
            denied(()->first.applicationUser(member));denied(()->second.applicationUser(member));
            change(a,b,()->db.update("entra_access","UPDATE rbac.users SET account_enabled=true WHERE id=$1::uuid",MEMBER));
            assertEquals(List.of("reviewer"),first.applicationUser(member).roles());
            change(a,b,()->db.update("entra_access","DELETE FROM rbac.role_assignments WHERE user_id=$1::uuid AND role_id=$2::uuid",MEMBER,maker));
            change(a,b,()->db.update("entra_access","UPDATE rbac.groups SET is_active=false WHERE id=$1::uuid",group));
            assertEquals(List.of("reviewer"),first.applicationUser(member).roles());
            change(a,b,()->db.update("entra_access","UPDATE rbac.groups SET is_active=true WHERE id=$1::uuid",group));
            assertEquals(List.of("maker","reviewer"),first.applicationUser(member).roles());
            first.roleCatalogue(member);second.roleCatalogue(member);
            change(a,b,()->db.update("entra_access","UPDATE rbac.roles SET is_active=false WHERE id=$1::uuid",maker));
            assertEquals(List.of("reviewer"),first.applicationUser(member).roles());
            assertFalse(Json.objects(second.roleCatalogue(member)).stream().anyMatch(r->"maker".equals(r.get("key"))));
            change(a,b,()->db.update("entra_access","UPDATE rbac.roles SET is_active=true WHERE id=$1::uuid",maker));
            change(a,b,()->db.update("entra_access","DELETE FROM rbac.memberships WHERE group_id=$1::uuid",group));
            assertEquals(List.of("reviewer"),first.applicationUser(member).roles());
            change(a,b,()->db.update("entra_access","INSERT INTO rbac.memberships(tenant_id,group_id,user_id,source) VALUES($1::uuid,$2::uuid,$3::uuid,'LOCAL')",T,group,MEMBER));

            // No writes/notifications occur at either scheduled boundary below.
            change(a,b,()->db.update("entra_access","UPDATE rbac.role_assignments SET expires_at=clock_timestamp()+interval '3 seconds' WHERE group_id=$1::uuid",group));
            assertEquals(List.of("maker","reviewer"),first.applicationUser(member).roles());
            Thread.sleep(3200);
            assertEquals(List.of("reviewer"),first.applicationUser(member).roles());
            change(a,b,()->db.transaction("entra_access",false,s->{
              s.update("INSERT INTO rbac.role_assignments(tenant_id,role_id,group_id,effect,reason,created_by_object_id,updated_by_object_id) SELECT $1::uuid,id,$2::uuid,'GRANT','Scheduled fixture',$3::uuid,$3::uuid FROM rbac.roles WHERE tenant_id=$1::uuid AND code='reviewer'",T,group,ROOT);
              s.update("UPDATE rbac.role_assignments SET effect='DENY',valid_from=clock_timestamp()+interval '3 seconds' WHERE tenant_id=$1::uuid AND user_id=$2::uuid AND role_id IN (SELECT id FROM rbac.roles WHERE tenant_id=$1::uuid AND code='reviewer')",T,MEMBER);
              return null;
            }));
            assertEquals(List.of("reviewer"),first.applicationUser(member).roles());
            Thread.sleep(3200);
            assertEquals(List.of(),first.applicationUser(member).roles());
            change(a,b,()->db.update("entra_access","UPDATE rbac.sync_state SET enforce_directory_freshness=true,last_successful_sync_at=clock_timestamp()-max_directory_age+interval '3 seconds' WHERE tenant_id=$1::uuid",T));
            first.applicationUser(member);Thread.sleep(3200);denied(()->first.applicationUser(member));
            change(a,b,()->db.update("entra_access","UPDATE rbac.sync_state SET enforce_directory_freshness=false WHERE tenant_id=$1::uuid",T));
            first.applicationUser(member);

            // Database listener restart clears both process caches before reuse.
            change(a,b,()->db.query("entra_access","SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE application_name='workbench-rbac-listener' AND datname=current_database()"));
            await(()->a.ready()&&b.ready());
            first.applicationUser(member);second.applicationUser(member);
            b.close();
            changeOnly(a,()->db.update("entra_access","UPDATE rbac.users SET account_enabled=false WHERE id=$1::uuid",MEMBER));
            denied(()->second.applicationUser(member)); // No stale fallback while listener is down.
            first.applicationUser(root);
            changeOnly(a,()->db.update("entra_access","DELETE FROM rbac.role_assignments WHERE user_id=$1::uuid",ROOT));
            denied(()->first.create(root,"revoked","roles",Json.map("code","blocked","displayName","Blocked","auditNote","Synthetic revoked actor")));
          }
        }
      } finally {
        admin.createStatement().execute("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname='"+name+"'");
        admin.createStatement().execute("DROP DATABASE "+name);
      }
    }
  }
  static void changeOnly(ObservedCache cache,Runnable mutation) throws Exception {
    int before=cache.changes.get();mutation.run();await(()->cache.changes.get()>before);
  }
  static class ClosingDatabase extends CountingDatabase implements AutoCloseable { ClosingDatabase(Env env) { super(env); } }
  static class ClosingCache extends ObservedCache implements AutoCloseable { ClosingCache(Database db,Env env) { super(db,env); } }
}
