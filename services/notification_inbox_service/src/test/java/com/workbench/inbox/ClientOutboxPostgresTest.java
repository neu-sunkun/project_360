package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class ClientOutboxPostgresTest {
  @Test void durableIntakePreservesConflictsLeasesRollbackAndClearAllReceipts() throws Exception {
    URI u=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));String[] credentials=u.getUserInfo().split(":",2);
    String jdbc="jdbc:postgresql://"+u.getHost()+":"+u.getPort()+"/";
    String db="shared_outbox_"+UUID.randomUUID().toString().replace("-","");
    try(var admin=DriverManager.getConnection(jdbc+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("create database "+db);
      try {
        var ds=new DriverManagerDataSource(jdbc+db,credentials[0],credentials[1]);
        try(var c=ds.getConnection();var sql=c.createStatement()) {
          c.setAutoCommit(false);
          sql.execute("do $$ begin if not exists(select 1 from pg_roles where rolname='workbench_inbox_service') then create role workbench_inbox_service; end if; end $$");
          for(String file:List.of("V1__inbox.sql","V2__client_outbox.sql","V3__inbox_revisions.sql")) {
            try(var input=getClass().getResourceAsStream("/db/"+file)) {sql.execute(new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
          }
          c.commit();
        }
        var client=JdbcClient.create(ds);var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var service=new InboxService(new InboxRepository(client,tx),new Payloads(new Settings(new MockEnvironment())));
        var outbox=new ClientOutbox(client,tx,service);String eventId=UUID.randomUUID().toString();
        var event=Json.map("recipient",Json.map("provider","fixture","oid","alice"),"source","master-search","eventType","export-completed","eventId",eventId,
            "title","CSV export ready","preview","Fixture","targetPath","/clients/master-search/exports/"+eventId);
        assertEquals(1,outbox.enqueue(event));assertEquals(0,outbox.enqueue(event));
        var conflict=new LinkedHashMap<>(event);conflict.put("preview","Changed");
        assertEquals(409,assertThrows(InboxException.class,()->outbox.enqueue(conflict)).status);
        client.sql("create function reject_fixture() returns trigger language plpgsql as 'begin raise exception ''fixture unavailable''; end'; create trigger reject_fixture before insert on workbench_notifications for each row execute function reject_fixture() ").update();
        outbox.dispatch();
        assertEquals(0,client.sql("select count(*) from workbench_client_notification_receipts").query(Integer.class).single());
        assertEquals(1,client.sql("select count(*) from workbench_inbox_outbox where published_at is null and lease_token is null and attempts=1").query(Integer.class).single());
        client.sql("drop trigger reject_fixture on workbench_notifications; drop function reject_fixture()").update();
        client.sql("update workbench_inbox_outbox set next_attempt_at=now()").update();
        client.sql("update workbench_inbox_outbox set lease_until=now()+interval '1 minute'").update();
        outbox.dispatch();assertEquals(0,client.sql("select count(*) from workbench_notifications").query(Integer.class).single());
        client.sql("update workbench_inbox_outbox set lease_until=now()-interval '1 second'").update();
        outbox.dispatch();assertEquals(1,client.sql("select count(*) from workbench_notifications").query(Integer.class).single());
        service.query("clear",Json.map("owner","fixture:alice"));
        assertEquals(0,outbox.enqueue(event));
        client.sql("update workbench_inbox_outbox set published_at=null,payload=cast(:payload as jsonb),next_attempt_at=now()")
            .param("payload",Json.encode(Json.map("version",1,"kind","client","body",event))).update();
        outbox.dispatch();assertEquals(0,client.sql("select count(*) from workbench_notifications").query(Integer.class).single());
        assertEquals(1,client.sql("select count(*) from workbench_client_notification_receipts").query(Integer.class).single());
      } finally {admin.createStatement().execute("drop database "+db+" with (force)");}
    }
  }
}
