package com.workbench.cdb;

import com.workbench.shared.*;
import com.zaxxer.hikari.*;
import jakarta.annotation.PreDestroy;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import org.springframework.stereotype.Component;

/** Explicit CDB-only, SELECT-only pool. No credential derivation or runtime DDL. */
@Component
public class ReadDatabase {
  private final Env env;
  private HikariDataSource pool;
  public ReadDatabase(Env env) { this.env=env; }
  synchronized HikariDataSource pool() {
    if(pool!=null)return pool;
    try {
      URI uri=URI.create(env.get("CDB_DATABASE_URL"));
      boolean fixture="true".equals(env.get("CDB_ALLOW_DISPOSABLE_TEST_DATABASE"))&&uri.getPath()!=null&&uri.getPath().matches("/cdb_ops_test_[a-z0-9_]+");
      if(!"postgresql".equals(uri.getScheme()) || (!"/cdb".equals(uri.getPath())&&!fixture) || uri.getHost()==null || uri.getRawUserInfo()==null)throw new IllegalArgumentException();
      String[] credentials=uri.getRawUserInfo().split(":",2);
      HikariConfig config=new HikariConfig();
      config.setJdbcUrl("jdbc:postgresql://"+uri.getHost()+":"+(uri.getPort()<0?5432:uri.getPort())+uri.getRawPath()+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery()));
      config.setUsername(DatabaseRoles.login(env, uri, "cdb_service_reader", fixture));
      if (!"iam".equals(env.get("DATABASE_AUTH"))) config.setPassword(URLDecoder.decode(credentials[1].replace("+","%2B"),StandardCharsets.UTF_8));
      IamDatabase.configure(config, env, uri, "reader");
      if (DatabaseRoles.useLocalGroupRoles(env, uri)) config.setConnectionInitSql("SET ROLE cdb_reader");
      config.setReadOnly(true);config.setMaximumPoolSize(5);config.setMinimumIdle(0);config.setConnectionTimeout(5000);
      config.setInitializationFailTimeout(-1);
      config.addDataSourceProperty("ApplicationName","trop-cdb-read-api");config.addDataSourceProperty("socketTimeout","25");
      pool=new HikariDataSource(config);return pool;
    }catch(Exception unavailable){throw new ApiException(503,"CDB read connection is not configured");}
  }
  public interface Work<T>{T run(Session session)throws Exception;}
  public <T>T read(Work<T> work){
    try(var connection=pool().getConnection()){
      connection.setReadOnly(true);connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);connection.setAutoCommit(false);
      try{T result=work.run(new Session(connection));connection.rollback();return result;}
      catch(Exception failure){connection.rollback();throw failure;}
    }catch(ApiException known){throw known;}
    catch(Exception failed){org.slf4j.LoggerFactory.getLogger(ReadDatabase.class).warn("CDB read failed: type={}, sqlState={}",failed.getClass().getSimpleName(),failed instanceof SQLException sql?sql.getSQLState():"unavailable");throw new ApiException(503,"CDB data could not be retrieved. Retry the request.");}
  }
  public void ready(){read(s->{s.scalar("SELECT 1",List.of());return null;});}
  @PreDestroy public synchronized void close(){if(pool!=null)pool.close();}
  public static class Session {
    final Connection connection;
    Session(Connection connection){this.connection=connection;}
    PreparedStatement prepare(String sql,List<?> values)throws SQLException{
      var statement=connection.prepareStatement(sql);statement.setQueryTimeout(20);
      for(int i=0;i<values.size();i++)statement.setObject(i+1,values.get(i));return statement;
    }
    public long scalar(String sql,List<?> values)throws SQLException{
      try(var statement=prepare(sql,values);var rows=statement.executeQuery()){rows.next();return rows.getLong(1);}
    }
    public List<Map<String,Object>> rows(String sql,List<?> values)throws SQLException{
      try(var statement=prepare(sql,values);var rows=statement.executeQuery()){
        var result=new ArrayList<Map<String,Object>>();while(rows.next())result.add(Json.object(Json.decode(rows.getString(1))));return result;
      }
    }
  }
}
