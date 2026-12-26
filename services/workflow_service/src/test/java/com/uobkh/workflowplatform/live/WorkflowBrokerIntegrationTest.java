package com.uobkh.workflowplatform.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;

@Testcontainers(disabledWithoutDocker=true)
class WorkflowBrokerIntegrationTest {
    static final String PASSWORD="synthetic_broker_fixture_only_123456789";
    @Container static final GenericContainer<?> rabbit=new GenericContainer<>("rabbitmq:4.1-management-alpine")
            .withEnv("RABBITMQ_DEFAULT_USER","workflow-service").withEnv("RABBITMQ_DEFAULT_PASS",PASSWORD).withExposedPorts(5672)
            .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forLogMessage(".*Server startup complete.*\\n",1));
    @Test void confirmedDomainEventsReachDurableQueueAndEveryLiveSubscriber()throws Exception{
        Path key=Files.createTempFile("workflow-broker-fixture-",".password");Files.writeString(key,PASSWORD);
        var env=new MockEnvironment().withProperty("workflow.live.enabled","true").withProperty("workflow.live.rabbit.host",rabbit.getHost())
                .withProperty("workflow.live.rabbit.port",rabbit.getMappedPort(5672).toString()).withProperty("workflow.live.rabbit.password-file",key.toString());
        var broker=new WorkflowBroker(env,new ObjectMapper());ReflectionTestUtils.setField(broker,"events",mock(org.springframework.context.ApplicationEventPublisher.class));
        try{
            var seen=new AtomicReference<WorkflowChanges.Change>();broker.subscribe(seen::set);
            var event=new WorkflowChanges.Change(UUID.randomUUID().toString(),"TASK_APPROVED","fixture-process","fixture-actor",null,"42");
            broker.publish(event);
            await().atMost(Duration.ofSeconds(5)).untilAsserted(()->assertThat(seen.get()).isEqualTo(event));
            var factory=new ConnectionFactory();factory.setHost(rabbit.getHost());factory.setPort(rabbit.getMappedPort(5672));factory.setUsername("workflow-service");factory.setPassword(PASSWORD);
            try(var connection=factory.newConnection();var channel=connection.createChannel()){
                var stored=channel.basicGet(WorkflowBroker.CASE_QUEUE,true);assertThat(stored).isNotNull();
                assertThat(stored.getProps().getMessageId()).isEqualTo(event.id());assertThat(stored.getProps().getDeliveryMode()).isEqualTo(2);
                assertThat(new ObjectMapper().readValue(stored.getBody(),WorkflowChanges.Change.class)).isEqualTo(event);
                channel.exchangeDeclare("workbench-inbox","direct",true);channel.queueDeclare("workbench-inbox.notify.v1",true,false,false,Map.of());channel.queueBind("workbench-inbox.notify.v1","workbench-inbox","workbench-inbox.notify.v1");
                broker.inbox("cases","fixture-message",Map.of("eventId",event.id()));
                var notification=channel.basicGet("workbench-inbox.notify.v1",true);assertThat(notification).isNotNull();
                assertThat(notification.getProps().getUserId()).isEqualTo("workflow-service");
                assertThat(new ObjectMapper().readTree(notification.getBody()).path("kind").asText()).isEqualTo("cases");
            }
        }finally{broker.close();Files.deleteIfExists(key);}
    }
}
