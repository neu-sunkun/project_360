package com.workbench.servicebridge;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.workbench.notification.*;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;

class CdbExportNotificationTest {
 @Test void allCdbFamiliesPublishToSharedInboxForTheStoredOwnerThroughTheVerifiedCallback(){
  var database=mock(Database.class);var registry=mock(ModuleRegistry.class);when(registry.all()).thenReturn(List.of(Json.map("key","inhouse-systems","path","/clients/inhouse-systems")));
  var remote=mock(InboxServiceClient.class);when(remote.call(eq("publish"),any())).thenReturn(Json.map("created",true));var beans=new StaticListableBeanFactory();beans.addBean("inbox",remote);
  // Notifications' remote wiring is package-private, so use Spring's normal property injection.
  var notifications=new Notifications(database,registry);org.springframework.test.util.ReflectionTestUtils.invokeMethod(notifications,"remote",beans.getBeanProvider(InboxServiceClient.class));
  var channel=mock(ServiceChannel.class);var controller=new FeatureEventController(channel,notifications);var request=new MockHttpServletRequest("POST","/internal/features/export-notification");
  String id="00000000-0000-4000-8000-000000000001";
  for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub")){
   var job=Json.map("id",id,"report_key","cdb-history","row_count",2,"spec",Json.map("type",type),"principal",Json.map("provider","fixture","oid","owner","roles",List.of("reviewer")),"recipient","forged","targetPath","https://invalid.example");var message=ClientNotificationMessages.export(job);
   assertEquals(Json.map("provider","fixture","oid","owner"),message.get("recipient"));assertEquals("inhouse-systems",message.get("source"));assertEquals("cdb-export-completed",message.get("eventType"));assertEquals(id,message.get("eventId"));assertEquals("/clients/inhouse-systems/cdb/"+type+"/reports/exports/"+id,message.get("targetPath"));controller.exported(job,request);verify(remote).call("publish",message);
  }
  verify(channel,times(6)).verify(request);verifyNoInteractions(database);verify(remote,never()).call(eq("enqueue-client"),any());
  assertThrows(IllegalArgumentException.class,()->ClientNotificationMessages.export(Json.map("id",id,"report_key","cdb-history","spec",Json.map("type","invalid"))));
 }
}
