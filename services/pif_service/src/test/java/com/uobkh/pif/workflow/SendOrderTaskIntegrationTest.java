package com.uobkh.pif.workflow;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.messaging.Outbox;
import com.uobkh.pif.messaging.OutboxRepository;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.OrderTestData;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.order.WorkflowDecisionRepository;
import com.uobkh.pif.portal.PortalNoticeRepository;
import com.uobkh.pif.sending.EmailPlanner;
import com.uobkh.pif.sending.NotificationSender;
import com.uobkh.pif.workflow.TaskMessages.TaskRequest;
import com.uobkh.pif.workflow.TaskMessages.TaskResult;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code pif.send-order} task against a real database: what the workflow gets back and what is left queued.
 * The broker reply and Notification Service are not involved; their commands are read from the outbox.
 */
@Testcontainers(disabledWithoutDocker = true)
class SendOrderTaskIntegrationTest {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-11-27T02:36:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static DriverManagerDataSource dataSource;
    private static JdbcClient jdbc;

    private OrderRepository orders;
    private TaskHandler handler;
    private TransactionTemplate transactions;

    @BeforeAll static void migrate() {
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).schemas("pif").defaultSchema("pif").load().migrate();
        dataSource.setSchema("pif");
        jdbc = JdbcClient.create(dataSource);
    }

    @BeforeEach void reset() {
        for (String table : List.of("portal_notice", "order_audit_event", "pif_workflow_decision", "handled_task",
                "message_outbox", "pif_order", "inbound_email")) {
            jdbc.sql("DELETE FROM " + table).update();
        }
        orders = new OrderRepository(jdbc, JSON);
        PifProperties properties = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("pif", PifProperties.class);
        Outbox outbox = new Outbox(new OutboxRepository(jdbc), JSON, CLOCK);
        handler = new TaskHandler(orders, new OrderAuditRepository(jdbc, JSON), new HandledTaskRepository(jdbc),
                new WorkflowDecisionRepository(jdbc, JSON),
                new NotificationSender(new EmailPlanner(properties, "pif-test@example.com"), outbox, properties),
                outbox, properties, JSON, CLOCK, new PortalNoticeRepository(jdbc), true);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @Test
    void anOrderWhoseSenderHasNoTrCodeIsStillSentWhenItHasARegisteredEamClient() {
        // EKS dev lets an order with no sender TR code be submitted (ownership checks warn only). An EAM account
        // counts as registered, so the order reaches the send step with a registered client and no TR code.
        UUID order = submittedOrder(null, new PifOrder.Client("7000123", "Synthetic EAM client",
                "eam.client@example.com", "E001", true, "USD", new BigDecimal("150000"), PifOrder.Ownership.EAM));

        TaskResult result = transactions.execute(status -> handler.handle(sendOrder(order)));

        assertThat(result.outcome()).isEqualTo("COMPLETED");
        assertThat(result.variables()).containsEntry("pifSendOutcome", "SENT");
        assertThat(orders.find(order).orElseThrow().status()).isEqualTo(PifOrder.Status.SENT);
        assertThat(count("message_outbox WHERE message_type = 'notification.send.v1'"))
                .as("the client PIF email and the Products Desk email").isEqualTo(2);
        assertThat(count("portal_notice")).as("no TR, so no TR-owned portal notice").isZero();
    }

    private UUID submittedOrder(String trCode, PifOrder.Client client) {
        long email = jdbc.sql("""
                INSERT INTO inbound_email(message_id, mailbox_ref, from_address, subject, received_at,
                                          raw_mime, text_body, outcome, created_at)
                VALUES (:message, 'synthetic-mailbox', 'unmapped.sender@example.com', 'Synthetic', :now,
                        :raw, 'Synthetic body', 'ACCEPTED', :now) RETURNING id
                """).param("message", UUID.randomUUID().toString()).param("now", Timestamp.from(NOW))
                .param("raw", new byte[] {1}).query(Long.class).single();
        PifOrder template = OrderTestData.order();
        UUID id = UUID.randomUUID();
        orders.insert(new PifOrder(id, email, trCode, "unmapped.sender@example.com", "unmapped.sender@example.com",
                PifOrder.Status.AWAITING_VERIFICATION, 1, template.fields(), template.underlyings(), List.of(client),
                template.feeRemarks(), null, null, null, null, null, null, null, null, null, null, NOW, NOW));
        orders.attachCase(id, 30L, "PIF-202611-0000030", "proc-30", null, NOW);
        orders.markSubmitted(id, 1, "tester@uobkh.com", Map.of(), NOW);
        return id;
    }

    private static TaskRequest sendOrder(UUID order) {
        return new TaskRequest(UUID.randomUUID().toString(), "send-task", TaskHandler.SEND_ORDER, "proc-30",
                "proc-30", order.toString(), "30", "PIF-202611-0000030",
                Map.of("pifOrderId", order.toString(), "pifOrderVersion", 1), NOW);
    }

    private static int count(String from) {
        return jdbc.sql("SELECT COUNT(*) FROM " + from).query(Integer.class).single();
    }
}
