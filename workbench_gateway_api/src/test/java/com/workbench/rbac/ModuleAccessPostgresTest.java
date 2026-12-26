package com.workbench.rbac;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.User;
import com.workbench.shared.*;
import com.workbench.tools.MigrateModuleAccess;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class ModuleAccessPostgresTest {
  static final String T="10000000-0000-0000-0000-000000000001",OTHER="10000000-0000-0000-0000-000000000002";
  static final String ROOT="20000000-0000-0000-0000-000000000001",ADMIN="20000000-0000-0000-0000-000000000002",MEMBER="20000000-0000-0000-0000-000000000003";
  User user(String tenant,String oid){return new User("entra",oid,"Synthetic",null,List.of("superadmin"),Map.of("tid",tenant),"fixture");}
  static Map<String,Object> item(ModuleAccessService service,User user,String key){return Json.objects(Json.object(service.list(user)).get("items")).stream().filter(row->key.equals(row.get("key"))).findFirst().orElseThrow();}
  static Map<String,Object> body(Object version,List<String> roles){return Json.map("version",version,"roles",roles,"reset",false,"auditNote","Synthetic module access change");}
  static void status(int expected,Runnable work){assertEquals(expected,assertThrows(ApiException.class,work::run).status);}
  static void await(BooleanSupplier condition)throws Exception {long end=System.nanoTime()+8_000_000_000L;while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(20);assertTrue(condition.getAsBoolean());}

  @Test void modulePolicyIsTenantScopedAuditedCachedAndSurvivesSyncAndMigration(@TempDir Path temp)throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));String[] credentials=uri.getUserInfo().split(":",2);
    String base="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/",name="wb_module_it_"+UUID.randomUUID().toString().replace("-","");
    try(var admin=DriverManager.getConnection(base+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("CREATE DATABASE "+name);
      boolean createdManager=false;Database db=null;RbacAccessCache first=null,second=null;
      try(var c=DriverManager.getConnection(base+name,credentials[0],credentials[1])) {
        String schema=new String(getClass().getResourceAsStream("/rbac-schema.sql").readAllBytes(),StandardCharsets.UTF_8).replace("\uFEFF","").replaceAll("(?m)^\\\\.*$","");
        c.createStatement().execute(schema);
        c.createStatement().execute("ALTER TABLE rbac.roles DROP COLUMN workflow_task_role");
        for(String migration:List.of("rbac-freshness-policy.sql","rbac-access-cache.sql"))c.createStatement().execute(Resources.text("sql/"+migration));
        try(var r=c.createStatement().executeQuery("SELECT 1 FROM pg_roles WHERE rolname='workbench_rbac_manager'")){createdManager=!r.next();}
        if(createdManager)c.createStatement().execute("CREATE ROLE workbench_rbac_manager NOSUPERUSER NOCREATEDB NOCREATEROLE");
        MigrateModuleAccess.migrate(c);MigrateModuleAccess.migrate(c);
        try(var rows=c.createStatement().executeQuery("SELECT workflow_task_role FROM rbac.roles WHERE false")) {
          assertFalse(rows.next());
        }
        c.createStatement().execute("GRANT USAGE ON SCHEMA rbac TO workbench_rbac_manager; GRANT SELECT ON rbac.sync_state TO workbench_rbac_manager");
        String defaults="""
          {"modules":[
            {"key":"access","label":"Access Rights","group":"Administration","path":"/admin/access","roles":["admin","superadmin"]},
            {"key":"private","label":"Private module","group":"Work","path":"/workflow/workflows","manifestUrl":"https://assets.example.invalid/manifest.json","roles":["superadmin"]},
            {"key":"public","label":"Public module","group":"Work","path":"/public","roles":["*"]}]}
          """;
        Path registryFile=temp.resolve("modules.json");Files.writeString(registryFile,defaults);
        var env=new Env(new MockEnvironment().withProperty("ENTRA_ACCESS_DATABASE_URL","postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+name).withProperty("MODULES_CONFIG_PATH",registryFile.toString()));
        db=new Database(env);first=new RbacAccessCache(db,env);second=new RbacAccessCache(db,env);
        var rbac=new RbacService(db,env,first);
        for(String tenant:List.of(T,OTHER)) {
          db.update("entra_access","INSERT INTO rbac.sync_state(tenant_id,enforce_directory_freshness) VALUES($1::uuid,false)",tenant);
          for(String oid:List.of(ROOT,ADMIN,MEMBER))db.update("entra_access","INSERT INTO rbac.users(tenant_id,id,entra_object_id,account_enabled) VALUES($1::uuid,$2::uuid,$2::uuid,true)",tenant,oid);
          for(String code:List.of("superadmin","admin","reviewer"))db.update("entra_access","INSERT INTO rbac.roles(tenant_id,code,display_name) VALUES($1::uuid,$2,$2)",tenant,code);
          for(var pair:List.of(List.of(ROOT,"superadmin"),List.of(ADMIN,"admin"),List.of(MEMBER,"reviewer")))db.update("entra_access","INSERT INTO rbac.role_assignments(tenant_id,role_id,user_id,effect,reason,created_by_object_id,updated_by_object_id) SELECT $1::uuid,id,$2::uuid,'GRANT','Fixture',$3::uuid,$3::uuid FROM rbac.roles WHERE tenant_id=$1::uuid AND code=$4",tenant,pair.get(0),ROOT,pair.get(1));
        }
        first.start();second.start();var ca=first;var cb=second;await(()->ca.ready()&&cb.ready());
        var registry=new ModuleRegistry(env,new ModuleAccessStore(db,env,first));
        var replica=new ModuleRegistry(env,new ModuleAccessStore(db,env,second));
        var service=new ModuleAccessService(rbac,registry);var root=user(T,ROOT);var adminUser=user(T,ADMIN);var member=user(T,MEMBER);
        assertEquals(List.of("superadmin"),registry.all(member).get(1).get("roles"));
        assertEquals(List.of("superadmin"),replica.all(member).get(1).get("roles"));
        var workflowPermissions=new com.workbench.notification.Notifications(db,registry);
        assertFalse(workflowPermissions.canReviewWorkflows(rbac.applicationUser(member)));
        assertEquals(false,Json.object(service.list(adminUser)).get("canManage"));
        status(403,()->service.list(member)); // Caller-supplied superadmin in User.roles grants no management rights.
        var original=item(service,root,"private");var payload=body(original.get("version"),List.of("reviewer"));
        status(403,()->service.update(adminUser,"fixture","private",payload));
        var missingNote=new LinkedHashMap<>(payload);missingNote.put("auditNote","  ");status(400,()->service.update(root,"fixture","private",missingNote));
        status(400,()->service.update(root,"fixture","private",body(original.get("version"),List.of("unknown"))));
        status(400,()->service.update(root,"fixture","private",body(original.get("version"),List.of("*","reviewer"))));
        status(409,()->service.update(root,"fixture","access",body(item(service,root,"access").get("version"),List.of("reviewer"))));
        service.update(root,"module-fixture","private",payload);
        await(()->List.of("reviewer").equals(replica.all(member).get(1).get("roles")));
        assertEquals(List.of("reviewer"),registry.all(member).get(1).get("roles"));
        assertTrue(workflowPermissions.canReviewWorkflows(rbac.applicationUser(member)));
        var navigation=new com.workbench.navigation.NavigationController(env,new com.workbench.security.Sessions(env),registry,rbac);
        var request=new org.springframework.mock.web.MockHttpServletRequest();request.setAttribute("user",rbac.applicationUser(member));
        assertTrue(Json.objects(Json.object(navigation.modules(request)).get("modules")).stream().anyMatch(m->"private".equals(m.get("key"))));
        assertEquals("https://assets.example.invalid/manifest.json",registry.all(member).get(1).get("manifestUrl"));
        status(409,()->service.update(root,"fixture","private",payload));
        assertEquals(List.of("superadmin"),registry.all(user(OTHER,MEMBER)).get(1).get("roles"));
        assertEquals(defaults,Files.readString(registryFile));
        var latest=item(service,root,"private");
        // Daily/5-minute directory refresh updates its own fields without replacing local rules.
        db.update("entra_access","UPDATE rbac.sync_state SET directory_version=directory_version+1,last_successful_sync_at=now() WHERE tenant_id=$1::uuid",T);
        assertEquals(latest.get("version"),item(service,root,"private").get("version"));
        MigrateModuleAccess.migrate(c);assertEquals(latest.get("version"),item(service,root,"private").get("version"));
        service.update(root,"fixture","private",body(latest.get("version"),List.of()));
        assertEquals(List.of(),registry.all(member).get(1).get("roles"));
        var reset=body(item(service,root,"private").get("version"),List.of());reset.put("reset",true);service.update(root,"fixture","private",reset);
        assertEquals(List.of("superadmin"),registry.all(member).get(1).get("roles"));
        assertFalse((Boolean)item(service,root,"private").get("customized"));
        assertEquals(List.of("admin","superadmin"),registry.all(member).getFirst().get("roles"));
        assertEquals(6L,db.query("entra_access","SELECT count(*) AS n FROM rbac.role_assignments").getFirst().get("n"));
        assertEquals(1L,db.query("entra_access","SELECT count(*) AS n FROM rbac.access_audit_events WHERE request_id='module-fixture' AND actor_object_id=$1::uuid AND (before_data->'module_access_rules') IS DISTINCT FROM (after_data->'module_access_rules')",ROOT).getFirst().get("n"));
        assertEquals(7L,db.query("entra_access","SELECT count(*) AS n FROM information_schema.tables WHERE table_schema='rbac' AND table_type='BASE TABLE'").getFirst().get("n"));
        c.createStatement().execute("SET ROLE workbench_rbac_manager");
        c.createStatement().execute("UPDATE rbac.sync_state SET module_access_rules=module_access_rules WHERE false");
        assertEquals("42501",assertThrows(SQLException.class,()->c.createStatement().execute("UPDATE rbac.sync_state SET last_successful_sync_at=now() WHERE false")).getSQLState());
        c.createStatement().execute("RESET ROLE");
      }finally{
        if(first!=null)first.close();if(second!=null)second.close();if(db!=null)db.close();
        admin.createStatement().execute("DROP DATABASE "+name+" WITH (FORCE)");
        if(createdManager)admin.createStatement().execute("DROP ROLE workbench_rbac_manager");
      }
    }
  }
}
