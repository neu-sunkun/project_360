package com.workbench.notification;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;
import org.springframework.mock.web.MockHttpServletRequest;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class DelegationIntakePostgresTest {
 @Test void privateTenantScopedIntakeIsIdempotentAndClearRetainsReceipts() throws Exception {
  URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));String[] credentials=uri.getUserInfo().split(":",2);
  String database="wb_delegation_"+UUID.randomUUID().toString().replace("-","");
  String base="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
  Path key=Files.createTempFile("delegation-fixture-",".key");Files.writeString(key,"fixture_".repeat(6));
  Database db=null;
  try(Connection admin=DriverManager.getConnection(base+"postgres",credentials[0],credentials[1])) {
   admin.createStatement().execute("create database \""+database+"\"");
   try {
    String tenant="11111111-1111-1111-1111-111111111111",oid="22222222-2222-2222-2222-222222222222";
    StandardEnvironment environment=new StandardEnvironment();environment.getPropertySources().addFirst(new MapPropertySource("fixture",Json.map(
     "MASTER_SEARCH_STORE_URL","postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+database,
     "CASE_NOTIFICATIONS_KEY_FILE",key.toString(),"ENTRA_TENANT_ID",tenant)));
    Env env=new Env(environment);db=new Database(env);Notifications inbox=new Notifications(db,new ModuleRegistry(env));
    NotificationController controller=new NotificationController(inbox,env,null,null);
    User user=new User("entra",oid,"Fixture User","fixture@example.invalid",List.of(),Json.map(),oid);
    Map<String,Object> event=Json.map("eventId",UUID.randomUUID().toString(),"recipientId","entra-"+tenant+"-"+oid,"title","Fixture cover changed","preview","Fixture operational notice");
    MockHttpServletRequest request=new MockHttpServletRequest();
    assertThrows(ApiException.class,()->controller.delegation(Json.map("events",List.of(event)),request));
    request.addHeader("X-Case-Notification-Key",Files.readString(key));
    assertEquals(201,controller.delegation(Json.map("events",List.of(event)),request).getStatusCode().value());
    assertEquals(200,controller.delegation(Json.map("events",List.of(event)),request).getStatusCode().value());
    assertEquals(1,Json.array(inbox.list(user,30,0)).size());
    User stranger=new User("entra",UUID.randomUUID().toString(),"Other Fixture","other@example.invalid",List.of(),Json.map(),"other");
    assertEquals(0,Json.array(inbox.list(stranger,30,0)).size());
    inbox.clear(user);controller.delegation(Json.map("events",List.of(event)),request);
    assertEquals(0,Json.array(inbox.list(user,30,0)).size());
    event.put("recipientId","entra-33333333-3333-3333-3333-333333333333-"+oid);
    assertThrows(ApiException.class,()->controller.delegation(Json.map("events",List.of(event)),request));
   } finally {if(db!=null)db.close();admin.createStatement().execute("drop database \""+database+"\" with (force)");}
  } finally {Files.deleteIfExists(key);}
 }
}
