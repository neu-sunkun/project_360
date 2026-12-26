package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

import com.workbench.rbac.RbacService;
import com.workbench.security.*;
import com.workbench.shared.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class NotificationSignalsTest {
  @Test void openStreamSkipsTransientRbacFailureRefreshesRolesAndClosesOnDenial() throws Exception {
    var inbox = mock(Notifications.class);
    var sessions = mock(Sessions.class);
    var rbac = mock(RbacService.class);
    var signal = new AtomicReference<Runnable>();
    var user = new User("entra", "alice", "Fixture", null, List.of("workflow-publisher"), Map.of(), "fixture");
    var revoked = new User("entra", "alice", "Fixture", null, List.of("workflow-editor"), Map.of(), "fixture");
    when(sessions.read("fixture")).thenReturn(Map.of());
    when(sessions.valid(any(), eq(user))).thenReturn(true);
    when(rbac.applicationUser(user)).thenThrow(new ApiException(503, "Synthetic unavailable RBAC"))
        .thenReturn(revoked).thenThrow(new ApiException(403, "Synthetic disabled account"));
    when(inbox.subscribe(eq(user.ownerKey()), any())).thenAnswer(call -> {
      signal.set(call.getArgument(1));
      return (Runnable) () -> {};
    });
    when(inbox.summary(user)).thenReturn(Json.map("unreadCount", 1));
    when(inbox.summary(revoked)).thenReturn(Json.map("unreadCount", 0));
    var scheduler = new ManualHeartbeatScheduler() {
      @Override public void execute(Runnable command) { command.run(); }
    };
    var controller = new NotificationController(inbox, new Env(new StandardEnvironment()), null, sessions, scheduler);
    controller.rbac(rbac);
    try {
      var stream = MockMvcBuilders.standaloneSetup(controller).build().perform(
          get("/api/notifications/stream").requestAttr("user", user)
              .requestAttr("session", Json.map("sessionId", "fixture")))
          .andExpect(request().asyncStarted()).andReturn();
      signal.get().run();
      assertEquals(1, controller.streams.size());
      verify(inbox, times(1)).summary(any());
      signal.get().run();
      await(() -> stream.getResponse().getContentAsString().contains("\"unreadCount\":0"));
      signal.get().run();
      assertTrue(controller.streams.isEmpty());
      verify(inbox, times(2)).summary(any());
      verify(inbox).summary(user);
      verify(inbox).summary(revoked);
    } finally {
      controller.stop();
    }
  }

  @Test
  void signalsArePersonalUnsubscribableAndDoNotDependOnAnAvailableBrowser() {
    Notifications notifications = new Notifications(null, null);
    AtomicInteger alice = new AtomicInteger(), bob = new AtomicInteger();
    Runnable remove = notifications.subscribe("entra:alice", alice::incrementAndGet);
    notifications.subscribe("entra:bob", bob::incrementAndGet);
    notifications.subscribe(
        "entra:alice",
        () -> {
          throw new IllegalStateException("closed browser");
        });
    notifications.changed("entra:alice");
    assertEquals(1, alice.get());
    assertEquals(0, bob.get());
    remove.run();
    remove.run();
    notifications.changed("entra:alice");
    assertEquals(1, alice.get());
  }

  @Test
  void clientCommitPushesWithoutWaitingForAHeartbeat() throws Exception {
    Notifications inbox = mock(Notifications.class);
    Sessions sessions = mock(Sessions.class);
    AtomicInteger count = new AtomicInteger(), removed = new AtomicInteger();
    AtomicReference<Runnable> signal = new AtomicReference<>();
    when(inbox.summary(any()))
        .thenAnswer(call -> Json.map("unreadCount", count.get(), "items", List.of()));
    when(inbox.subscribe(eq("bypass:alice"), any()))
        .thenAnswer(
            call -> {
              signal.set(call.getArgument(1));
              return (Runnable) removed::incrementAndGet;
            });
    NotificationController controller =
        new NotificationController(inbox, new Env(new StandardEnvironment()), null, sessions);
    try {
      User user =
          new User(
              "bypass",
              "alice",
              "Fixture",
              "fixture@example.invalid",
              List.of("sup"),
              Map.of(),
              "fixture");
      MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
      MvcResult stream =
          mvc.perform(
                  get("/api/notifications/stream")
                      .requestAttr("user", user)
                      .requestAttr("session", Json.map("sessionId", "fixture")))
              .andExpect(request().asyncStarted())
              .andReturn();
      await(
          () ->
              signal.get() != null
                  && stream.getResponse().getContentAsString().contains("\"unreadCount\":0"));
      count.set(3);
      signal.get().run();
      await(() -> stream.getResponse().getContentAsString().contains("\"unreadCount\":3"));
      assertEquals("no-store, no-transform", stream.getResponse().getHeader("Cache-Control"));
      verifyNoInteractions(sessions); // bypass fixture only; real sessions are checked below.
      controller.stop();
      assertEquals(1, removed.get());
      assertTrue(controller.streams.isEmpty());
    } finally {
      controller.stop();
    }
  }

  @Test
  void eventDrivenDeliveryStillChecksSessionRevocationAndUnsubscribes() throws Exception {
    Notifications inbox = mock(Notifications.class);
    Sessions sessions = mock(Sessions.class);
    AtomicReference<Runnable> signal = new AtomicReference<>();
    AtomicBoolean valid = new AtomicBoolean(true);
    AtomicInteger removed = new AtomicInteger();
    when(inbox.summary(any())).thenReturn(Json.map("unreadCount", 0, "items", List.of()));
    when(inbox.subscribe(eq("entra:alice"), any()))
        .thenAnswer(
            call -> {
              signal.set(call.getArgument(1));
              return (Runnable) removed::incrementAndGet;
            });
    when(sessions.valid(any(), any())).thenAnswer(call -> valid.get());
    when(sessions.read("fixture")).thenReturn(Map.of());
    User user =
        new User(
            "entra",
            "alice",
            "Fixture",
            "fixture@example.invalid",
            List.of("sup"),
            Json.map("exp", Instant.now().plusSeconds(600)),
            "fixture");
    NotificationController controller =
        new NotificationController(inbox, new Env(new StandardEnvironment()), null, sessions);
    try {
      MvcResult stream =
          MockMvcBuilders.standaloneSetup(controller)
              .build()
              .perform(
                  get("/api/notifications/stream")
                      .requestAttr("user", user)
                      .requestAttr("session", Json.map("sessionId", "fixture")))
              .andExpect(request().asyncStarted())
              .andReturn();
      await(() -> signal.get() != null);
      valid.set(false);
      signal.get().run();
      await(() -> stream.getResponse().getContentAsString().contains("event:session-expired"));
      await(() -> removed.get() == 1);
      assertTrue(controller.streams.isEmpty());
    } finally {
      controller.stop();
    }
  }

  interface Check {
    boolean ready() throws Exception;
  }

  @Test
  void signalDuringAnInflightRefreshIsNotLost() throws Exception {
    Notifications inbox = mock(Notifications.class);
    AtomicReference<Runnable> signal = new AtomicReference<>();
    AtomicInteger reads = new AtomicInteger(), count = new AtomicInteger();
    var entered = new java.util.concurrent.CountDownLatch(1);
    var release = new java.util.concurrent.CountDownLatch(1);
    when(inbox.summary(any())).thenAnswer(call -> {
      int snapshot = count.get();
      if (reads.incrementAndGet() == 2) {
        entered.countDown();
        assertTrue(release.await(2, java.util.concurrent.TimeUnit.SECONDS));
      }
      return Json.map("unreadCount", snapshot, "items", List.of());
    });
    when(inbox.subscribe(eq("bypass:alice"), any())).thenAnswer(call -> {
      signal.set(call.getArgument(1)); return (Runnable) () -> {};
    });
    var controller = new NotificationController(inbox, new Env(new StandardEnvironment()), null, null);
    try {
      var user = new User("bypass", "alice", "Fixture", "fixture@example.invalid", List.of(), Map.of(), "fixture");
      var stream = MockMvcBuilders.standaloneSetup(controller).build().perform(
          get("/api/notifications/stream").requestAttr("user", user)
              .requestAttr("session", Json.map("sessionId", "fixture"))).andReturn();
      await(() -> signal.get() != null && reads.get() == 1
          && stream.getResponse().getContentAsString().contains("\"unreadCount\":0"));
      signal.get().run();
      assertTrue(entered.await(1, java.util.concurrent.TimeUnit.SECONDS));
      count.set(3);
      signal.get().run();
      release.countDown();
      await(() -> stream.getResponse().getContentAsString().contains("\"unreadCount\":3"));
    } finally { release.countDown(); controller.stop(); }
  }

  @Test
  void twentySecondHeartbeatsCheckSessionWithoutReadingSummary() throws Exception {
    var inbox = mock(Notifications.class);
    var sessions = mock(Sessions.class);
    var scheduler = new ManualHeartbeatScheduler();
    var user = new User("entra", "alice", "Fixture", null, List.of(),
        Json.map("exp", Instant.now().plusSeconds(600)), "fixture");
    when(inbox.summary(any())).thenReturn(Json.map("unreadCount", 0, "items", List.of()));
    when(inbox.subscribe(anyString(), any())).thenReturn(() -> {});
    when(sessions.read("fixture")).thenReturn(Map.of());
    when(sessions.valid(any(), eq(user))).thenReturn(true);
    var controller = new NotificationController(inbox, new Env(new StandardEnvironment()), null, sessions, scheduler);
    try {
      var stream = MockMvcBuilders.standaloneSetup(controller).build().perform(
          get("/api/notifications/stream").requestAttr("user", user)
              .requestAttr("session", Json.map("sessionId", "fixture"))).andReturn();
      await(() -> stream.getResponse().getContentAsString().contains("\"unreadCount\":0"));
      verify(inbox, times(1)).summary(user);
      clearInvocations(inbox, sessions);
      for (int index = 0; index < 3; index++) scheduler.heartbeat.run();
      assertTrue(stream.getResponse().getContentAsString().contains(":heartbeat"));
      verifyNoInteractions(inbox);
      verify(sessions, times(3)).read("fixture");
      verify(sessions, times(3)).valid(any(), eq(user));
      verifyNoMoreInteractions(sessions);
    } finally { controller.stop(); }
  }

  @Test
  void changeDuringTheFirstReadIsRetainedAfterSubscription() throws Exception {
    var inbox = mock(Notifications.class);
    var signal = new AtomicReference<Runnable>();
    var reads = new AtomicInteger();
    when(inbox.subscribe(anyString(), any())).thenAnswer(call -> {
      signal.set(call.getArgument(1)); return (Runnable) () -> {};
    });
    when(inbox.summary(any())).thenAnswer(call -> {
      if (reads.incrementAndGet() == 1) {
        assertNotNull(signal.get(), "subscribe before reading the initial snapshot");
        signal.get().run();
        return Json.map("unreadCount", 0, "items", List.of());
      }
      return Json.map("unreadCount", 3, "items", List.of());
    });
    var user = new User("bypass", "alice", "Fixture", null, List.of(), Map.of(), "fixture");
    var controller = new NotificationController(inbox, new Env(new StandardEnvironment()), null, null);
    try {
      var stream = MockMvcBuilders.standaloneSetup(controller).build().perform(
          get("/api/notifications/stream").requestAttr("user", user)
              .requestAttr("session", Json.map("sessionId", "fixture"))).andReturn();
      await(() -> stream.getResponse().getContentAsString().contains("\"unreadCount\":3"));
      assertEquals(2, reads.get());
    } finally { controller.stop(); }
  }

  @Test
  void initialInboxFailureUnsubscribesAndRetainsTheHttpError() {
    var inbox = mock(Notifications.class);
    var removed = new AtomicInteger();
    when(inbox.subscribe(anyString(), any())).thenReturn(removed::incrementAndGet);
    when(inbox.summary(any())).thenThrow(new ApiException(503, "Synthetic unavailable inbox"));
    var request = new org.springframework.mock.web.MockHttpServletRequest();
    request.setAttribute("user", new User("bypass", "alice", "Fixture", null, List.of(), Map.of(), "fixture"));
    request.setAttribute("session", Json.map("sessionId", "fixture"));
    var controller = new NotificationController(inbox, new Env(new StandardEnvironment()), null, null);
    try {
      assertEquals(503, assertThrows(ApiException.class, () -> controller.stream(request,
          new org.springframework.mock.web.MockHttpServletResponse())).status);
      assertEquals(1, removed.get());
      assertTrue(controller.streams.isEmpty());
    } finally { controller.stop(); }
  }

  @Test
  void heartbeatClosesRevokedIdleSessionWithoutFetchingItsInbox() throws Exception {
    var inbox = mock(Notifications.class);
    var sessions = mock(Sessions.class);
    var scheduler = new ManualHeartbeatScheduler();
    var valid = new AtomicBoolean(true);
    var removed = new AtomicInteger();
    when(inbox.summary(any())).thenReturn(Json.map("unreadCount", 0, "items", List.of()));
    when(inbox.subscribe(anyString(), any())).thenReturn(removed::incrementAndGet);
    when(sessions.read("fixture")).thenReturn(Map.of());
    when(sessions.valid(any(), any())).thenAnswer(call -> valid.get());
    var user = new User("entra", "alice", "Fixture", null, List.of(),
        Json.map("exp", Instant.now().plusSeconds(600)), "fixture");
    var controller = new NotificationController(inbox, new Env(new StandardEnvironment()), null, sessions, scheduler);
    try {
      var stream = MockMvcBuilders.standaloneSetup(controller).build().perform(
          get("/api/notifications/stream").requestAttr("user", user)
              .requestAttr("session", Json.map("sessionId", "fixture"))).andReturn();
      await(() -> stream.getResponse().getContentAsString().contains("\"unreadCount\":0"));
      clearInvocations(inbox);
      valid.set(false);
      scheduler.heartbeat.run();
      assertTrue(stream.getResponse().getContentAsString().contains("event:session-expired"));
      assertEquals(1, removed.get());
      assertTrue(controller.streams.isEmpty());
      verifyNoInteractions(inbox);
    } finally { controller.stop(); }
  }

  @Test
  void privateFeedReconnectionSignalsOnlyCurrentlyConnectedOwners() {
    var inbox = new Notifications(null, null);
    var alice = new AtomicInteger();
    var bob = new AtomicInteger();
    var disconnected = inbox.subscribe("entra:bob", bob::incrementAndGet);
    inbox.subscribe("entra:alice", alice::incrementAndGet);
    disconnected.run();
    inbox.reconnected();
    assertEquals(1, alice.get());
    assertEquals(0, bob.get());
  }

  static class ManualHeartbeatScheduler extends java.util.concurrent.ScheduledThreadPoolExecutor {
    Runnable heartbeat;
    ManualHeartbeatScheduler() { super(1); }
    @Override public java.util.concurrent.ScheduledFuture<?> scheduleWithFixedDelay(
        Runnable command, long delay, long period, java.util.concurrent.TimeUnit unit) {
      assertEquals(20, unit.toSeconds(delay));
      assertEquals(20, unit.toSeconds(period));
      heartbeat = command;
      return mock(java.util.concurrent.ScheduledFuture.class);
    }
  }

  static void await(Check check) throws Exception {
    long deadline =
        System.nanoTime() + 1_500_000_000L;
    while (!check.ready() && System.nanoTime() < deadline) Thread.sleep(5);
    assertTrue(check.ready(), "expected an event-driven update without a periodic summary read");
  }
}
