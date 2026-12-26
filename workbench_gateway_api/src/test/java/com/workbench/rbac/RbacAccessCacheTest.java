package com.workbench.rbac;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.configuration.Database;
import com.workbench.shared.Env;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class RbacAccessCacheTest {
  RbacAccessCache cache(AtomicLong time) {
    var cache = new RbacAccessCache(mock(Database.class), new Env(new MockEnvironment()), time::get);
    cache.connected();
    return cache;
  }
  void advance(RbacAccessCache cache, AtomicLong time, long duration) {
    for (long i = 0; i < duration; i += 1000) {
      time.addAndGet(Math.min(1000, duration-i));
      cache.polled();
    }
  }

  @Test void fixedFiveMinuteTtlIsNotExtendedByReadsAndKeysAreIsolated() {
    var time = new AtomicLong(); var cache = cache(time); var reads = new AtomicInteger();
    java.util.function.Supplier<RbacAccessCache.Loaded<Integer>> load = () -> new RbacAccessCache.Loaded<>(reads.incrementAndGet(), 900_000);
    assertEquals(1, cache.get("tenant-a:user", load));
    for (int i = 0; i < 4; i++) {
      advance(cache,time,60_000);
      assertEquals(1,cache.get("tenant-a:user",load));
    }
    assertEquals(2,cache.get("tenant-b:user",load));
    assertEquals(3,cache.get("tenant-a:another",load));
    advance(cache,time,60_000);
    assertEquals(4,cache.get("tenant-a:user",load));
    cache.invalidate();
    assertEquals(5,cache.get("tenant-a:user",load));
  }

  @Test void permissionDeadlineCanShortenTtlAndZeroTtlIsNeverStored() {
    var time = new AtomicLong(); var cache = cache(time); var reads = new AtomicInteger();
    java.util.function.Supplier<RbacAccessCache.Loaded<Integer>> load = () -> new RbacAccessCache.Loaded<>(reads.incrementAndGet(), 2000);
    assertEquals(1,cache.get("user",load));
    advance(cache,time,1999); assertEquals(1,cache.get("user",load));
    advance(cache,time,1); assertEquals(2,cache.get("user",load));
    for (int i=0;i<2;i++) cache.get("denied",()->new RbacAccessCache.Loaded<>(reads.incrementAndGet(),0));
    assertEquals(4,reads.get());
  }

  @Test void invalidationDuringLoadCannotRestoreOldRoles() {
    var time = new AtomicLong(); var cache = cache(time); var reads = new AtomicInteger();
    assertEquals("new",cache.get("user",()-> {
      if(reads.incrementAndGet()==1) { cache.invalidate(); return new RbacAccessCache.Loaded<>("old",300_000); }
      return new RbacAccessCache.Loaded<>("new",300_000);
    }));
    assertEquals("new",cache.get("user",()-> { fail("Must reuse the new result"); return null; }));
    assertEquals(2,reads.get());
  }

  @Test void disconnectedOrStalledListenerBypassesCacheAndReconnectClearsOldResults() {
    var time = new AtomicLong(); var cache = cache(time); var reads = new AtomicInteger();
    java.util.function.Supplier<RbacAccessCache.Loaded<Integer>> load = () -> new RbacAccessCache.Loaded<>(reads.incrementAndGet(),300_000);
    assertEquals(1,cache.get("user",load));
    time.addAndGet(3000); assertFalse(cache.ready());
    assertEquals(2,cache.get("user",load));
    cache.polled(); assertEquals(3,cache.get("user",load));
    cache.disconnected(); assertEquals(4,cache.get("user",load));
    assertThrows(IllegalStateException.class,()->cache.get("user",()-> { throw new IllegalStateException("offline"); }));
    cache.connected(); assertEquals(5,cache.get("user",load));
  }

  @Test void concurrentRequestsShareOneLoad() throws Exception {
    var time = new AtomicLong(); var cache = cache(time); var reads = new AtomicInteger();
    var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(8)) {
      var tasks = new java.util.ArrayList<Future<Integer>>();
      for(int i=0;i<8;i++) tasks.add(executor.submit(()->cache.get("user",()-> {
        reads.incrementAndGet(); entered.countDown();
        try { assertTrue(release.await(3,TimeUnit.SECONDS)); } catch(InterruptedException e) { throw new RuntimeException(e); }
        return new RbacAccessCache.Loaded<>(42,300_000);
      })));
      assertTrue(entered.await(3,TimeUnit.SECONDS)); release.countDown();
      for(var task:tasks) assertEquals(42,task.get(3,TimeUnit.SECONDS));
      assertEquals(1,reads.get());
    }
  }

  @Test void disabledCacheUsesDirectReadsWithoutOpeningAListener() {
    var db=mock(Database.class);
    var env=new Env(new MockEnvironment().withProperty("ENTRA_ACCESS_DATABASE_URL","postgresql://fixture")
      .withProperty("RBAC_ROLE_CACHE_ENABLED","false"));
    var cache=new RbacAccessCache(db,env);cache.start();
    var reads=new AtomicInteger();
    for(int i=0;i<2;i++) cache.get("user",()->new RbacAccessCache.Loaded<>(reads.incrementAndGet(),300_000));
    assertEquals(2,reads.get());assertFalse(cache.ready());verifyNoInteractions(db);cache.close();
  }
}
