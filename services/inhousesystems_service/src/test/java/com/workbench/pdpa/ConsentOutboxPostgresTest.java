package com.workbench.pdpa;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.workbench.configuration.Database;
import com.workbench.servicebridge.FeatureHttp;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL", matches=".+")
class ConsentOutboxPostgresTest {
  @Test void rollbackRetryLeaseRecoveryAndLostAcknowledgementPreserveEventIdentity() throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name="pdpa_outbox_"+UUID.randomUUID().toString().replace("-","");
    String[] credentials=uri.getUserInfo().split(":",2);
    String jdbc="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    try(Connection admin=DriverManager.getConnection(jdbc+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("create database "+name);
      Database db=null; ConsentNotificationOutbox outbox=null;
      try {
        String url="postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+name;
        var environment=new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("fixture",Json.map("PDPA_DATABASE_URL",url,"WORKBENCH_GATEWAY_URL","http://fixture.invalid")));
        var env=new Env(environment); db=new Database(env); final Database store=db;
        db.update("pdpa","create schema cars");
        db.update("pdpa",Resources.text("sql/pdpa-notification-outbox.sql"));
        var user=new User("fixture","alice","Fixture","fixture@example.invalid",List.of("sup"),Map.of(),"fixture");
        var result=Json.map("operationId",UUID.randomUUID().toString(),"batch",Json.map("createdRecords",1,"updatedRecords",0,"accountCount",1));
        assertThrows(IllegalStateException.class,()->store.transaction("pdpa",false,tx->{ConsentNotificationOutbox.capture(tx,user,"CREATE",result);throw new IllegalStateException("rollback");}));
        assertEquals(0,((Number)db.query("pdpa","select count(*) as n from cars.pdpa_notification_outbox").getFirst().get("n")).intValue());
        db.transaction("pdpa",false,tx->{ConsentNotificationOutbox.capture(tx,user,"CREATE",result);return null;});
        FeatureHttp http=mock(FeatureHttp.class);
        when(http.call(anyString(),any(),isNull(),any(Duration.class))).thenThrow(new IllegalStateException("unavailable")).thenReturn(true);
        outbox=new ConsentNotificationOutbox(db,http,env);
        outbox.dispatch();
        var row=db.query("pdpa","select attempts,delivered_at,lease_token from cars.pdpa_notification_outbox").getFirst();
        assertEquals(1,((Number)row.get("attempts")).intValue());assertNull(row.get("delivered_at"));assertNull(row.get("lease_token"));
        db.update("pdpa","update cars.pdpa_notification_outbox set next_attempt_at=now(),lease_until=now()+interval '1 minute'");
        outbox.dispatch();verify(http,times(1)).call(anyString(),any(),isNull(),any(Duration.class));
        db.update("pdpa","update cars.pdpa_notification_outbox set lease_until=now()-interval '1 second'");
        outbox.dispatch();
        assertNotNull(db.query("pdpa","select delivered_at from cars.pdpa_notification_outbox").getFirst().get("delivered_at"));
        // Retry after a lost acknowledgement sends exactly the same immutable event.
        db.update("pdpa","update cars.pdpa_notification_outbox set delivered_at=null,next_attempt_at=now()");
        outbox.dispatch();
        verify(http,times(3)).call(eq("http://fixture.invalid/internal/features/pdpa-notification"),eq(ConsentNotificationMessages.pdpa(user,"CREATE",result)),isNull(),eq(Duration.ofSeconds(10)));
      } finally {
        if(outbox!=null)outbox.stop();if(db!=null)db.close();
        admin.createStatement().execute("drop database "+name+" with (force)");
      }
    }
  }
}
