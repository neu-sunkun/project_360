package com.uobkh.caseapi.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.*;
import com.uobkh.caseapi.access.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual isolated broker + PostgreSQL; no application stack or real approvals. */
@EnabledIfEnvironmentVariable(named="RECOVERY_PROBE_DB_URL",matches=".*recovery_probe.*")
class CaseBrokerRecoveryTest {
    CaseRecoveryPostgresTest state; CaseLiveChanges feed; CaseChangeStore store;
    Connection publisherConnection;Channel publisher;Path password;
    org.springframework.web.servlet.mvc.method.annotation.SseEmitter browser;
    @BeforeEach void setup() throws Exception {
        state=new CaseRecoveryPostgresTest();state.setup();store=spy(state.changes);
        var factory=new ConnectionFactory();factory.setHost("recovery-probe-rabbit");factory.setUsername("workflow-service");factory.setPassword("fixture-only");
        publisherConnection=factory.newConnection("case-recovery-fixture");publisher=publisherConnection.createChannel();
        publisher.exchangeDeclare("workflow-changes","topic",true);publisher.queueDeclare("workflow-changes.cases",true,false,false,Map.of());
        publisher.queueBind("workflow-changes.cases","workflow-changes","workflow.changed");publisher.queuePurge("workflow-changes.cases");publisher.confirmSelect();
        password=Files.createTempFile("case-recovery-fixture-",".txt");Files.writeString(password,"fixture-only");
        var access=mock(CaseAccess.class);var scope=new CaseAccess.Scope("owner",false,Set.of()).reading(true);
        var identity=new WorkbenchRbac.Context("owner",List.of(),List.of());when(access.scope()).thenReturn(scope);when(access.identity("Bearer fixture")).thenReturn(identity);when(access.resolve(identity)).thenReturn(scope);
        var env=new MockEnvironment().withProperty("workflow.live.enabled","true").withProperty("workflow.live.rabbit.host","recovery-probe-rabbit")
            .withProperty("workflow.live.rabbit.username","workflow-service").withProperty("workflow.live.rabbit.password-file",password.toString());
        feed=spy(new CaseLiveChanges(env,new ObjectMapper(),state.cases,access,store));state.feed=feed;
        feed.connect();assertThat(feed.connection).isNotNull();
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer fixture");browser=feed.open(request,new MockHttpServletResponse(),"");
    }
    @AfterEach void cleanup() throws Exception {
        if(feed!=null)feed.close();if(publisherConnection!=null)publisherConnection.close();if(password!=null)Files.deleteIfExists(password);
    }
    void publish(UUID id) throws Exception {
        byte[] body=new ObjectMapper().writeValueAsBytes(Map.of("id",id.toString(),"type","task-change","processId","fixture-1","actor","owner","caseId",Long.toString(state.id)));
        publisher.basicPublish("workflow-changes","workflow.changed",new AMQP.BasicProperties.Builder().userId("workflow-service").deliveryMode(2).build(),body);publisher.waitForConfirmsOrDie(5000);
    }
    void await(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        while(!condition.getAsBoolean()) {if(System.nanoTime()>deadline)fail("Fixture condition timed out");Thread.sleep(20);}
    }
    @Test void brokerAckFollowsDurableHandoffAndWorkerNotifiesOpenViewer() throws Exception {
        String before=feed.viewers.get(browser).revision;publish(UUID.randomUUID());
        await(()->state.count("case_live_work")==1);Thread.sleep(100);
        assertThat(publisher.queueDeclarePassive("workflow-changes.cases").getMessageCount()).isZero();
        assertThat(state.db.queryForObject("SELECT processed_at IS NULL FROM case_live_work",Boolean.class)).isTrue();
        var worker=state.worker(state.now);try {worker.tick();}finally {worker.stop();}
        assertThat(feed.viewers.get(browser).revision).isNotEqualTo(before);verify(state.cases).synchronizeWorkflow(state.id,"workflow-events");
    }
    @Test void failedDatabaseHandoffRetainsDeliveryUntilConnectionRecovery() throws Exception {
        doThrow(new IllegalStateException("fixture database unavailable")).when(store).accept(any(),anyLong());
        publish(UUID.randomUUID());await(()->!feed.consumer.isOpen());assertThat(state.count("case_live_work")).isZero();
        doCallRealMethod().when(store).accept(any(),anyLong());
        feed.connect();await(()->state.count("case_live_work")==1);
        assertThat(feed.viewers).containsKey(browser);
    }
    @Test void durableBacklogAndDuplicateDeliveryRecoverWithoutRepeatingProjection() throws Exception {
        UUID id=UUID.randomUUID();feed.connection.close();publish(id);publish(id);
        assertThat(publisher.queueDeclarePassive("workflow-changes.cases").getMessageCount()).isEqualTo(2);
        feed.connect();await(()->state.count("case_live_work")==1);Thread.sleep(150);
        var worker=state.worker(state.now);try {worker.tick();worker.tick();}finally {worker.stop();}
        verify(state.cases).synchronizeWorkflow(state.id,"workflow-events");assertThat(state.count("case_live_work")).isEqualTo(1);
    }
    @Test void crashAfterDatabaseCommitBeforeAckRedeliveryIsDeduplicated() throws Exception {
        doAnswer(invocation->{invocation.callRealMethod();feed.consumer.abort();return null;}).doCallRealMethod().when(store).accept(any(),anyLong());
        publish(UUID.randomUUID());await(()->state.count("case_live_work")==1&&!feed.consumer.isOpen());
        feed.connect();verify(store,timeout(8000).atLeast(2)).accept(any(),anyLong());assertThat(state.count("case_live_work")).isEqualTo(1);
    }
}
