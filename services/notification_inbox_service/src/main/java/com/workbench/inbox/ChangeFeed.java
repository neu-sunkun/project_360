package com.workbench.inbox;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import java.util.LinkedHashSet;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Private invalidations contain only owner keys, never notification bodies. */
@Component
public class ChangeFeed implements org.springframework.context.SmartLifecycle {
  final ConcurrentMap<SseEmitter, Client> clients = new ConcurrentHashMap<>();
  final ExecutorService delivery = Executors.newVirtualThreadPerTaskExecutor();
  volatile boolean running;
  @Override public void start() { running=true; }
  @Override public boolean isRunning() { return running; }
  // Close long-lived streams before Tomcat starts its graceful HTTP drain.
  @Override public int getPhase() { return Integer.MAX_VALUE; }
  @Override public void stop() { running=false; close(); delivery.shutdownNow(); }
  public SseEmitter open() {
    synchronized (clients) {
      if (clients.size() >= 100) throw new InboxException(429, "Too many service streams");
      var emitter = new SseEmitter(240000L);
      var client = new Client(emitter);
      clients.put(emitter, client);
      emitter.onCompletion(client::close);
      emitter.onTimeout(client::close);
      emitter.onError(error -> client.close());
      client.offer(null);
      return emitter;
    }
  }
  /** One bounded, coalescing mailbox and at most one delivery task per gateway connection. */
  final class Client {
    final SseEmitter emitter;
    final LinkedHashSet<String> pending = new LinkedHashSet<>();
    boolean queued, closed, heartbeat, overflow;
    Client(SseEmitter emitter) { this.emitter=emitter; }
    synchronized void offer(String owner) {
      if (closed) return;
      if (owner==null) heartbeat=true;
      else if (pending.size()<256 || pending.contains(owner)) pending.add(owner);
      else { overflow=true; pending.clear(); }
      if (queued) return;
      queued=true;
      try { delivery.execute(this::drain); }
      catch (RejectedExecutionException stopping) { close(); }
    }
    void drain() {
      try {
        while (true) {
          String owner;
          synchronized (this) {
            if (closed) { queued=false; return; }
            if (overflow) { close(); return; } // A fresh feed reconciles current state after overflow.
            if (!pending.isEmpty()) { owner=pending.iterator().next(); pending.remove(owner); }
            else if (heartbeat) { owner=null; heartbeat=false; }
            else { queued=false; return; }
          }
          emitter.send(owner==null ? SseEmitter.event().comment("heartbeat")
              : SseEmitter.event().name("inbox-changed").data(Json.encode(Json.map("owner",owner))));
        }
      } catch (Exception disconnected) { close(); }
    }
    synchronized void close() {
      if (closed) return;
      closed=true; pending.clear(); clients.remove(emitter); emitter.complete();
    }
  }
  public void changed(String owner) { clients.values().forEach(client -> client.offer(owner)); }
  @Scheduled(fixedDelay = 10000) public void heartbeat() { clients.values().forEach(client -> client.offer(null)); }
  @PreDestroy public void close() {
    synchronized (clients) { clients.values().forEach(Client::close); clients.clear(); }
  }
}
