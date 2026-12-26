package com.uobkh.caseapi.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

@EnabledIfEnvironmentVariable(named="RECOVERY_PROBE_DB_URL",matches=".*recovery_probe.*")
class CaseResultHttpPostgresTest {
    @TempDir Path directory;
    @Test void lostHttpAcknowledgementRetriesTheSameDurableEventWithoutResurrectingAClearedAlert() throws Exception {
        var f=new CaseRecoveryPostgresTest();f.setup();
        f.db.execute("CREATE TABLE fixture_receipts(event_id UUID PRIMARY KEY); CREATE TABLE fixture_notifications(event_id UUID PRIMARY KEY,creator_id TEXT,status TEXT)");
        var json=new ObjectMapper();var lost=new AtomicBoolean(true);String key="fixture-case-result-key-000000000000000000";
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/notifications/internal/case-results",exchange->{
            try {
                if(!key.equals(exchange.getRequestHeaders().getFirst("X-Workflow-Service-Key"))){exchange.sendResponseHeaders(401,-1);return;}
                Map<?,?> event=json.readValue(exchange.getRequestBody(),Map.class);UUID id=UUID.fromString(event.get("eventId").toString());
                f.tx.executeWithoutResult(tx->{
                    if(f.db.update("INSERT INTO fixture_receipts(event_id) VALUES(?) ON CONFLICT DO NOTHING",id)>0)
                        f.db.update("INSERT INTO fixture_notifications VALUES(?,?,?)",id,event.get("creatorId"),event.get("status"));
                });
                exchange.sendResponseHeaders(lost.getAndSet(false)?503:200,-1);
            }finally{exchange.close();}
        });server.start();
        try {
            Path credential=directory.resolve("gateway.key");Files.writeString(credential,key);
            var env=new MockEnvironment()
                    .withProperty("workbench-rbac.base-url","http://127.0.0.1:"+server.getAddress().getPort())
                    .withProperty("execution-recovery.gateway-key-file",credential.toString());
            var publisher=new CaseResultPublisher(env,json);
            var first=new CaseResultNotifications(f.db,f.tx,Clock.fixed(f.now,ZoneOffset.UTC),publisher,mock(ApplicationEventPublisher.class));
            f.tx.executeWithoutResult(tx->first.capture(f.id,"COMPLETED"));first.dispatch();
            assertThat(f.count("fixture_notifications")).isEqualTo(1);
            assertThat(f.db.queryForObject("SELECT delivered_at IS NULL FROM case_creator_result_outbox",Boolean.class)).isTrue();
            var recovered=new CaseResultNotifications(f.db,f.tx,Clock.fixed(f.now.plusSeconds(60),ZoneOffset.UTC),publisher,mock(ApplicationEventPublisher.class));
            recovered.dispatch();assertThat(f.count("fixture_notifications")).isEqualTo(1);
            assertThat(f.db.queryForObject("SELECT delivered_at IS NOT NULL FROM case_creator_result_outbox",Boolean.class)).isTrue();
            f.db.update("DELETE FROM fixture_notifications");f.db.update("UPDATE case_creator_result_outbox SET delivered_at=NULL");
            recovered.dispatch();assertThat(f.count("fixture_notifications")).isZero();assertThat(f.count("fixture_receipts")).isEqualTo(1);
        }finally{server.stop(0);}
    }
}
