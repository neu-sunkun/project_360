package com.workbench.notification;

import com.workbench.shared.*;
import jakarta.annotation.PreDestroy;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Checks small revision batches; summaries are fetched only for owners whose state may have changed. */
@Component
@ConditionalOnExpression("!'${INBOX_SERVICE_URL:}'.isEmpty()")
public class InboxRevisionReconciler {
  static final int BATCH_SIZE=200;
  final InboxServiceClient service;
  final Notifications inbox;
  final long intervalMs;
  final Map<String,Long> seen=new ConcurrentHashMap<>();
  final AtomicBoolean busy=new AtomicBoolean();
  final ExecutorService worker=Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
  volatile boolean stopped;
  volatile long nextCheck;
  boolean warned;

  public InboxRevisionReconciler(InboxServiceClient service, Notifications inbox, Env env) {
    this.service=service; this.inbox=inbox;
    intervalMs=env.number("INBOX_REVISION_CHECK_INTERVAL_MS",15000);
    if (intervalMs<1000 || intervalMs>300000)
      throw new IllegalStateException("Inbox revision interval must be between 1000 and 300000 ms");
    nextCheck=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(jitter());
  }
  long jitter() { return ThreadLocalRandom.current().nextLong(Math.max(1,intervalMs/5)); }

  @Scheduled(fixedDelay=1000,initialDelay=1000) public void tick() {
    if (stopped || System.nanoTime()<nextCheck || !busy.compareAndSet(false,true)) return;
    try { worker.execute(() -> {
      try {
        reconcile(); warned=false;
      } catch (Exception unavailable) {
        if (!warned && !stopped) {
          org.slf4j.LoggerFactory.getLogger(getClass()).warn("Inbox revision reconciliation unavailable; retrying without advancing failed batches");
          warned=true;
        }
      } finally {
        nextCheck=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(intervalMs+jitter());
        busy.set(false);
      }
    }); } catch (RejectedExecutionException closing) { busy.set(false); }
  }

  void reconcile() {
    var connected=inbox.connectedOwners();
    seen.keySet().retainAll(connected);
    var owners=connected.stream().sorted().toList();
    for (int offset=0; offset<owners.size() && !stopped; offset+=BATCH_SIZE) {
      var batch=owners.subList(offset,Math.min(owners.size(),offset+BATCH_SIZE));
      var revisions=Json.object(Json.object(service.call("revisions",Map.of("owners",batch))).get("revisions"));
      if (!revisions.keySet().equals(new HashSet<>(batch)))
        throw new IllegalStateException("Incomplete inbox revision response");
      var checked=new LinkedHashMap<String,Long>();
      for (String owner : batch) {
        Object value=revisions.get(owner);
        if (!(value instanceof Number) || !value.toString().matches("[0-9]{1,19}"))
          throw new IllegalStateException("Invalid inbox revision");
        checked.put(owner,Long.parseLong(value.toString()));
      }
      checked.forEach((owner,revision) -> {
        // First observation refreshes too, covering a write missed after the initial stream read.
        Long previous=seen.get(owner);
        if (previous==null || !previous.equals(revision)) inbox.changed(owner);
        seen.put(owner,revision);
      });
    }
  }

  @PreDestroy public void close() { stopped=true; worker.shutdownNow(); seen.clear(); }
}
