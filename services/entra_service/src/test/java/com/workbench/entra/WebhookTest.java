package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

class WebhookTest {
  @Test void groupDeltaIncludesMembershipTracking() {
    assertTrue(GraphClient.baselineUrl("groups",GraphClient.GROUP_FIELDS).endsWith(",members"));
    assertFalse(GraphClient.baselineUrl("users",GraphClient.USER_FIELDS).contains(",members"));
  }
  @TempDir Path temp;
  static final String TENANT="10000000-0000-0000-0000-000000000001",SUB="20000000-0000-0000-0000-000000000001";
  @Test void validatedNotificationsAreDurablyQueuedBeforeAcknowledgementAndLifecycleRequestsRenewal()throws Exception {
    var settings=mock(Settings.class);var graph=mock(GraphClient.class);var db=mock(JdbcTemplate.class);var worker=mock(DirectoryWorker.class);
    var secret=temp.resolve("state.key");Files.writeString(secret,"synthetic-client-state-long-enough");
    when(settings.flag("ENTRA_WEBHOOK_ENABLED")).thenReturn(true);when(settings.get("ENTRA_WEBHOOK_CLIENT_STATE_FILE","")).thenReturn(secret.toString());when(graph.tenant()).thenReturn(TENANT);
    when(db.queryForMap(anyString(),eq(TENANT))).thenReturn(Map.of("graph_subscriptions","{\"users\":{\"id\":\""+SUB+"\"}}"));
    var controller=new DirectoryController(settings,graph,db,worker);
    assertEquals("validation <literal>",controller.notification(TENANT,"validation <literal>",null).getBody());verifyNoInteractions(db);
    var notification=Map.of("tenantId",TENANT,"subscriptionId",SUB,"clientState","synthetic-client-state-long-enough","lifecycleEvent","reauthorizationRequired");
    assertEquals(202,controller.notification(TENANT,null,GraphClient.JSON.writeValueAsString(Map.of("value",List.of(notification)))).getStatusCode().value());
    verify(db).update(contains("sync_requested_version=sync_requested_version+1"),eq(TENANT));verify(worker).renewSoon();
    reset(db);when(db.queryForMap(anyString(),eq(TENANT))).thenReturn(Map.of("graph_subscriptions","{\"users\":{\"id\":\""+SUB+"\"}}"));
    var forged=new LinkedHashMap<>(notification);forged.put("clientState","wrong");
    assertEquals(403,controller.notification(TENANT,null,GraphClient.JSON.writeValueAsString(Map.of("value",List.of(notification,forged)))).getStatusCode().value());
    verify(db,never()).update(anyString(),any(Object[].class));
  }
  @Test void subscriptionRenewalIsResourceWideAndKeepsCreationAndDeletionCoverage()throws Exception {
    var settings=mock(Settings.class);var graph=mock(GraphClient.class);var db=mock(JdbcTemplate.class);var publisher=mock(DirectoryPublisher.class);
    var secret=temp.resolve("state.key");Files.writeString(secret,"synthetic-client-state-long-enough");
    when(settings.get("ENTRA_WEBHOOK_URL","")).thenReturn("https://workbench.example/api/entra-sync/notifications/"+TENANT);
    when(settings.get("ENTRA_WEBHOOK_CLIENT_STATE_FILE","")).thenReturn(secret.toString());
    when(graph.request(eq("POST"),eq("https://graph.microsoft.com/v1.0/subscriptions"),anyMap())).thenAnswer(invocation->{
      Map<String,Object> body=invocation.getArgument(2);assertEquals("updated,deleted",body.get("changeType"));
      assertTrue(Set.of("users","groups").contains(body.get("resource")));
      return Map.of("id",UUID.randomUUID().toString(),"expirationDateTime",java.time.Instant.now().plusSeconds(172800).toString());
    });
    var worker=new DirectoryWorker(settings,mock(javax.sql.DataSource.class),graph,publisher);
    worker.subscriptions(db,TENANT,Map.of("graph_subscriptions","{}"));
    verify(graph,times(2)).request(eq("POST"),eq("https://graph.microsoft.com/v1.0/subscriptions"),anyMap());
    verify(db,times(2)).update(contains("graph_subscriptions="),anyString(),eq(TENANT));
  }
  @Test void lifecycleForcesRenewalOfUnexpiredSubscriptionsAndDoesNotLoseConcurrentRequests()throws Exception {
    var settings=mock(Settings.class);var graph=mock(GraphClient.class);var db=mock(JdbcTemplate.class);
    var secret=temp.resolve("state.key");Files.writeString(secret,"synthetic-client-state-long-enough");
    when(settings.get("ENTRA_WEBHOOK_URL","")).thenReturn("https://workbench.example/notifications");
    when(settings.get("ENTRA_WEBHOOK_CLIENT_STATE_FILE","")).thenReturn(secret.toString());
    String expiry=java.time.Instant.now().plusSeconds(172800).toString();
    var state=Map.<String,Object>of("graph_subscriptions",GraphClient.JSON.writeValueAsString(Map.of("users",Map.of("id",SUB,"expiresAt",expiry),"groups",Map.of("id",SUB,"expiresAt",expiry))));
    var worker=new DirectoryWorker(settings,mock(javax.sql.DataSource.class),graph,mock(DirectoryPublisher.class));
    worker.subscriptions(db,TENANT,state);verifyNoInteractions(graph);
    when(graph.request(eq("PATCH"),anyString(),anyMap())).thenAnswer(invocation->{worker.renewSoon();return Map.of("id",SUB,"expirationDateTime",expiry);});
    worker.renewSoon();worker.subscriptions(db,TENANT,state);
    verify(graph,times(2)).request(eq("PATCH"),anyString(),anyMap());
    worker.subscriptions(db,TENANT,state);
    verify(graph,times(4)).request(eq("PATCH"),anyString(),anyMap());
  }
}
