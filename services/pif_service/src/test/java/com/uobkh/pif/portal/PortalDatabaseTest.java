package com.uobkh.pif.portal;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.order.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="PIF_PORTAL_TEST_DB_URL",matches=".+")
class PortalDatabaseTest {
    static JdbcClient db;static TransactionTemplate tx;static PortalAccessRepository access;static PortalNoticeRepository notices;
    static OrderRepository orders;static OrderAuditRepository audit;static PortalService service;static OrderService legacy;
    static final UUID TENANT=UUID.fromString(PortalAuthenticationTest.TENANT);
    @BeforeAll static void setup() {
        String url=System.getenv("PIF_PORTAL_TEST_DB_URL");
        // Explicit disposable database only; never default to an application connection.
        if(!url.endsWith("/pif_portal_tests")) throw new IllegalArgumentException("A disposable pif_portal_tests database is required");
        var source=new DriverManagerDataSource(url,"pif_portal_tests",System.getenv("PIF_PORTAL_TEST_DB_PASSWORD"));
        Flyway.configure().dataSource(source).schemas("pif").defaultSchema("pif").load().migrate();
        source.setConnectionProperties(new java.util.Properties() {{ setProperty("currentSchema","pif"); }});
        db=JdbcClient.create(source);tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        var json=JsonMapper.builder().build();access=new PortalAccessRepository(db);notices=new PortalNoticeRepository(db);
        orders=new OrderRepository(db,json);audit=new OrderAuditRepository(db,json);legacy=mock(OrderService.class);
        service=new PortalService(access,notices,legacy,orders,audit,Clock.systemUTC());
    }
    PortalAuthentication.Actor actor(String portal,String scope) {
        var actor=new PortalAuthentication.Actor(TENANT,UUID.randomUUID(),"Synthetic user");
        db.sql("INSERT INTO portal_identity VALUES(:t,:o,:p,:s,true)").param("t",TENANT).param("o",actor.object()).param("p",portal).param("s",scope).update();
        return actor;
    }
    UUID order(String tr,String account) {
        UUID id=UUID.randomUUID();
        long email=db.sql("INSERT INTO inbound_email(message_id,mailbox_ref,from_address,received_at,raw_mime,text_body,outcome,created_at) VALUES(:m,'synthetic','test@example.com',now(),''::bytea,'synthetic','ACCEPTED',now()) RETURNING id")
                .param("m",id.toString()).query(Long.class).single();
        db.sql("""
            INSERT INTO pif_order(id,inbound_email_id,tr_code,tr_name,tr_email,status,version,fields,underlyings,clients,created_at,updated_at)
            VALUES(:id,:email,:tr,'Synthetic TR','tr@example.com','SENT',1,'{"product":{"value":"Synthetic product","source":"EDITED"}}','[]',CAST(:clients AS jsonb),now(),now())
            """).param("id",id).param("email",email).param("tr",tr)
                .param("clients","[{\"accountNumber\":\""+account+"\",\"name\":\"Synthetic client\",\"trCode\":\""+tr+"\",\"registered\":true}]").update();
        return id;
    }
    @Test void filtersBeforePagingAndNeverAllowsOtherTrOrUnmappedIdentity() {
        String tr=UUID.randomUUID().toString().substring(0,12);var actor=actor("tr",tr);UUID mine=order(tr,"SYN-A"),other=order("other","SYN-B");
        List<UUID> ids=tx.execute(s->access.orders(tr,"",0,25));
        Long count=tx.execute(s->access.count(tr,""));
        assertThat(ids).containsExactly(mine);
        assertThat(count).isEqualTo(1);
        assertThatThrownBy(()->tx.execute(s->service.detail(actor,other))).isInstanceOf(ApiException.class);
        verifyNoInteractions(legacy);
        db.sql("UPDATE portal_identity SET enabled=false WHERE object_id=:o").param("o",actor.object()).update();
        assertThatThrownBy(()->tx.execute(s->service.detail(actor,mine))).isInstanceOf(ApiException.class);
    }
    @Test void capturesFirmSnapshotAndAcceptsExactlyOnceUnderConcurrentRequests() throws Exception {
        String firm=UUID.randomUUID().toString(),account="SYN-"+UUID.randomUUID();var actor=actor("eam",firm);
        UUID order=order("SYN-TR",account);
        db.sql("INSERT INTO portal_account_firm VALUES(:a,:f)").param("a",account).param("f",firm).update();
        tx.executeWithoutResult(s->notices.capture(orders.find(order).orElseThrow(),Instant.now()));
        var notice=notices.list(firm,false,0,25).getFirst();
        // Later account reassignment must not move historical notices between firms.
        db.sql("UPDATE portal_account_firm SET firm_key='other' WHERE account_number=:a").param("a",account).update();
        var outsider=actor("eam","other");
        assertThatThrownBy(()->tx.execute(s->{service.accept(outsider,notice.id(),1);return null;})).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->tx.execute(s->{service.accept(actor,notice.id(),2);return null;})).isInstanceOf(ApiException.class);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var one=executor.submit(()->tx.executeWithoutResult(s->service.accept(actor,notice.id(),1)));
            var two=executor.submit(()->tx.executeWithoutResult(s->service.accept(actor,notice.id(),1)));
            one.get(10,TimeUnit.SECONDS);two.get(10,TimeUnit.SECONDS);
        }
        assertThat(notices.count(firm,true)).isEqualTo(1);
        assertThat(audit.list(order)).hasSize(1).first().extracting(OrderAuditRepository.AuditEvent::eventType).isEqualTo("EAM_ACCEPTED");
        assertThatThrownBy(()->db.sql("DELETE FROM portal_acceptance WHERE notice_id=:id").param("id",notice.id()).update())
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
    @Test void projectsFourStagesAndKeepsEamAcceptanceSeparateFromClientCompletion() {
        String tr="ST-"+UUID.randomUUID().toString().substring(0,8);
        UUID review=order(tr,"DEMO-REVIEW"),waiting=order(tr,"DEMO-WAIT"),returned=order(tr,"DEMO-RETURN"),completed=order(tr,"DEMO-DONE");
        db.sql("UPDATE pif_order SET status='RECEIVED' WHERE id=:id").param("id",review).update();
        db.sql("UPDATE pif_order SET status='RETURNED' WHERE id=:id").param("id",returned).update();
        db.sql("UPDATE pif_order SET client_accepted_at=now() WHERE id=:id").param("id",completed).update();
        assertThat(access.orders(tr,"AWAITING_REVIEW",0,25)).containsExactly(review);
        assertThat(access.orders(tr,"AWAITING_ACCEPTANCE",0,25)).containsExactly(waiting);
        assertThat(access.orders(tr,"RETURNED_FOR_CORRECTION",0,25)).containsExactly(returned);
        assertThat(access.orders(tr,"COMPLETED",0,25)).containsExactly(completed);
        assertThat(access.count(tr,"AWAITING_REVIEW")).isEqualTo(1);
        assertThat(access.orderStates(tr,"",0,25)).extracting(PortalAccessRepository.OrderState::reference)
                .doesNotHaveDuplicates().allMatch(r->r.matches("PIF-\\d{4}-\\d{2}-\\d{4}"));
        String reference=access.orderState(review).reference();
        db.sql("UPDATE pif_order SET version=version+1 WHERE id=:id").param("id",review).update();
        assertThat(access.orderState(review).reference()).isEqualTo(reference);
        var eam=actor("eam","FIRM-"+tr);
        db.sql("INSERT INTO portal_account_firm VALUES('DEMO-WAIT',:firm)").param("firm","FIRM-"+tr).update();
        tx.executeWithoutResult(s->notices.capture(orders.find(waiting).orElseThrow(),Instant.now()));
        var notice=notices.list("FIRM-"+tr,false,0,25).getFirst();
        tx.executeWithoutResult(s->service.accept(eam,notice.id(),1));
        assertThat(access.orderState(waiting).businessStatus()).isEqualTo("AWAITING_ACCEPTANCE");
        assertThat(access.orders("OTHER-"+tr,"COMPLETED",0,25)).isEmpty();
    }
    @Test void receivedTimeControlsEveryPageEvenWhenCreationAndQueueOrderDiffer() {
        String suffix=UUID.randomUUID().toString().substring(0,8),tr="SORT-"+suffix,firm="F-"+suffix;
        UUID newest=order(tr,"N-"+suffix),oldest=order(tr,"O-"+suffix);
        db.sql("UPDATE inbound_email SET received_at=:at WHERE id=(SELECT inbound_email_id FROM pif_order WHERE id=:id)")
                .param("at",java.sql.Timestamp.from(Instant.parse("2026-11-05T02:00:00Z"))).param("id",newest).update();
        db.sql("UPDATE inbound_email SET received_at=:at WHERE id=(SELECT inbound_email_id FROM pif_order WHERE id=:id)")
                .param("at",java.sql.Timestamp.from(Instant.parse("2026-11-04T02:00:00Z"))).param("id",oldest).update();
        db.sql("UPDATE pif_order SET created_at='2026-11-01T00:00:00Z' WHERE id=:id").param("id",newest).update();
        db.sql("UPDATE pif_order SET created_at='2026-11-03T00:00:00Z' WHERE id=:id").param("id",oldest).update();
        assertThat(access.orders(tr,"AWAITING_ACCEPTANCE",0,1)).containsExactly(newest);
        assertThat(access.orders(tr,"AWAITING_ACCEPTANCE",1,1)).containsExactly(oldest);
        db.sql("INSERT INTO portal_account_firm VALUES(:a,:f),(:b,:f)").param("a","N-"+suffix).param("b","O-"+suffix).param("f",firm).update();
        tx.executeWithoutResult(s->notices.capture(orders.find(newest).orElseThrow(),Instant.parse("2026-11-05T03:00:00Z")));
        tx.executeWithoutResult(s->notices.capture(orders.find(oldest).orElseThrow(),Instant.parse("2026-11-05T04:00:00Z")));
        assertThat(notices.list(firm,false,0,1)).extracting(PortalNoticeRepository.Notice::orderId).containsExactly(newest);
        assertThat(notices.list(firm,false,1,1)).extracting(PortalNoticeRepository.Notice::orderId).containsExactly(oldest);
        var eam=actor("eam",firm);
        for(var notice:notices.list(firm,false,0,25))tx.executeWithoutResult(s->service.accept(eam,notice.id(),1));
        assertThat(notices.list(firm,true,0,1)).extracting(PortalNoticeRepository.Notice::orderId).containsExactly(newest);
    }
    @Test void syntheticRevisionsPreservePriorEvidenceAndRealNoticesKeepAllVersions() {
        String suffix=UUID.randomUUID().toString(),firm="REV-"+suffix,account="REV-A-"+suffix;
        UUID id=order("REV-TR",account);
        db.sql("INSERT INTO portal_account_firm VALUES(:a,:f)").param("a",account).param("f",firm).update();
        tx.executeWithoutResult(s->notices.capture(orders.find(id).orElseThrow(),Instant.now()));
        var original=notices.list(firm,false,0,25).getFirst();
        db.sql("UPDATE pif_order SET version=2 WHERE id=:id").param("id",id).update();
        tx.executeWithoutResult(s->notices.capture(orders.find(id).orElseThrow(),Instant.now()));
        assertThat(notices.list(firm,false,0,25)).hasSize(2);
        db.sql("UPDATE inbound_email SET mailbox_ref='local-status-sql-sample:v1:synthetic' WHERE id=(SELECT inbound_email_id FROM pif_order WHERE id=:id)").param("id",id).update();
        assertThat(notices.list(firm,false,0,25)).hasSize(1).first().extracting(PortalNoticeRepository.Notice::version).isEqualTo(2);
        assertThat(notices.count(firm,false)).isEqualTo(1);
        assertThat(notices.orderForFirm(original.id(),firm,1)).isEmpty();
        assertThat(db.sql("SELECT count(*) FROM portal_notice WHERE order_id=:id").param("id",id).query(Long.class).single()).isEqualTo(2);
    }
}
