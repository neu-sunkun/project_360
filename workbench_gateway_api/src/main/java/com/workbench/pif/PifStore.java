package com.workbench.pif;

import com.workbench.shared.*;
import jakarta.annotation.PreDestroy;
import java.nio.file.*;
import java.util.*;
import org.springframework.stereotype.Repository;

/** Existing JSON format and volume. Single-writer storage; do not share across replicas. */
@Repository
public class PifStore {
  final Path file;
  final LinkedHashMap<String, Map<String, Object>> records = new LinkedHashMap<>();

  public PifStore(Env env) {
    file = Path.of(env.get("PIF_DATA_FILE", "pif-data/submissions.json")).toAbsolutePath();
    try {
      if (Files.exists(file)) {
        for (Map<String, Object> record : Json.objects(Json.decode(Files.readString(file))))
          records.put(Json.text(record.get("uniqueId")), record);
      }
    } catch (Exception e) {
      throw new IllegalStateException(
          "PIF file could not be loaded; refusing to overwrite existing data");
    }
  }

  public synchronized Map<String, Object> get(String id) {
    return records.get(id);
  }

  public synchronized List<Map<String, Object>> list() {
    return new ArrayList<>(records.values());
  }

  public synchronized void insert(Map<String, Object> record) {
    records.put(Json.text(record.get("uniqueId")), record);
    save();
  }

  public synchronized void touch(Map<String, Object> record) {
    record.put("updatedAt", java.time.Instant.now().toString());
    save();
  }

  public synchronized void save() {
    if (records.isEmpty() && !Files.exists(file)) return;
    try {
      Files.createDirectories(file.getParent());
      Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
      Files.writeString(
          temporary,
          Json.encode(records.values()),
          StandardOpenOption.CREATE,
          StandardOpenOption.TRUNCATE_EXISTING);
      Files.move(
          temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (Exception e) {
      throw new ApiException(503, "PIF data could not be persisted");
    }
  }

  @PreDestroy
  public void close() {
    save();
  }
}
