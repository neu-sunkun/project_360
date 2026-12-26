package com.uobkh.pif.messaging;

import com.uobkh.pif.config.PifProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The task queue's binding to Workflow Service's {@code workflow.tasks} exchange keeps being declared until it exists,
 * and again after it disappears, while the connection stays up (the EKS dev broker restart). Real RabbitMQ; the
 * scheduler is played by calling {@code tick()} as Awaitility polls.
 */
@Testcontainers(disabledWithoutDocker = true)
class TaskTopologyKeeperIntegrationTest {
    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");

    private final PifProperties.Messaging messaging = new PifProperties.Messaging("workflow-service", "workflow.tasks",
            "pif.tasks", "pif.#", "pif.tasks.dlx", "pif.tasks.dlq", "workflow.task-results", "workflow.task-result.v1",
            "notification", "notification.send.v1", 1000, 20, 10, Duration.ofSeconds(10));
    private CachingConnectionFactory connections;
    private RabbitAdmin broker;
    private RabbitTemplate rabbit;
    private TaskTopologyKeeper keeper;

    @BeforeEach
    void wire() {
        connections = new CachingConnectionFactory(RABBIT.getHost(), RABBIT.getAmqpPort());
        connections.setUsername(RABBIT.getAdminUsername());
        connections.setPassword(RABBIT.getAdminPassword());
        broker = new RabbitAdmin(connections);
        broker.deleteExchange("workflow.tasks");
        broker.deleteQueue("pif.tasks");
        broker.deleteQueue("pif.tasks.dlq");
        rabbit = new RabbitTemplate(connections);
        var topology = new RabbitTopology().pifTaskTopology(new PifProperties(null, null, null, null, null, null,
                messaging, null));
        keeper = new TaskTopologyKeeper(topology, connections, Clock.systemUTC(),
                Duration.ofMillis(200), Duration.ofMillis(800), Duration.ofSeconds(1));
    }

    @AfterEach
    void close() {
        connections.destroy();
    }

    @Test
    void theBindingIsDeclaredOnceWorkflowServiceHasDeclaredItsExchange() {
        keeper.tick();
        assertThat(broker.getQueueProperties("pif.tasks")).as("own queue declared at once").isNotNull();
        assertThat(delivered()).as("no exchange yet, so no binding").isFalse();

        broker.declareExchange(new TopicExchange("workflow.tasks", true, false));

        await().atMost(Duration.ofSeconds(5)).pollInterval(Duration.ofMillis(100))
                .until(() -> { keeper.tick(); return delivered(); });
    }

    @Test
    void aBindingThatDisappearsIsDeclaredAgain() {
        broker.declareExchange(new TopicExchange("workflow.tasks", true, false));
        keeper.tick();
        assertThat(delivered()).isTrue();

        broker.removeBinding(new Binding("pif.tasks", Binding.DestinationType.QUEUE, "workflow.tasks", "pif.#", null));
        assertThat(delivered()).as("binding removed").isFalse();

        await().atMost(Duration.ofSeconds(5)).pollInterval(Duration.ofMillis(100))
                .until(() -> { keeper.tick(); return delivered(); });
    }

    /** Publishes a pif.send-order request as Workflow Service would and reports whether pif.tasks received it. */
    private boolean delivered() {
        broker.purgeQueue("pif.tasks", false);
        AtomicReference<Boolean> routed = new AtomicReference<>(true);
        try {
            rabbit.invoke(operations -> {
                operations.send("workflow.tasks", "pif.send-order",
                        new Message("{}".getBytes(StandardCharsets.UTF_8)));
                return null;
            });
        } catch (RuntimeException noExchange) {
            routed.set(false);
        }
        Message received = rabbit.receive("pif.tasks", 500);
        return routed.get() && received != null;
    }
}
