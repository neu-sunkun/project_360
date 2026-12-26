package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;

/** UAT and production keep the inbox in its own schema, notification_inbox, selected by the JDBC URL's currentSchema. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class InboxSchemaPostgresTest {
  @Test void migrationsAndRepositoryUseTheConfiguredSchemaNotPublic() throws Exception {
    URI u=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));String[] credentials=u.getUserInfo().split(":",2);
    String jdbc="jdbc:postgresql://"+u.getHost()+":"+u.getPort()+"/";
    String db="notification_inbox_"+UUID.randomUUID().toString().replace("-","");
    try(var admin=DriverManager.getConnection(jdbc+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("create database "+db);
      try {
        try(var c=DriverManager.getConnection(jdbc+db,credentials[0],credentials[1]);var sql=c.createStatement()) {
          c.setAutoCommit(false);
          sql.execute("do $$ begin if not exists(select 1 from pg_roles where rolname='workbench_inbox_service') then create role workbench_inbox_service; end if; end $$");
          // The DBA installs the scripts into the target schema by setting the session's search_path first.
          sql.execute("create schema notification_inbox; set search_path = notification_inbox");
          for(String file:List.of("V1__inbox.sql","V2__client_outbox.sql","V3__inbox_revisions.sql")) {
            try(var input=getClass().getResourceAsStream("/db/"+file)) {sql.execute(new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
          }
          c.commit();
          try(var rows=sql.executeQuery("select count(*) from pg_class where relnamespace='public'::regnamespace and relname like 'workbench_%'")) {
            rows.next();assertEquals(0,rows.getInt(1),"No inbox objects in public");
          }
        }
        var ds=new DriverManagerDataSource(jdbc+db+"?currentSchema=notification_inbox",credentials[0],credentials[1]);
        var client=JdbcClient.create(ds);var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var repository=new InboxRepository(client,tx);
        assertTrue(repository.ready(),"Readiness finds the tables and revision triggers in the configured schema");
        var service=new InboxService(repository,new Payloads(new Settings(new MockEnvironment())));
        var outbox=new ClientOutbox(client,tx,service);String eventId=UUID.randomUUID().toString();
        var event=Json.map("recipient",Json.map("provider","fixture","oid","alice"),"source","master-search","eventType","export-completed","eventId",eventId,
            "title","CSV export ready","preview","Fixture","targetPath","/clients/master-search/exports/"+eventId);
        assertEquals(1,outbox.enqueue(event));
        outbox.dispatch();
        assertEquals(1,client.sql("select count(*) from notification_inbox.workbench_notifications").query(Integer.class).single());
        assertEquals(1,client.sql("select count(*) from notification_inbox.workbench_inbox_owner_state").query(Integer.class).single(),
            "The revision trigger writes to the configured schema");
      } finally {
        admin.createStatement().execute("drop database "+db+" with (force)");
      }
    }
  }
}
