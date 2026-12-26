package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.rbac.RbacService;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

class InboxServiceClientTest {
  @Test void sharedServiceOwnsReadsWritesAndSubscriptionsWithoutGatewaySql() {
    Database database=mock(Database.class);
    ModuleRegistry registry=mock(ModuleRegistry.class);
    var modules=List.of(Json.map("key","admin-workflows","path","/workflow/workflows"),Json.map("key","master-search","path","/clients/master-search"));
    when(registry.all()).thenReturn(modules);when(registry.all(any(User.class))).thenReturn(modules);
    InboxServiceClient service=mock(InboxServiceClient.class);
    var beans=new DefaultListableBeanFactory();beans.registerSingleton("service",service);
    var inbox=new Notifications(database,registry);inbox.remote(beans.getBeanProvider(InboxServiceClient.class));
    User alice=new User("fixture","alice","Alice","fixture@example.invalid",List.of(),Map.of(),"fixture");
    when(service.call(eq("summary"),any())).thenReturn(Json.map("unreadCount",2,"items",List.of()));
    when(service.call(eq("clear"),any())).thenReturn(2);
    when(service.call(eq("mark-all"),any())).thenReturn(2);
    when(service.call(eq("batch"),any())).thenReturn(1);
    when(service.call(eq("workflow-event"),any())).thenReturn(1);
    when(service.call(eq("enqueue-client"),any())).thenReturn(1);
    var event=Json.map("recipient",Json.map("provider","fixture","oid","alice"),"source","master-search","eventType","export-completed",
      "eventId","fixture-export","title","CSV export ready","preview","Ready","targetPath","/clients/master-search/exports/fixture-export");
    assertEquals(1,inbox.receiveClient(event));verify(service).call("enqueue-client",event);
    assertEquals(2,Json.object(inbox.summary(alice)).get("unreadCount"));
    inbox.list(alice,30,0);assertEquals(2,inbox.clear(alice));assertEquals(2,inbox.markAll(alice));
    inbox.mark(alice,UUID.randomUUID().toString());assertEquals(1,inbox.cases(List.of(Map.of())));
    var watches=new WorkflowWatches(database,inbox,mock(RbacService.class));
    UUID id=UUID.randomUUID();watches.get(alice,id);watches.set(alice,id,true);assertEquals(1,watches.receive(Map.of()));
    verify(service).call("summary",Json.map("owner","fixture:alice","review",true,
        "publishWorkflows",false,"publishDecisions",false));
    when(service.call(eq("summary"),any())).thenThrow(new ApiException(503,"fixture unavailable"));
    assertThrows(ApiException.class,()->inbox.summary(alice));
    verifyNoInteractions(database);
  }
}
