package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.shared.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class InboxRevisionReconcilerTest {
  final InboxServiceClient service=mock(InboxServiceClient.class);
  final Notifications inbox=new Notifications(null,null);
  final Env env=new Env(new MockEnvironment());

  @Test void onlyConnectedUniqueOwnersAreCheckedAndOnlyChangedRevisionsRefresh() {
    var alice=new AtomicInteger();var secondTab=new AtomicInteger();var bob=new AtomicInteger();
    var remove=inbox.subscribe("fixture:bob",bob::incrementAndGet);remove.run();
    var first=inbox.subscribe("fixture:alice",alice::incrementAndGet);
    var second=inbox.subscribe("fixture:alice",secondTab::incrementAndGet);
    when(service.call("revisions",Map.of("owners",List.of("fixture:alice"))))
      .thenReturn(Map.of("revisions",Map.of("fixture:alice",0)))
      .thenReturn(Map.of("revisions",Map.of("fixture:alice",0)))
      .thenReturn(Map.of("revisions",Map.of("fixture:alice",2)));
    var check=new InboxRevisionReconciler(service,inbox,env);
    try {
      check.reconcile();check.reconcile();
      assertEquals(1,alice.get());assertEquals(1,secondTab.get());assertEquals(0,bob.get());
      check.reconcile();assertEquals(2,alice.get());assertEquals(2,secondTab.get());
      first.run();second.run();check.reconcile();assertTrue(check.seen.isEmpty());
      verify(service,times(3)).call("revisions",Map.of("owners",List.of("fixture:alice")));
      verifyNoMoreInteractions(service);
    } finally {check.close();}
  }

  @Test void missedSignalsAreRecoveredAndFailedChecksNeverAdvanceTheRevision() {
    var reads=new AtomicInteger();inbox.subscribe("fixture:alice",reads::incrementAndGet);
    when(service.call(anyString(),any()))
      .thenReturn(Map.of("revisions",Map.of("fixture:alice",1)))
      .thenThrow(new ApiException(503,"Synthetic fixture outage"))
      .thenReturn(Map.of("revisions",Map.of("fixture:alice",3)));
    var check=new InboxRevisionReconciler(service,inbox,env);
    try {
      check.reconcile();assertEquals(1,reads.get());
      assertThrows(ApiException.class,check::reconcile);assertEquals(1L,check.seen.get("fixture:alice"));
      check.reconcile();assertEquals(2,reads.get());assertEquals(3L,check.seen.get("fixture:alice"));
    } finally {check.close();}
  }

  @Test void invalidOrIncompleteBatchesCauseNoPartialRefreshOrCheckpoint() {
    var reads=new AtomicInteger();inbox.subscribe("fixture:alice",reads::incrementAndGet);inbox.subscribe("fixture:bob",reads::incrementAndGet);
    when(service.call(anyString(),any()))
      .thenReturn(Map.of("revisions",Map.of("fixture:alice",1)))
      .thenReturn(Map.of("revisions",Map.of("fixture:alice",1,"fixture:bob",-1)))
      .thenReturn(Map.of("revisions",Map.of("fixture:alice",1,"fixture:bob",1.5)));
    var check=new InboxRevisionReconciler(service,inbox,env);
    try {
      for(int i=0;i<3;i++)assertThrows(IllegalStateException.class,check::reconcile);
      assertEquals(0,reads.get());assertTrue(check.seen.isEmpty());
    } finally {check.close();}
  }

  @Test void checksAreBatchedAtTwoHundredOwnersRatherThanPerTab() {
    var reads=new AtomicInteger();
    for(int i=0;i<405;i++)inbox.subscribe("fixture:user-"+i,reads::incrementAndGet);
    when(service.call(eq("revisions"),any())).thenAnswer(call -> {
      var owners=Json.array(Json.object(call.getArgument(1)).get("owners"));
      assertTrue(owners.size()<=200);
      var result=new LinkedHashMap<String,Object>();owners.forEach(owner -> result.put(owner.toString(),1L));
      return Map.of("revisions",result);
    });
    var check=new InboxRevisionReconciler(service,inbox,env);
    try {
      check.reconcile();check.reconcile();assertEquals(405,reads.get());
      verify(service,times(6)).call(eq("revisions"),any());
    } finally {check.close();}
  }

  @Test void slowChecksDoNotOverlapOrRunOnTheSchedulingThread() throws Exception {
    inbox.subscribe("fixture:alice",() -> {});
    var started=new CountDownLatch(1);var release=new CountDownLatch(1);
    when(service.call(anyString(),any())).thenAnswer(call -> {
      started.countDown();assertTrue(release.await(3,TimeUnit.SECONDS));
      return Map.of("revisions",Map.of("fixture:alice",1));
    });
    var check=new InboxRevisionReconciler(service,inbox,env);check.nextCheck=0;
    try {
      check.tick();assertTrue(started.await(2,TimeUnit.SECONDS));
      check.tick();verify(service,times(1)).call(anyString(),any());
      release.countDown();NotificationSignalsTest.await(() -> !check.busy.get());
    } finally {release.countDown();check.close();}
  }
}
