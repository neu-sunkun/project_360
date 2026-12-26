package com.workbench.cdb;

import com.workbench.shared.*;
import com.zaxxer.hikari.*;
import jakarta.annotation.PreDestroy;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import org.springframework.stereotype.Component;

/** Separate restricted writer. GOLD stays SELECT-only; no runtime schema changes. */
@Component public class WriteDatabase {
  final Env env;private HikariDataSource pool;
  public WriteDatabase(Env env){this.env=env;}
  synchronized HikariDataSource pool(){
    if(pool!=null)return pool;
    try{
      URI uri=URI.create(env.get("CDB_WRITER_DATABASE_URL"));String database=uri.getPath();
      boolean fixture="true".equals(env.get("CDB_ALLOW_DISPOSABLE_TEST_DATABASE"))&&database!=null&&database.matches("/cdb_ops_test_[a-z0-9_]+") ;
      if(!"postgresql".equals(uri.getScheme())||(!"/cdb".equals(database)&&!fixture)||uri.getHost()==null||uri.getRawUserInfo()==null)throw new IllegalArgumentException();
      String[] credentials=uri.getRawUserInfo().split(":",2);var config=new HikariConfig();
      config.setJdbcUrl("jdbc:postgresql://"+uri.getHost()+":"+(uri.getPort()<0?5432:uri.getPort())+database+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery()));
      config.setUsername(DatabaseRoles.login(env, uri, "cdb_service_writer", fixture));
      if (!"iam".equals(env.get("DATABASE_AUTH"))) config.setPassword(URLDecoder.decode(credentials[1].replace("+","%2B"),StandardCharsets.UTF_8));
      IamDatabase.configure(config, env, uri, "writer");
      if (DatabaseRoles.useLocalGroupRoles(env, uri)) config.setConnectionInitSql("SET ROLE cdb_writer");
      config.setMaximumPoolSize(4);config.setMinimumIdle(0);config.setConnectionTimeout(5000);config.setInitializationFailTimeout(-1);
      config.addDataSourceProperty("ApplicationName","trop-cdb-operations");config.addDataSourceProperty("socketTimeout","35");pool=new HikariDataSource(config);return pool;
    }catch(Exception bad){throw new ApiException(503,"CDB operational connection is not configured");}
  }
  public interface Work<T>{T run(Session session)throws Exception;}
  <T>T transaction(Work<T> work){
    try(var c=pool().getConnection()){
      c.setReadOnly(false);c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);c.setAutoCommit(false);
      try(var init=c.createStatement()){init.execute("SET LOCAL lock_timeout='8s'; SET LOCAL statement_timeout='25s'");}
      try{var result=work.run(new Session(c));try(var check=c.createStatement()){check.execute("SET CONSTRAINTS ALL IMMEDIATE");}c.commit();return result;}
      catch(Exception failure){try{c.rollback();}catch(Exception ignored){}throw failure;}
    }catch(ApiException known){throw known;}catch(SQLException failure){
      String state=Objects.toString(failure.getSQLState(),"");
      if(Set.of("40001","40P01","55P03").contains(state))throw new ApiException(409,"CDB_CONFLICT","The record changed or is being saved elsewhere. Reload and review your changes.");
      if("23505".equals(state))throw new ApiException(409,"CDB_DUPLICATE","This CDB record or link already exists.");
      if(state.startsWith("23")||state.startsWith("22")||"P0001".equals(state))throw new ApiException(400,"CDB_VALIDATION","The values do not satisfy CDB account, identity, reference or static-data rules.");
      org.slf4j.LoggerFactory.getLogger(WriteDatabase.class).warn("CDB save failed: sqlState={}",state);
      throw new ApiException(503,"CDB_SAVE_UNCERTAIN","The save outcome could not be confirmed. Check its status before changing or retrying the request.");
    }catch(Exception failure){org.slf4j.LoggerFactory.getLogger(WriteDatabase.class).warn("CDB operation failed: type={}",failure.getClass().getSimpleName());throw new ApiException(503,"CDB_SAVE_UNCERTAIN","The save outcome could not be confirmed. Check its status before retrying.");}
  }
  public boolean configured(){return !env.get("CDB_WRITER_DATABASE_URL").isBlank();}
  public void ready(){transaction(s->{if(s.scalar("SELECT count(*) FROM app_meta.schema_migration WHERE version='012'",List.of())!=1)throw new ApiException(503,"CDB operation guards are not installed");return null;});}
  @PreDestroy public synchronized void close(){if(pool!=null)pool.close();}
  public static class Session extends ReadDatabase.Session {
    Session(Connection c){super(c);}
    int execute(String sql,List<?> values)throws SQLException{try(var p=prepare(sql,values)){return p.executeUpdate();}}
    void context(String key,Object value)throws SQLException{try(var p=prepare("SELECT set_config(?,?,true)",List.of(key,value instanceof String?value:Json.encode(value)))){p.execute();}}
    void lock(String key)throws SQLException{try(var p=prepare("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",List.of(key))){p.execute();}}
  }
}
