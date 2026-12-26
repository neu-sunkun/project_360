package com.workbench.export;


import com.workbench.servicebridge.ExportNotifications;
import com.workbench.shared.*;
import jakarta.annotation.PreDestroy;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ExportWorker {
  final ExportStore store;
  final ReportAdapters reports;
  final ExportNotifications notifications;
  final Env env;
  final AtomicBoolean busy = new AtomicBoolean(), stopping = new AtomicBoolean();
  final AtomicBoolean notifying = new AtomicBoolean();
  final Map<String, AtomicBoolean> active = new ConcurrentHashMap<>();
  final ScheduledExecutorService heartbeats = Executors.newScheduledThreadPool(1);

  public ExportWorker(
      ExportStore store, ReportAdapters reports, ExportNotifications notifications, Env env) {
    this.store = store;
    this.reports = reports;
    this.notifications = notifications;
    this.env = env;
  }

  public Path output() {
    return Path.of(env.get("EXPORT_OUTPUT_DIR", "export-data")).toAbsolutePath().normalize();
  }

  @Scheduled(fixedDelay = 2000)
  public void tick() {
    if (stopping.get()
        || env.flag("EXPORT_WORKER_DISABLED")
        || (env.get("EXPORT_STORE_URL").isEmpty() && env.get("MASTER_SEARCH_STORE_URL").isEmpty())
        || !busy.compareAndSet(false, true)) return;
    Thread.startVirtualThread(
        () -> {
          try {
            Map<String, Object> job = store.claim();
            if (job != null) process(job);
            deliver();
          } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(ExportWorker.class)
                .warn("Export queue unavailable: {}", e.getClass().getSimpleName());
          } finally {
            busy.set(false);
          }
        });
  }

  public void cancel(String id) {
    AtomicBoolean cancelled = active.get(id);
    if (cancelled != null) cancelled.set(true);
  }

  public void process(Map<String, Object> job) {
    String id = Json.text(job.get("id")),
        token = Json.text(job.get("lease_token")),
        key = Json.text(job.get("report_key")),
        name = id + "-" + token + ("cdb-history".equals(job.get("report_key"))?".xlsx":".csv");
    Path temp = output().resolve(id + "-" + token + ".part"), finalPath = output().resolve(name);
    AtomicBoolean cancelled = new AtomicBoolean();
    active.put(id, cancelled);
    ScheduledFuture<?> heartbeat =
        heartbeats.scheduleWithFixedDelay(
            () -> {
              try {
                if (!store.heartbeat(id, token)) cancelled.set(true);
              } catch (Exception e) {
                cancelled.set(true);
              }
            },
            30,
            30,
            TimeUnit.SECONDS);
    try {
      if (Json.integer(job.get("report_version"), 0) != reports.version(key))
        throw new IllegalStateException("Report version changed");
      Map<String, Object> principal = Json.object(job.get("principal"));
      var user =
          new com.workbench.security.User(
              Json.text(principal.get("provider")),
              Json.text(principal.get("oid")),
              null,
              null,
              Json.array(principal.get("roles")).stream().map(Json::text).toList(),
              Json.map(),
              "");
      Map<String, Object> spec = reports.validate(key, Json.object(job.get("spec")), user);
      String cutoff = reports.cutoff(key, spec);
      Long estimate = null;
      try {
        estimate = reports.count(key, spec, cutoff);
      } catch (Exception e) {
        if (cancelled.get()) throw e;
      }
      if (!store.estimate(id, token, estimate))
        throw new IllegalStateException("Export lease lost");
      List<Map<String, Object>> columns = reports.columns(key, spec);
      if (columns.isEmpty() || columns.size() > 100)
        throw new IllegalStateException("Invalid export columns");
      Files.createDirectories(output());
      long[] counts = {0, 0};
      long maxRows = env.number("EXPORT_MAX_ROWS", 500000),
          maxBytes = env.number("EXPORT_MAX_BYTES", 524288000);
      if("cdb-history".equals(key)){
        try(var workbook=new CdbWorkbook(spec,()->cancelled.get()||stopping.get())){
          reports.execute(key,spec,cutoff,row->{
            if(cancelled.get()||stopping.get())throw new IllegalStateException("Export interrupted");
            if(++counts[0]>maxRows)throw new IllegalStateException("Export row limit exceeded");
            workbook.account(row);
            if(counts[0]%2000==0&&!store.progress(id,token,counts[0])){cancelled.set(true);throw new IllegalStateException("Export lease lost");}
          },()->cancelled.get()||stopping.get(),principal);
          workbook.write(temp,maxBytes);counts[1]=Files.size(temp);
        }
      }else try (OutputStream stream =
          Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
        java.util.function.Consumer<String> write =
            text -> {
              byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
              counts[1] += bytes.length;
              if (counts[1] > maxBytes)
                throw new IllegalStateException("Export file-size limit exceeded");
              try {
                stream.write(bytes);
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
            };
        write.accept(Csv.line(columns.stream().map(c -> c.get("label")).toList()));
        reports.execute(
            key,
            spec,
            cutoff,
            row -> {
              if (cancelled.get() || stopping.get())
                throw new IllegalStateException("Export interrupted");
              if (++counts[0] > maxRows)
                throw new IllegalStateException("Export row limit exceeded");
              write.accept(
                  Csv.line(columns.stream().map(c -> row.get(Json.text(c.get("key")))).toList()));
              if (counts[0] % 2000 == 0 && !store.progress(id, token, counts[0])) {
                cancelled.set(true);
                throw new IllegalStateException("Export lease lost");
              }
            },
            () -> cancelled.get() || stopping.get(),
            principal);
      }
      if (cancelled.get()) throw new IllegalStateException("Export interrupted");
      Files.move(temp, finalPath, StandardCopyOption.ATOMIC_MOVE);
      if (!store.complete(id, token, name, counts[0], counts[1])) Files.deleteIfExists(finalPath);
    } catch (Exception e) {
      try {
        Files.deleteIfExists(temp);
        Files.deleteIfExists(finalPath);
      } catch (IOException ignored) {
      }
      store.fail(
          id,
          token,
          e.getMessage() != null && e.getMessage().contains("limit exceeded")
              ? e.getMessage()
              : "Export could not be completed");
    } finally {
      heartbeat.cancel(false);
      active.remove(id);
    }
  }

  void deliver() {
    for (Map<String, Object> job : store.pending()) {
      try {
        notifications.exported(job);
        store.delivered(job.get("id"));
      } catch (Exception e) {
        org.slf4j.LoggerFactory.getLogger(ExportWorker.class)
            .warn("Export confirmation pending retry");
      }
    }
  }

  /** A long-running CSV must not delay another completed job's confirmation. */
  @Scheduled(fixedDelay = 2000, initialDelay = 10000)
  public void dispatchNotifications() {
    if (stopping.get()
        || env.flag("EXPORT_WORKER_DISABLED")
        || (env.get("EXPORT_STORE_URL").isEmpty() && env.get("MASTER_SEARCH_STORE_URL").isEmpty())
        || !notifying.compareAndSet(false, true)) return;
    Thread.startVirtualThread(
        () -> {
          try {
            store.ready();
            deliver();
          } catch (Exception unavailable) {
            org.slf4j.LoggerFactory.getLogger(ExportWorker.class)
                .warn("Export confirmation pending retry");
          } finally {
            notifying.set(false);
          }
        });
  }

  @Scheduled(fixedDelay = 900000, initialDelay = 15000)
  public void cleanup() {
    if (env.flag("EXPORT_WORKER_DISABLED")
        || stopping.get()
        || env.get("MASTER_SEARCH_STORE_URL").isEmpty() && env.get("EXPORT_STORE_URL").isEmpty())
      return;
    try {
      for (Map<String, Object> job : store.expired()) {
        String filename = Json.text(job.get("file_name"));
        if (filename.matches("[a-fA-F0-9-]{36}-[a-fA-F0-9-]{36}\\.(csv|xlsx)"))
          Files.deleteIfExists(output().resolve(filename));
        store.remove(job.get("id"));
      }
    } catch (Exception e) {
      org.slf4j.LoggerFactory.getLogger(ExportWorker.class).warn("Export cleanup unavailable");
    }
  }

  @PreDestroy
  public void stop() {
    stopping.set(true);
    active.values().forEach(c -> c.set(true));
    heartbeats.shutdownNow();
  }
}
