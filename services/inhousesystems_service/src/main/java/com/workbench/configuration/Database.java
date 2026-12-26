package com.workbench.configuration;

import com.workbench.shared.*;
import com.zaxxer.hikari.*;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.*;
import org.springframework.stereotype.Component;

/** Separate restricted pools; no application DDL or writes ever run on gold/CA pools. */
@Component
public class Database {
  private final Env env;
  private final Map<String, HikariDataSource> pools = new ConcurrentHashMap<>();

  public Database(Env env) {
    this.env = env;
  }

  public String url(String name) {
    String explicit =
        env.get(
            switch (name) {
              case "exports" -> "EXPORT_STORE_URL";
              case "notifications" -> "NOTIFICATION_STORE_URL";
              case "workbench" -> "MASTER_SEARCH_STORE_URL";
              default -> name.toUpperCase() + "_DATABASE_URL";
            });
    // Pin the RWS pool to the login and database expected by the deployment.
    if ("rws".equals(name) && !env.get("RWS_DB_USERNAME").isBlank()) {
      try {
        URI uri = URI.create(explicit);
        if ("postgresql".equals(uri.getScheme()) && uri.getHost() != null
            && "/inhousesystems".equals(uri.getRawPath()) && uri.getRawUserInfo() != null
            && ("iam".equals(env.get("DATABASE_AUTH"))
                ? uri.getRawUserInfo().equals(env.get("RWS_DB_USERNAME"))
                : uri.getRawUserInfo().startsWith(env.get("RWS_DB_USERNAME") + ":"))
            && !Pattern.compile("(?i)(^|&)(user|password)=").matcher(
                Objects.toString(uri.getQuery(), "")).find()) return explicit;
      } catch (IllegalArgumentException ignored) {
        // Never include the supplied URL in the exception.
      }
      throw new ApiException(503, "RWS database or login does not match the deployment");
    }
    if (!explicit.isBlank()) return explicit;
    if ("rws".equals(name)) throw new ApiException(503, "RWS database is not configured");
    String base = env.get("MASTER_SEARCH_STORE_URL");
    if (base.isBlank()) throw new ApiException(503, "Database configuration incomplete");
    if (List.of("workbench", "exports", "notifications").contains(name)) return base;
    String role =
        switch (name) {
          case "pdpa" -> "workbench_pdpa_writer";
          case "centralised_address" -> "workbench_ca_reader";
          default -> throw new IllegalArgumentException("Unknown database");
        };
    URI uri = URI.create(base);
    String password =
        uri.getRawUserInfo().contains(":") ? uri.getRawUserInfo().split(":", 2)[1] : "";
    return "postgresql://"
        + role
        + ":"
        + password
        + "@"
        + uri.getHost()
        + ":"
        + (uri.getPort() < 0 ? 5432 : uri.getPort())
        + "/"
        + name
        + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
  }

  public HikariDataSource pool(String name) {
    return pools.computeIfAbsent(
        name,
        key -> {
          URI uri = URI.create(url(key));
          HikariConfig config = new HikariConfig();
          config.setJdbcUrl(
              "jdbc:postgresql://"
                  + uri.getHost()
                  + ":"
                  + (uri.getPort() < 0 ? 5432 : uri.getPort())
                  + uri.getRawPath()
                  + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
          if (uri.getRawUserInfo() != null) {
            String[] credentials = uri.getRawUserInfo().split(":", 2);
            config.setUsername(
                URLDecoder.decode(credentials[0].replace("+", "%2B"), StandardCharsets.UTF_8));
            if (credentials.length > 1)
              config.setPassword(
                  URLDecoder.decode(credentials[1].replace("+", "%2B"), StandardCharsets.UTF_8));
          }
          config.setMaximumPoolSize(env.number("CLIENT_DATA_MAX_POOL_SIZE", 5));
          config.setMinimumIdle(0);
          config.setConnectionTimeout("centralised_address".equals(key) ? 3000 : 10000);
          config.setInitializationFailTimeout(-1);
          config.setConnectionInitSql("SET timezone TO '" + ("entra_access".equals(key) ? "Asia/Singapore" : "UTC") + "'");
          config.addDataSourceProperty("ApplicationName", "workbench-java-" + key);
          config.addDataSourceProperty("stringtype", "unspecified");
          IamDatabase.configure(config, env, uri, key);
          return new HikariDataSource(config);
        });
  }

  public interface Work<T> {
    T run(Session session) throws Exception;
  }

  /** Dedicated notification connection; never holds a slot in the request query pool. */
  public Connection openListenerConnection(String name) throws SQLException {
    HikariDataSource source = pool(name);
    Properties properties = new Properties();
    properties.putAll(source.getDataSourceProperties());
    if (source.getUsername() != null) properties.setProperty("user", source.getUsername());
    if (source.getPassword() != null) properties.setProperty("password", source.getPassword());
    properties.setProperty("ApplicationName", "workbench-rbac-listener");
    properties.setProperty("connectTimeout", "3");
    properties.setProperty("socketTimeout", "5");
    properties.setProperty("tcpKeepAlive", "true");
    Connection connection = DriverManager.getConnection(source.getJdbcUrl(), properties);
    if (source.getJdbcUrl().startsWith("jdbc:aws-wrapper:")) {
      try (var statement = connection.createStatement()) {
        statement.execute(source.getConnectionInitSql());
      } catch (SQLException failure) {
        connection.close();
        throw failure;
      }
    }
    return connection;
  }

  public class Session {
    final Connection connection;

    Session(Connection connection) {
      this.connection = connection;
    }

    public List<Map<String, Object>> query(String sql, Object... values) {
      return queryValues(sql, Arrays.asList(values));
    }

    public List<Map<String, Object>> queryValues(String sql, List<?> values) {
      try (PreparedStatement statement = prepare(sql, values);
          ResultSet rs = statement.executeQuery()) {
        List<Map<String, Object>> rows = new ArrayList<>();
        ResultSetMetaData meta = rs.getMetaData();
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          for (int i = 1; i <= meta.getColumnCount(); i++) {
            Object value = rs.getObject(i);
            if (value instanceof java.sql.Date d) value = d.toLocalDate().toString();
            else if (value instanceof Timestamp t) value = t.toInstant().toString();
            else if (value instanceof OffsetDateTime d) value = d.toInstant().toString();
            else if (value instanceof java.sql.Array array) {
              // Detach driver-backed arrays before closing the result set/connection.
              try {
                value = Arrays.asList((Object[]) array.getArray());
              } finally {
                array.free();
              }
            }
            else if (value instanceof org.postgresql.util.PGobject p)
              value =
                  ("json".equals(p.getType()) || "jsonb".equals(p.getType()))
                      ? Json.decode(p.getValue())
                      : p.getValue();
            row.put(meta.getColumnLabel(i), value);
          }
          rows.add(row);
        }
        return rows;
      } catch (SQLException e) {
        throw new DatabaseFailure(e.getSQLState());
      }
    }

    public int update(String sql, Object... values) {
      return updateValues(sql, Arrays.asList(values));
    }

    public int updateValues(String sql, List<?> values) {
      try (PreparedStatement statement = prepare(sql, values)) {
        return statement.executeUpdate();
      } catch (SQLException e) {
        throw new DatabaseFailure(e.getSQLState());
      }
    }

    PreparedStatement prepare(String sql, List<?> values) throws SQLException {
      Matcher matcher = Pattern.compile("\\$(\\d+)").matcher(sql);
      StringBuilder text = new StringBuilder();
      List<Object> bindings = new ArrayList<>();
      while (matcher.find()) {
        int index = Integer.parseInt(matcher.group(1)) - 1;
        if (index < 0 || index >= values.size())
          throw new IllegalArgumentException("Missing SQL binding");
        bindings.add(values.get(index));
        matcher.appendReplacement(text, "?");
      }
      matcher.appendTail(text);
      PreparedStatement statement = connection.prepareStatement(text.toString());
      statement.setQueryTimeout(120);
      for (int i = 0; i < bindings.size(); i++) {
        Object value = bindings.get(i);
        if (value instanceof List<?> list)
          statement.setArray(i + 1, connection.createArrayOf("text", list.toArray()));
        else statement.setObject(i + 1, value);
      }
      return statement;
    }
  }

  public List<Map<String, Object>> query(String name, String sql, Object... values) {
    return queryValues(name, sql, Arrays.asList(values));
  }

  public List<Map<String, Object>> queryValues(String name, String sql, List<?> values) {
    try (Connection c = pool(name).getConnection()) {
      return new Session(c).queryValues(sql, values);
    } catch (SQLException e) {
      throw new DatabaseFailure(e.getSQLState());
    }
  }

  public int update(String name, String sql, Object... values) {
    return updateValues(name, sql, Arrays.asList(values));
  }

  public int updateValues(String name, String sql, List<?> values) {
    try (Connection c = pool(name).getConnection()) {
      return new Session(c).updateValues(sql, values);
    } catch (SQLException e) {
      throw new DatabaseFailure(e.getSQLState());
    }
  }

  public <T> T transaction(String name, boolean snapshot, Work<T> work) {
    try (Connection c = pool(name).getConnection()) {
      c.setAutoCommit(false);
      if (snapshot) {
        c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        c.setReadOnly(true);
      }
      Session session = new Session(c);
      try {
        if (!snapshot) {
          session.update("SET LOCAL statement_timeout = '30s'");
          session.update("SET LOCAL lock_timeout = '10s'");
        }
        T result = work.run(session);
        c.commit();
        return result;
      } catch (Exception e) {
        c.rollback();
        if (e instanceof RuntimeException r) throw r;
        throw new IllegalStateException(e);
      }
    } catch (SQLException e) {
      throw new DatabaseFailure(e.getSQLState());
    }
  }

  public Map<String, Object> status(String name) {
    try {
      url(name);
    } catch (Exception e) {
      return Json.map(
          "enabled",
          false,
          "connected",
          false,
          "provider",
          "postgres",
          "database",
          name,
          "message",
          "PostgreSQL configuration incomplete");
    }
    try {
      query(name, "select current_database() as database");
      Map<String, Object> result =
          Json.map("enabled", true, "connected", true, "provider", "postgres", "database", name);
      if ("centralised_address".equals(name)) {
        query(
            name,
            "select \"Clino\", \"SubCode\" from ca.\"Account_Segregation_Code_Mapping\" limit 0");
        query(
            name,
            "select \"CategoryCode\", \"CategoryName\" from ca.\"Account_Segregation_Type\" limit"
                + " 0");
      } else {
        List<Map<String, Object>> sync =
            query(
                name,
                "select completed_at, row_counts from app_meta.source_sync where source = $1",
                name);
        result.put("lastSyncedAt", sync.isEmpty() ? null : sync.getFirst().get("completed_at"));
        result.put("rowCounts", sync.isEmpty() ? Json.map() : sync.getFirst().get("row_counts"));
      }
      result.put(
          "message", "gold".equals(name) ? "Read-only local gold copy" : "Local PDPA write owner");
      return result;
    } catch (Exception e) {
      return Json.map(
          "enabled",
          true,
          "connected",
          false,
          "provider",
          "postgres",
          "database",
          name,
          "message",
          "Connection or migration metadata unavailable");
    }
  }

  public static class DatabaseFailure extends RuntimeException {
    public final String code;

    DatabaseFailure(String code) {
      super("Database operation failed");
      this.code = code;
    }
  }

  @PreDestroy
  public void close() {
    pools.values().forEach(HikariDataSource::close);
  }
}
