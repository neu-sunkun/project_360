package com.workbench.export;

import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.*;
import java.nio.file.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/exports")
public class ExportController {
  final ExportStore store;
  final ReportAdapters reports;
  final ExportWorker worker;

  public ExportController(ExportStore store, ReportAdapters reports, ExportWorker worker) {
    this.store = store;
    this.reports = reports;
    this.worker = worker;
  }

  static String id(String id) {
    if (!id.matches("[a-fA-F0-9-]{36}")) throw ApiException.bad("Invalid export ID");
    return id;
  }

  Map<String, Object> owned(User user, String id) {
    Map<String, Object> job = store.get(user, id(id));
    if (job == null) throw new ApiException(404, "Export not found");
    return job;
  }

  @GetMapping("/reports")
  public Object reports() {
    return reports.list();
  }

  @PostMapping
  public ResponseEntity<?> enqueue(
      @RequestBody Map<String, Object> body, HttpServletRequest request) {
    if (!(body.get("parameters") instanceof Map<?, ?>))
      throw ApiException.bad("Export parameters must be an object");
    String key = Json.text(body.get("reportType"));
    Map<String, Object> job =
        store.enqueue(
            User.from(request),
            key,
            reports.version(key),
            reports.validate(key, Json.object(body.get("parameters")), User.from(request)));
    return ResponseEntity.accepted()
        .header("Location", "/api/exports/" + job.get("id"))
        .body(ExportStore.publicJob(job));
  }

  @GetMapping
  public Object list(HttpServletRequest request) {
    return store.list(User.from(request)).stream().map(ExportStore::publicJob).toList();
  }

  @GetMapping("/{id}")
  public Object get(@PathVariable String id, HttpServletRequest request) {
    return ExportStore.publicJob(owned(User.from(request), id));
  }

  @PostMapping("/{id}/cancel")
  public Object cancel(@PathVariable String id, HttpServletRequest request) {
    Map<String, Object> job = store.cancel(User.from(request), id(id));
    worker.cancel(id);
    return ExportStore.publicJob(job);
  }

  @RequestMapping(
      value = "/{id}/download",
      method = {RequestMethod.GET, RequestMethod.HEAD})
  public void download(
      @PathVariable String id, HttpServletRequest request, HttpServletResponse response)
      throws Exception {
    User user = User.from(request);
    Map<String, Object> job = owned(user, id);
    if (!"completed".equals(job.get("status"))) throw new ApiException(409, "Export is not ready");
    String filename = Json.text(job.get("file_name"));
    if (!filename.matches("[a-fA-F0-9-]{36}-[a-fA-F0-9-]{36}\\.(csv|xlsx)"))
      throw new ApiException(503, "Export file is unavailable");
    Path file = worker.output().resolve(filename).normalize();
    if (!file.startsWith(worker.output()) || !Files.isRegularFile(file))
      throw new ApiException(503, "Export file is unavailable");
    response.setHeader("Cache-Control", "no-store");
    boolean workbook=filename.endsWith(".xlsx");
    response.setContentType(workbook?"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet":"text/csv; charset=utf-8");
    response.setHeader(
        "Content-Disposition",
        "attachment; filename=\"" + job.get("report_key") + "-" + id + (workbook?".xlsx\"":".csv\""));
    long size = Files.size(file), start = 0, end = size - 1;
    String range = request.getHeader("Range");
    if (range != null && range.matches("bytes=\\d*-\\d*")) {
      try {
        String[] parts = range.substring(6).split("-", -1);
        if (parts[0].isEmpty()) start = Math.max(0, size - Long.parseLong(parts[1]));
        else {
          start = Long.parseLong(parts[0]);
          if (!parts[1].isEmpty()) end = Math.min(end, Long.parseLong(parts[1]));
        }
        if (start < 0 || start >= size || end < start) throw new IllegalArgumentException();
        response.setStatus(206);
        response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + size);
      } catch (Exception invalid) {
        response.setStatus(416);
        response.setHeader("Content-Range", "bytes */" + size);
        return;
      }
    }
    response.setHeader("Accept-Ranges", "bytes");
    response.setContentLengthLong(Math.max(0, end - start + 1));
    if (!request.getMethod().equals("GET")) return;
    try (var stream = Files.newInputStream(file)) {
      stream.skipNBytes(start);
      long remaining = end - start + 1;
      byte[] bytes = new byte[65536];
      while (remaining > 0) {
        int read = stream.read(bytes, 0, (int) Math.min(bytes.length, remaining));
        if (read < 0) throw new java.io.IOException("Export file truncated");
        response.getOutputStream().write(bytes, 0, read);
        remaining -= read;
      }
      response.flushBuffer();
    }
    if (request.getHeader("Range") == null && "pdpa-audit".equals(job.get("report_key"))) {
      store.downloaded(user, id);
      worker.dispatchNotifications();
    }
  }
}
