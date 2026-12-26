package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class ChangeFeedBackpressureTest {
  @Test void slowGatewayDoesNotBlockSignalsOrOtherGatewaysAndItsMailboxIsBounded() throws Exception {
    var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var fast=new CountDownLatch(1);
    var completed=new AtomicBoolean();var feed=new ChangeFeed();feed.start();
    var slow=new SseEmitter() {
      @Override public void send(SseEventBuilder event) throws IOException {
        entered.countDown();
        try {if(!release.await(5,TimeUnit.SECONDS))throw new IOException("Synthetic slow gateway");}
        catch(InterruptedException stopped){Thread.currentThread().interrupt();throw new IOException("Stopped");}
      }
      @Override public void complete(){completed.set(true);}
    };
    var quick=new SseEmitter(){@Override public void send(SseEventBuilder event){fast.countDown();}};
    var slowClient=feed.new Client(slow);feed.clients.put(slow,slowClient);
    feed.clients.put(quick,feed.new Client(quick));
    try {
      feed.changed("fixture:first");assertTrue(entered.await(2,TimeUnit.SECONDS));assertTrue(fast.await(2,TimeUnit.SECONDS));
      CompletableFuture.runAsync(() -> {
        for(int i=0;i<1000;i++)feed.changed("fixture:coalesced");
      }).get(1,TimeUnit.SECONDS);
      synchronized(slowClient){assertEquals(1,slowClient.pending.size());}
      for(int i=0;i<400;i++)feed.changed("fixture:owner-"+i);
      synchronized(slowClient){assertTrue(slowClient.pending.size()<=256);assertTrue(slowClient.overflow);}
      release.countDown();InboxIntegrationTest.await(completed::get);
      assertFalse(feed.clients.containsKey(slow));
    } finally {release.countDown();feed.stop();}
  }
}
