package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.rbac.RbacService;
import com.workbench.security.*;
import com.workbench.shared.*;
import java.net.URI;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;
import org.springframework.mock.web.MockHttpServletRequest;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class WorkflowWatchesPostgresTest {
  @Test void subscriptionsArePersonalAuthorizedAndIdempotentAndReceiptsSurviveClear() throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));String[] credentials=uri.getUserInfo().split(":",2);
    String database="wb_watch_"+UUID.randomUUID().toString().replace("-","");
    String base="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    Path key=Files.createTempFile("watch-fixture-",".key");Files.writeString(key,"fixture_".repeat(6));
    Database db=null;
    try(Connection admin=DriverManager.getConnection(base+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("create database \""+database+"\"");
      try {
        StandardEnvironment environment=new StandardEnvironment();environment.getPropertySources().addFirst(new MapPropertySource("fixture",Json.map(
            "MASTER_SEARCH_STORE_URL","postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+database,
            "CASE_NOTIFICATIONS_KEY_FILE",key.toString())));
        Env env=new Env(environment);db=new Database(env);
        db.update("notifications",Resources.text("sql/workflow-watches.sql"));
        Notifications inbox=new Notifications(db,new ModuleRegistry(env));WorkflowWatches watches=new WorkflowWatches(db,inbox,new RbacService(db,env));
        NotificationController security=new NotificationController(inbox,env,null,null);
        WorkflowWatchController controller=new WorkflowWatchController(watches,security);
        User alice=user("alice","superadmin"),bob=user("bob","superadmin"),denied=user("alice","tr");UUID workflow=UUID.randomUUID();
        MockHttpServletRequest request=new MockHttpServletRequest();request.setAttribute("user",alice);
        controller.put(workflow,Json.map("watching",true,"recipientKey",bob.ownerKey()),request);
        watches.set(alice,workflow,true);
        assertEquals(true,Json.object(watches.get(alice,workflow)).get("watching"));
        assertEquals(false,Json.object(watches.get(bob,workflow)).get("watching"));
        assertThrows(ApiException.class,()->watches.get(denied,workflow));
        Map<String,Object> event=Json.map("eventId",UUID.randomUUID().toString(),"workflowId",workflow.toString(),"workflowName","Fixture workflow", "draftVersion",2,"reviewRevision",1,"createdAt",Instant.now().plusSeconds(1).toString());
        MockHttpServletRequest internal=new MockHttpServletRequest();
        assertThrows(ApiException.class,()->controller.receive(event,internal));
        internal.addHeader("X-Case-Notification-Key",Files.readString(key));
        assertEquals(1,Json.object(controller.receive(event,internal)).get("createdCount"));
        assertEquals(0,watches.receive(event));
        assertEquals(1,Json.array(inbox.list(alice,30,0)).size());assertEquals(0,Json.array(inbox.list(bob,30,0)).size());
        assertEquals(0,Json.array(inbox.list(denied,30,0)).size());
        assertEquals(0,Json.object(inbox.summary(denied)).get("unreadCount"));
        assertEquals(0,inbox.markAll(denied));
        assertEquals(0,inbox.clear(denied));
        assertEquals(1,inbox.markAll(alice));
        inbox.clear(alice);assertEquals(0,watches.receive(event));assertEquals(0,Json.array(inbox.list(alice,30,0)).size());
        watches.set(alice,workflow,false);event.put("eventId",UUID.randomUUID().toString());assertEquals(0,watches.receive(event));
        watches.set(bob,workflow,true);assertEquals(0,watches.receive(event));
        Map<String,Object> oldEvent=new LinkedHashMap<>(event);oldEvent.put("eventId",UUID.randomUUID().toString());oldEvent.put("createdAt",Instant.now().minusSeconds(3600).toString());
        assertEquals(0,watches.receive(oldEvent));
        event.put("eventId",UUID.randomUUID().toString());event.put("createdAt",Instant.now().plusSeconds(1).toString());assertEquals(1,watches.receive(event));
        request.setAttribute("user",bob);controller.put(workflow,Json.map("watching",false),request);
        assertEquals(false,Json.object(watches.get(bob,workflow)).get("watching"));
      } finally {
        if(db!=null) db.close();
        admin.createStatement().execute("drop database \""+database+"\" with (force)");
      }
    } finally {Files.deleteIfExists(key);}
  }
  private User user(String id,String role) {return new User("fixture",id,"Fixture User","fixture@example.invalid",List.of(role),Json.map(),id);}
}
