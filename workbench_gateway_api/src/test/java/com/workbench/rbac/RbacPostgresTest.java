package com.workbench.rbac;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class RbacPostgresTest {
  static final String T="10000000-0000-0000-0000-000000000001", OTHER="10000000-0000-0000-0000-000000000002";
  static final String ROOT="20000000-0000-0000-0000-000000000001", ADMIN="20000000-0000-0000-0000-000000000002", MEMBER="20000000-0000-0000-0000-000000000003";
  User user(String oid) { return new User("entra",oid,"Synthetic","fixture@example.invalid",List.of(),Json.map("tid",T),"fixture"); }
  Map<String,Object> form(Object... args) { var m=Json.map(args);m.put("reason","Synthetic test change");return m; }
  Map<String,Object> noted(Object... args) { var m=Json.map("auditNote","Synthetic audit note");m.putAll(Json.map(args));return m; }
  void status(int expected,Runnable action) { assertEquals(expected,assertThrows(ApiException.class,action::run).status); }
  interface RbacFixture {
    void run(Database db, Env env, String serviceKey) throws Exception;
  }

  void withRbac(java.nio.file.Path privateDir, RbacFixture test) throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name="wb_rbac_it_"+UUID.randomUUID().toString().replace("-","");
    String[] credentials=uri.getUserInfo().split(":",2);
    String jdbc="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    try(Connection admin=DriverManager.getConnection(jdbc+"postgres",credentials[0],credentials.length>1?credentials[1]:"")) {
      admin.createStatement().execute("CREATE DATABASE "+name);
      Database db=null;
      try {
        String ddl=new String(getClass().getResourceAsStream("/rbac-schema.sql").readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)
          .replace("\uFEFF","").replaceAll("(?m)^\\\\.*$","");
        try(Connection c=DriverManager.getConnection(jdbc+name,credentials[0],credentials.length>1?credentials[1]:"")) {
          c.createStatement().execute(ddl);
          c.createStatement().execute(new String(getClass().getResourceAsStream("/sql/rbac-optional-remarks.sql").readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
          c.createStatement().execute(new String(getClass().getResourceAsStream("/sql/rbac-freshness-policy.sql").readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
          c.createStatement().execute("ALTER TABLE rbac.roles DROP COLUMN workflow_task_role");
        }
        var environment=new StandardEnvironment();
        var keyFile=privateDir.resolve("workflow.key");String serviceKey="synthetic-workflow-integration-key-1234567890";
        java.nio.file.Files.writeString(keyFile,serviceKey);
        environment.getPropertySources().addFirst(new MapPropertySource("workflow-fixture",Json.map("ENTRA_TENANT_ID",T,"EXECUTION_RECOVERY_GATEWAY_KEY_FILE",keyFile.toString())));
        environment.getPropertySources().addFirst(new MapPropertySource("fixture",Json.map("ENTRA_ACCESS_DATABASE_URL","postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+name)));
        Env env=new Env(environment);db=new Database(env);
        db.update("entra_access","INSERT INTO rbac.sync_state(tenant_id,last_successful_sync_at) VALUES($1::uuid,now()),($2::uuid,now())",T,OTHER);
        for(String oid:List.of(ROOT,ADMIN,MEMBER)) db.update("entra_access","INSERT INTO rbac.users(tenant_id,id,entra_object_id,display_name,account_enabled) VALUES($1::uuid,$2::uuid,$2::uuid,'Synthetic fixture',true)",T,oid);
        for(String code:List.of("superadmin","admin","reviewer")) db.update("entra_access","INSERT INTO rbac.roles(tenant_id,code,display_name) VALUES($1::uuid,$2,$2)",T,code);
        String taskRoleMigration=Resources.text("sql/rbac-workflow-task-role.sql");
        db.update("entra_access",taskRoleMigration);
        db.update("entra_access",taskRoleMigration);
        assertEquals(3L,db.query("entra_access","SELECT count(*) AS n FROM rbac.roles WHERE NOT workflow_task_role").getFirst().get("n"));
        for(var pair:List.of(List.of(ROOT,"superadmin"),List.of(ADMIN,"admin"),List.of(MEMBER,"reviewer"))) db.update("entra_access","INSERT INTO rbac.role_assignments(tenant_id,role_id,user_id,effect,reason,created_by_object_id,updated_by_object_id) SELECT $1::uuid,id,$2::uuid,'GRANT','Fixture',$3::uuid,$3::uuid FROM rbac.roles WHERE tenant_id=$1::uuid AND code=$4",T,pair.get(0),ROOT,pair.get(1));
        test.run(db,env,serviceKey);
      } finally {
        if(db!=null)db.close();
        admin.createStatement().execute("DROP DATABASE "+name+" WITH (FORCE)");
      }
    }
  }

  @Test void createRoleWithWorkflowTaskRole(@org.junit.jupiter.api.io.TempDir java.nio.file.Path privateDir) throws Exception {
    withRbac(privateDir,(db,env,key)-> {
      var service=new RbacService(db,env);
      var mvc=MockMvcBuilders.standaloneSetup(new RbacController(service)).setControllerAdvice(new ApiErrors()).build();
      mvc.perform(post("/api/rbac/roles").requestAttr("user",user(ADMIN)).requestAttr("requestId","task-role-create")
          .contentType("application/json").content(Json.encode(noted("code","approver","displayName","Approver","workflowTaskRole",true))))
          .andExpect(result->assertEquals(200,result.getResponse().getStatus()));
      var role=Json.objects(Json.object(service.list(user(ADMIN),"roles","approver",1,25,"","","")).get("items")).getFirst();
      assertEquals(true,role.get("workflow_task_role"));
      var audit=db.query("entra_access","SELECT after_data->>'workflow_task_role' AS flag FROM rbac.access_audit_events WHERE request_id='task-role-create' AND table_name='roles'");
      assertEquals("true",audit.getFirst().get("flag"));
      var edit=noted("version",role.get("updated_at"),"displayName","Updated approver","active",true);
      service.update(user(ADMIN),"legacy-role-edit","roles",Json.text(role.get("id")),edit);
      var updated=db.query("entra_access","SELECT updated_at,workflow_task_role FROM rbac.roles WHERE code='approver'").getFirst();
      assertEquals(true,updated.get("workflow_task_role"));
      edit.put("version",updated.get("updated_at"));
      edit.put("workflowTaskRole",false);
      service.update(user(ADMIN),"task-role-edit","roles",Json.text(role.get("id")),edit);
      assertEquals(false,db.query("entra_access","SELECT workflow_task_role FROM rbac.roles WHERE code='approver'").getFirst().get("workflow_task_role"));
    });
  }

  @Test void adminRolesCannotBeTicked(@org.junit.jupiter.api.io.TempDir java.nio.file.Path privateDir) throws Exception {
    withRbac(privateDir,(db,env,key)-> {
      var mvc=MockMvcBuilders.standaloneSetup(new RbacController(new RbacService(db,env))).setControllerAdvice(new ApiErrors()).build();
      for(var role:db.query("entra_access","SELECT id,code,updated_at FROM rbac.roles WHERE code IN ('admin','superadmin')")) {
        mvc.perform(patch("/api/rbac/roles/{id}",role.get("id")).requestAttr("user",user(ROOT))
            .contentType("application/json").content(Json.encode(noted("version",role.get("updated_at"),
                "displayName",role.get("code"),"active",true,"workflowTaskRole",true))))
            .andExpect(result->assertEquals(400,result.getResponse().getStatus()));
        var constraint=assertThrows(Database.DatabaseFailure.class,()->db.update("entra_access",
            "UPDATE rbac.roles SET workflow_task_role=true WHERE tenant_id=$1::uuid AND id=$2::uuid",T,role.get("id")));
        assertEquals("23514",constraint.code);
      }
    });
  }

  @Test void taskRolesReturnsOnlyActiveTicked(@org.junit.jupiter.api.io.TempDir java.nio.file.Path privateDir) throws Exception {
    withRbac(privateDir,(db,env,key)-> {
      db.update("entra_access","""
          INSERT INTO rbac.roles(tenant_id,code,display_name,is_active,workflow_task_role)
          VALUES ($1::uuid,'a','Role A',true,true), ($1::uuid,'b','Role B',false,true),
                 ($1::uuid,'c','Role C',true,false), ($2::uuid,'d','Other tenant',true,true)
          """,T,OTHER);
      var workflow=new WorkflowRbacController(db,env,org.mockito.Mockito.mock(com.workbench.security.TokenVerifier.class));
      assertEquals(List.of(Map.of("code","a","label","Role A")),workflow.lookup(key,null,Map.of("action","task-roles")));
    });
  }

  @Test void migrationRestoresTaskRoleConstraintWhenColumnAlreadyExists(@org.junit.jupiter.api.io.TempDir java.nio.file.Path privateDir) throws Exception {
    withRbac(privateDir,(db,env,key)-> {
      db.update("entra_access","ALTER TABLE rbac.roles DROP CONSTRAINT roles_workflow_task_role_check");
      db.update("entra_access",Resources.text("sql/rbac-workflow-task-role.sql"));
      var failure=assertThrows(Database.DatabaseFailure.class,()->db.update("entra_access",
          "UPDATE rbac.roles SET workflow_task_role=true WHERE tenant_id=$1::uuid AND code='admin'",T));
      assertEquals("23514",failure.code);
    });
  }

  @Test void tenantScopedCrudPrivilegeProtectionOverridesAndAudit(@org.junit.jupiter.api.io.TempDir java.nio.file.Path privateDir) throws Exception {
      withRbac(privateDir,(db,env,serviceKey)-> {
        RbacService service=new RbacService(db,env);
        User root=user(ROOT),operator=user(ADMIN),member=user(MEMBER);
        assertEquals(List.of("superadmin"),service.applicationUser(root).roles());
        var spoofedRoles=new User("entra",MEMBER,"Synthetic",null,List.of("sup","superadmin","admin","fin"),Json.map("tid",T),"fixture");
        assertEquals(List.of("reviewer"),service.applicationUser(spoofedRoles).roles());
        status(403,()->service.dashboard(spoofedRoles));
        assertEquals(List.of("superadmin"),service.managementRoles(root));
        assertEquals(List.of("admin"),service.managementRoles(operator));
        status(403,()->service.dashboard(member));
        var wrongTenant=new User("entra",ROOT,"Synthetic",null,List.of("sup"),Json.map("tid",OTHER),"fixture");
        status(403,()->service.dashboard(wrongTenant));
        var dashboard=Json.object(service.dashboard(root));assertTrue(Boolean.TRUE.equals(Json.object(dashboard.get("capabilities")).get("managePrivileged")));
        service.create(operator,"fixture","roles",form("code","maker","displayName","Maker"));
        service.create(operator,"fixture","groups",form("displayName","Local operations"));
        String local=Json.text(db.query("entra_access","SELECT id FROM rbac.groups WHERE source='LOCAL'").getFirst().get("id"));
        var workflow=new WorkflowRbacController(db,env,org.mockito.Mockito.mock(com.workbench.security.TokenVerifier.class));
        assertTrue(Json.objects(workflow.lookup(serviceKey,null,Json.map("action","groups"))).isEmpty());
        service.create(operator,"fixture","memberships",form("groupId",local,"userId",MEMBER));
        assertEquals(List.of("superadmin"),workflow.context("entra-"+T+"-"+ROOT).get("roles"));
        var selected=Json.objects(workflow.lookup(serviceKey,null,Json.map("action","groups","search","Local","page",0,"size",50)));
        assertEquals(local,Json.text(selected.getFirst().get("id")));assertEquals(1,((Number)selected.getFirst().get("memberCount")).intValue());
        var members=Json.objects(Json.object(workflow.lookup(serviceKey,null,Json.map("action","group","groupId",local))).get("members"));
        assertEquals("entra-"+T+"-"+MEMBER,members.getFirst().get("id"));
        String maker=Json.text(db.query("entra_access","SELECT id FROM rbac.roles WHERE code='maker'").getFirst().get("id"));
        service.create(operator,"fixture","assignments",form("roleId",maker,"targetType","GROUP","targetId",local,"effect","GRANT"));
        assertEquals(List.of("maker","reviewer"),service.applicationUser(member).roles());
        service.create(operator,"fixture","assignments",form("roleId",maker,"targetType","USER","targetId",MEMBER,"effect","DENY"));
        assertEquals(List.of("reviewer"),service.applicationUser(member).roles());
        assertTrue(Json.objects(service.roleCatalogue(member)).stream().anyMatch(role->"maker".equals(role.get("key"))));
        var effective=db.query("entra_access","SELECT to_json(role_codes) AS roles FROM rbac.resolve_user_access($1::uuid,$2::uuid)",T,MEMBER).getFirst();
        assertEquals(List.of("reviewer"),effective.get("roles"));
        String adminRole=Json.text(db.query("entra_access","SELECT id FROM rbac.roles WHERE code='admin'").getFirst().get("id"));
        status(403,()->service.create(operator,"fixture","assignments",form("roleId",adminRole,"targetType","USER","targetId",MEMBER,"effect","GRANT")));
        var adminRow=db.query("entra_access","SELECT * FROM rbac.roles WHERE code='admin'").getFirst();
        status(403,()->service.update(operator,"fixture","roles",adminRole,form("version",adminRow.get("updated_at"),"displayName","Changed","active",false)));
        status(403,()->service.create(operator,"fixture","memberships",form("groupId",local,"userId",ROOT)));
        db.update("entra_access","INSERT INTO rbac.groups(tenant_id,source,entra_object_id,display_name,group_types) VALUES($1::uuid,'ENTRA',gen_random_uuid(),'A Entra group',ARRAY['Unified'])",T);
        String entra=Json.text(db.query("entra_access","SELECT id FROM rbac.groups WHERE source='ENTRA'").getFirst().get("id"));
        // Filter source before paging/search, while retaining saved Entra references.
        assertEquals(local,Json.text(Json.objects(workflow.lookup(serviceKey,null,Json.map("action","groups","size",1))).getFirst().get("id")));
        assertTrue(Json.objects(workflow.lookup(serviceKey,null,Json.map("action","groups","page",1,"size",1))).isEmpty());
        assertTrue(Json.objects(workflow.lookup(serviceKey,null,Json.map("action","groups","search","Entra"))).isEmpty());
        assertEquals(entra,Json.text(Json.object(workflow.lookup(serviceKey,null,Json.map("action","group","groupId",entra))).get("id")));
        db.update("entra_access","UPDATE rbac.groups SET is_active=false WHERE id=$1::uuid",local);
        assertTrue(Json.objects(workflow.lookup(serviceKey,null,Json.map("action","groups"))).isEmpty());
        db.update("entra_access","UPDATE rbac.groups SET is_active=true WHERE id=$1::uuid",local);
        db.update("entra_access","UPDATE rbac.users SET account_enabled=false WHERE id=$1::uuid",MEMBER);
        assertTrue(Json.objects(workflow.lookup(serviceKey,null,Json.map("action","groups"))).isEmpty());
        db.update("entra_access","UPDATE rbac.users SET account_enabled=true WHERE id=$1::uuid",MEMBER);
        status(403,()->service.create(operator,"fixture","memberships",form("groupId",entra,"userId",MEMBER)));
        var rootAssignment=db.query("entra_access","SELECT * FROM rbac.role_assignments WHERE user_id=$1::uuid",ROOT).getFirst();
        status(409,()->service.remove(root,"fixture","assignments",Json.text(rootAssignment.get("id")),form("version",rootAssignment.get("updated_at"))));
        var group=db.query("entra_access","SELECT * FROM rbac.groups WHERE id=$1::uuid",local).getFirst();
        var edit=form("version",group.get("updated_at"),"displayName","Updated local","description","Fixture","active",true);
        service.update(operator,"fixture","groups",local,edit);
        status(409,()->service.update(operator,"fixture","groups",local,edit));
        status(400,()->service.list(root,"users","",0,25,"","",""));
        for(String type:List.of("users","groups","roles","memberships","assignments","audit")) {
          var result=Json.object(service.list(root,type,"",1,25,"","",""));assertFalse(Json.objects(result.get("items")).isEmpty(),type);
          var wire=Json.object(Json.decode(Json.encode(result)));
          if(type.equals("groups")) {
            var groups=Json.objects(wire.get("items"));
            assertEquals(List.of("Unified"),groups.stream().filter(g->"ENTRA".equals(g.get("source"))).findFirst().orElseThrow().get("group_types"));
            assertEquals(List.of(),groups.stream().filter(g->"LOCAL".equals(g.get("source"))).findFirst().orElseThrow().get("group_types"));
          }
        }
        assertEquals(1L,Json.object(service.list(root,"groups","",1,25,"","","LOCAL")).get("total"));
        assertFalse(db.query("entra_access","SELECT id FROM rbac.access_audit_events WHERE actor_object_id=$1::uuid AND change_reason='Synthetic test change'",ADMIN).isEmpty());
        String second="20000000-0000-0000-0000-000000000004",third="20000000-0000-0000-0000-000000000005";
        for(String oid:List.of(second,third)) db.update("entra_access","INSERT INTO rbac.users(tenant_id,id,entra_object_id,display_name,account_enabled) VALUES($1::uuid,$2::uuid,$2::uuid,'Bulk fixture',true)",T,oid);
        for(String nameLabel:List.of("Bulk first","Bulk second")) service.create(root,"bulk-groups","groups",noted("displayName",nameLabel));
        var groupIds=db.query("entra_access","SELECT id::text AS id FROM rbac.groups WHERE display_name LIKE 'Bulk%' ORDER BY display_name").stream().map(g->Json.text(g.get("id"))).toList();
        var bulkMembers=noted("groupIds",groupIds,"userIds",List.of(second,third));
        assertEquals(4,Json.object(service.create(root,"bulk-members","memberships",bulkMembers)).get("affected"));
        assertEquals(4L,db.query("entra_access","SELECT count(*) AS n FROM rbac.access_audit_events WHERE request_id='bulk-members' AND table_name='memberships' AND change_reason='Synthetic audit note'").getFirst().get("n"));
        var bulkAssignments=noted("roleId",maker,"targetType","USER","targetIds",List.of(second,third,second),"effect","GRANT");
        assertEquals(2,Json.object(service.create(root,"bulk-assignments","assignments",bulkAssignments)).get("affected"));
        assertEquals(2L,db.query("entra_access","SELECT count(*) AS n FROM rbac.role_assignments WHERE role_id=$1::uuid AND reason='Synthetic audit note'",maker).getFirst().get("n"));
        var reviewer=Json.text(db.query("entra_access","SELECT id FROM rbac.roles WHERE code='reviewer'").getFirst().get("id"));
        assertEquals(2,Json.object(service.create(root,"bulk-group-grants","assignments",noted("roleId",reviewer,"targetType","GROUP","targetIds",groupIds,"effect","GRANT","auditNote","Group review access"))).get("affected"));
        // A duplicate late in a batch rolls back its earlier writes and audit events.
        status(409,()->service.create(root,"rollback-duplicate","assignments",noted("roleId",maker,"targetType","USER","targetIds",List.of(ADMIN,second),"effect","GRANT")));
        assertTrue(db.query("entra_access","SELECT id FROM rbac.role_assignments WHERE role_id=$1::uuid AND user_id=$2::uuid",maker,ADMIN).isEmpty());
        assertTrue(db.query("entra_access","SELECT id FROM rbac.access_audit_events WHERE request_id='rollback-duplicate'").isEmpty());
        service.create(root,"noted-role","roles",noted("code","bulk","displayName","Bulk test"));
        String bulkRole=Json.text(db.query("entra_access","SELECT id FROM rbac.roles WHERE code='bulk'").getFirst().get("id"));
        status(403,()->service.create(operator,"rollback-protected","assignments",noted("roleId",bulkRole,"targetType","USER","targetIds",List.of(third,ROOT),"effect","GRANT")));
        assertTrue(db.query("entra_access","SELECT id FROM rbac.role_assignments WHERE role_id=$1::uuid",bulkRole).isEmpty());
        var versionBefore=db.query("entra_access","SELECT policy_version FROM rbac.sync_state WHERE tenant_id=$1::uuid",T).getFirst().get("policy_version");
        status(403,()->service.create(root,"rollback-entra","memberships",noted("groupIds",List.of(local,entra),"userIds",List.of(ADMIN))));
        assertTrue(db.query("entra_access","SELECT user_id FROM rbac.memberships WHERE group_id=$1::uuid AND user_id=$2::uuid",local,ADMIN).isEmpty());
        assertEquals(versionBefore,db.query("entra_access","SELECT policy_version FROM rbac.sync_state WHERE tenant_id=$1::uuid",T).getFirst().get("policy_version"));
        var suspended=db.query("entra_access","SELECT updated_at FROM rbac.users WHERE id=$1::uuid",second).getFirst();
        service.update(root,"noted-suspension","users",second,noted("version",suspended.get("updated_at"),"suspended",true));
        status(403,()->service.applicationUser(user(second)));
        assertEquals("Synthetic audit note",db.query("entra_access","SELECT suspension_reason FROM rbac.users WHERE id=$1::uuid",second).getFirst().get("suspension_reason"));
        var decision=db.query("entra_access","SELECT id,updated_at FROM rbac.role_assignments WHERE role_id=$1::uuid AND user_id=$2::uuid",maker,third).getFirst();
        service.update(root,"noted-edit","assignments",Json.text(decision.get("id")),noted("version",decision.get("updated_at"),"effect","DENY"));
        decision=db.query("entra_access","SELECT id,updated_at FROM rbac.role_assignments WHERE role_id=$1::uuid AND user_id=$2::uuid",maker,third).getFirst();
        service.remove(root,"noted-remove","assignments",Json.text(decision.get("id")),noted("version",decision.get("updated_at")));
        status(400,()->service.create(root,"invalid-bulk","assignments",noted("roleId",maker,"targetType","USER","targetIds",List.of(),"effect","GRANT")));
        var policyBefore=db.query("entra_access","SELECT policy_version FROM rbac.sync_state WHERE tenant_id=$1::uuid",T).getFirst().get("policy_version");
        for(String resource:List.of("groups","roles","memberships","assignments")) {
          var rejected=assertThrows(ApiException.class,()->service.create(root,"missing-note",resource,Json.map()));
          assertEquals(400,rejected.status);assertTrue(rejected.getMessage().contains("Audit Note"));
        }
        for(String resource:List.of("groups","roles","users","assignments")) {
          var rejected=assertThrows(ApiException.class,()->service.update(root,"blank-note",resource,ROOT,Json.map("version","2026-10-21T00:00:00Z","auditNote"," \t ")));
          assertEquals(400,rejected.status);assertTrue(rejected.getMessage().contains("Audit Note"));
        }
        for(String resource:List.of("memberships","assignments")) {
          var rejected=assertThrows(ApiException.class,()->service.remove(root,"blank-note",resource,ROOT,Json.map("version","2026-10-21T00:00:00Z","remarks","")));
          assertEquals(400,rejected.status);assertTrue(rejected.getMessage().contains("Audit Note"));
        }
        assertEquals(policyBefore,db.query("entra_access","SELECT policy_version FROM rbac.sync_state WHERE tenant_id=$1::uuid",T).getFirst().get("policy_version"));
        assertTrue(db.query("entra_access","SELECT id FROM rbac.access_audit_events WHERE request_id IN ('missing-note','blank-note')").isEmpty());
        db.update("entra_access","UPDATE rbac.sync_state SET last_successful_sync_at=now()-interval '31 hours' WHERE tenant_id=$1::uuid",T);
        status(403,()->service.dashboard(operator));
        status(403,()->service.applicationUser(root));
        status(403,()->service.applicationUser(spoofedRoles));
        db.update("entra_access","UPDATE rbac.sync_state SET enforce_directory_freshness=false WHERE tenant_id=$1::uuid",T);
        assertEquals(List.of("superadmin"),service.applicationUser(root).roles());
        assertEquals(List.of("reviewer"),service.applicationUser(spoofedRoles).roles());
        var sync=Json.object(Json.object(service.dashboard(operator)).get("sync"));
        assertEquals(false,sync.get("is_fresh"));assertEquals(false,sync.get("enforce_directory_freshness"));
        service.create(operator,"local-stale-policy","groups",noted("displayName","Local stale-data test"));
        db.update("entra_access","UPDATE rbac.sync_state SET enforce_directory_freshness=true WHERE tenant_id=$1::uuid",T);
        status(403,()->service.applicationUser(root));
        db.update("entra_access","UPDATE rbac.sync_state SET enforce_directory_freshness=false WHERE tenant_id=$1::uuid",T);
        status(403,()->service.applicationUser(user(second))); // Local suspension still blocks.
        status(403,()->service.applicationUser(user("20000000-0000-0000-0000-000000000099"))); // Unknown user.
        db.update("entra_access","UPDATE rbac.users SET account_enabled=false WHERE id=$1::uuid",MEMBER);
        status(403,()->service.applicationUser(member));
        db.update("entra_access","UPDATE rbac.users SET account_enabled=true,directory_deleted_at=now() WHERE id=$1::uuid",MEMBER);
        status(403,()->service.applicationUser(member));
        db.update("entra_access","UPDATE rbac.users SET directory_deleted_at=NULL WHERE id=$1::uuid",MEMBER);
        // Assignment expiry still applies with directory freshness enforcement off.
        db.update("entra_access","UPDATE rbac.role_assignments SET valid_from=now()-interval '2 hours',expires_at=now()-interval '1 hour' WHERE user_id=$1::uuid AND role_id=$2::uuid",MEMBER,reviewer);
        assertEquals(List.of(),service.applicationUser(member).roles());
        db.update("entra_access","UPDATE rbac.sync_state SET is_active=false WHERE tenant_id=$1::uuid",T);
        status(403,()->service.applicationUser(root));
        var bootstrap=new User("entra",ROOT,"Synthetic",null,List.of("sup"),Json.map("tid",T),"fixture");
        status(403,()->service.dashboard(bootstrap));
      });
  }
}
