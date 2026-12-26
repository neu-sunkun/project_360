package com.uobkh.pif;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.extraction.OrderExtractor.Source;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.intake.MailboxPoller;
import com.uobkh.pif.intake.OrderMailbox;
import com.uobkh.pif.order.OrderDtos.FieldView;
import com.uobkh.pif.order.OrderDtos.OrderDetail;
import com.uobkh.pif.order.OrderDtos.OrderSummary;
import com.uobkh.pif.order.OrderEditor;
import com.uobkh.pif.order.OrderService;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.OrderValidation;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.sending.EmailPreviewer;
import com.uobkh.pif.sending.NotificationClient;
import com.uobkh.pif.sending.NotificationSender;
import com.uobkh.pif.order.PifOrder.Status;
import com.uobkh.pif.workflow.WorkflowClients;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The whole PIF skeleton against real PostgreSQL and RabbitMQ: an order email in the mailbox becomes an order with
 * a case, the verifier edits and submits it, and the workflow's send request produces the PIF and order emails and
 * the reply. The two HTTP calls to the workflow platform are mocked; Workflow Service's exchanges are declared here.
 */
@Testcontainers(disabledWithoutDocker = true)
// Close the context when this class ends, before Testcontainers stops the database it polls.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties = {
        "pif.intake.provider=MAILPIT",
        "pif.intake.require-authenticated-sender=false",
        // The test drives the poller itself.
        "pif.intake.poll-interval-ms=3600000",
        "pif.messaging.outbox-poll-interval-ms=200",
        "pif.messaging.task-producer=guest",
        "spring.rabbitmq.listener.simple.concurrency=2"
})
class PifFlowIntegrationTest {
    private static final String NOTIFICATIONS = "test.notifications";
    private static final String RESULTS = "test.task-results";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");

    /** Workflow Service and Notification Service own these exchanges; the test stands in for them. */
    @BeforeAll
    static void declareOtherServicesExchanges() throws Exception {
        CachingConnectionFactory connections = new CachingConnectionFactory(RABBIT.getHost(), RABBIT.getAmqpPort());
        connections.setUsername(RABBIT.getAdminUsername());
        connections.setPassword(RABBIT.getAdminPassword());
        RabbitAdmin admin = new RabbitAdmin(connections);
        TopicExchange tasks = new TopicExchange("workflow.tasks");
        DirectExchange results = new DirectExchange("workflow.task-results");
        DirectExchange notification = new DirectExchange("notification");
        admin.declareExchange(tasks);
        admin.declareExchange(results);
        admin.declareExchange(notification);
        admin.declareQueue(new Queue(NOTIFICATIONS));
        admin.declareQueue(new Queue(RESULTS));
        admin.declareBinding(new Binding(NOTIFICATIONS, Binding.DestinationType.QUEUE, "notification",
                "notification.send.v1", null));
        admin.declareBinding(new Binding(RESULTS, Binding.DestinationType.QUEUE, "workflow.task-results",
                "workflow.task-result.v1", null));
        connections.destroy();
        RABBIT.execInContainer("rabbitmqctl", "add_user", "intruder", "intruder-password");
        RABBIT.execInContainer("rabbitmqctl", "set_permissions", "-p", "/", "intruder", "^$", ".*", "^$");
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }

    @TestConfiguration
    static class FakeMailboxConfiguration {
        @Bean
        @Primary
        FakeMailbox fakeMailbox() {
            return new FakeMailbox();
        }
    }

    @MockitoBean WorkflowClients workflow;
    @MockitoBean NotificationClient notifications;
    @MockitoSpyBean NotificationSender sender;
    @Autowired FakeMailbox mailbox;
    @Autowired MailboxPoller poller;
    @Autowired OrderService orders;
    @Autowired OrderRepository orderRepository;
    @Autowired InboundEmailRepository emails;
    @Autowired RabbitTemplate rabbit;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    private static final String WORKFLOW_TEST_ACTOR =
            "entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    private static final String PROOF = "Bearer synthetic.proof.token";

    @BeforeEach
    void reset() {
        for (String table : List.of("handled_task", "message_outbox", "order_audit_event", "pif_workflow_decision", "pif_order",
                "inbound_email")) {
            jdbc.sql("DELETE FROM " + table).update();
        }
        drain(NOTIFICATIONS);
        drain(RESULTS);
        drain("pif.tasks.dlq");
        when(workflow.createCase(anyMap(), anyString()))
                .thenReturn(new WorkflowClients.StartedCase(42, "PIF-202610-0000001", "proc-1", null));
        when(workflow.prepareDecision(anyString(), anyString(), any(Long.class), anyMap(), anyString())).thenAnswer(invocation -> {
            String taskKey = invocation.getArgument(0);
            String process = invocation.getArgument(1);
            long caseId = invocation.getArgument(2);
            @SuppressWarnings("unchecked") Map<String, Object> variables = invocation.getArgument(3);
            String actor = invocation.getArgument(4);
            String occurrence = UUID.nameUUIDFromBytes((process + taskKey + variables + actor).getBytes()).toString();
            return new WorkflowClients.WorkflowDecision(occurrence, process, caseId, taskKey + "-" + occurrence, taskKey,
                    "PIF-202610-0000001", 1L, variables, actor);
        });
        when(workflow.deliverDecision(any())).thenReturn(WorkflowClients.Recorded.COMPLETED);
        when(notifications.latestVersion(anyString())).thenReturn(1);
        when(notifications.template("pif.client-confirmation", 1)).thenReturn(new NotificationClient.TemplateVersion(
                "pif.client-confirmation", 1, "PIF {{product}}", "Dear {{clientName}}, {{clientCurrency}} {{clientAmount}}",
                null));
        when(notifications.template("pif.order-desk", 1)).thenReturn(new NotificationClient.TemplateVersion(
                "pif.order-desk", 1, "Order {{clientNames}}", "{{#clients}}{{name}} {{amount}};{{/clients}} {{feeRemarks}}",
                null));
        when(notifications.groupMembers("pif.products-desk"))
                .thenReturn(List.of(new NotificationClient.Address("desk@example.com", "Products Desk")));
    }

    @Test
    void theReviewerSplitsTheOrderAndPreviewsTheEmailsWithoutSaving() {
        mailbox.deliver("marcus.tan@example.com", "Order: FCN for Lim Wei Jie",
                com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        OrderEditor.Changes split = new OrderEditor.Changes(null, null, List.of(
                new OrderEditor.ClientChange("1000123", "usd", new BigDecimal("100000")),
                new OrderEditor.ClientChange("1000456", "USD", new BigDecimal("50000"))), true, "40bps upfront");

        EmailPreviewer.Preview preview = orders.preview(id, split);

        assertThat(preview.problems()).isEmpty();
        assertThat(preview.emails()).extracting(EmailPreviewer.RenderedEmail::accountNumber,
                        EmailPreviewer.RenderedEmail::textBody)
                .containsExactly(tuple("1000123", "Dear Lim Wei Jie, USD 100000"),
                        tuple("1000456", "Dear Rajesh Kumar, USD 50000"),
                        tuple(null, "Lim Wei Jie 100000;Rajesh Kumar 50000; 40bps upfront"));
        assertThat(orders.detail(id).version()).as("the preview saves nothing").isEqualTo(1);

        OrderDetail saved = orders.edit(id, 1, split, "ops", WORKFLOW_TEST_ACTOR, PROOF);
        assertThat(saved.clients()).extracting(PifOrder.Client::name, PifOrder.Client::currency)
                .containsExactly(tuple("Lim Wei Jie", "USD"), tuple("Rajesh Kumar", "USD"));
        assertThat(saved.feeRemarks()).isEqualTo("40bps upfront");
        assertThat(saved.flags()).isEmpty();

        OrderDetail noSpot = orders.edit(id, 2, new OrderEditor.Changes(null,
                List.of(new OrderEditor.UnderlyingChange("FUTU US", "Futu Holdings", null)), null, false, null), "ops", WORKFLOW_TEST_ACTOR, PROOF);
        assertThat(noSpot.canSubmit()).isFalse();
        assertThat(noSpot.flags()).extracting(OrderValidation.Flag::code).containsExactly("UNDERLYING_WITHOUT_SPOT");

        assertThat(orders.list(Set.of(Status.AWAITING_VERIFICATION), 0, 25).items()).singleElement()
                .satisfies(summary -> assertThat(summary.product()).isEqualTo("Autocallable Fixed Coupon Note"));
        assertThat(orders.list(Set.of(Status.SENT), 0, 25).totalElements()).isZero();
    }

    @Test
    void anOrderEmailIsExtractedVerifiedSubmittedAndSent() {
        mailbox.deliver("marcus.tan@example.com", "Order: FCN for Lim Wei Jie",
                com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();

        OrderDetail order = orders.detail(onlyOrderId());
        assertThat(order.status()).isEqualTo(Status.AWAITING_VERIFICATION);
        assertThat(order.caseNumber()).isEqualTo("PIF-202610-0000001");
        assertThat(order.clients()).singleElement().satisfies(client -> {
            assertThat(client.name()).isEqualTo("Lim Wei Jie");
            assertThat(client.email()).isEqualTo("lim.weijie@example.com");
            assertThat(client.registered()).isTrue();
        });
        assertThat(field(order, "issuer").value()).isEqualTo("SocGen");
        assertThat(order.canSubmit()).isTrue();
        verify(workflow).createCase(any(), eq("marcus.tan@example.com"));

        assertThat(order.underlyings()).extracting(PifOrder.Underlying::ticker, PifOrder.Underlying::spot)
                .containsExactly(tuple("FUTU US", "142.30"), tuple("GOOGL US", "178.55"));
        assertThat(order.clients().getFirst().amount()).isEqualByComparingTo("150000");
        assertThat(order.feeRemarks()).contains("50bps upfront");
        assertThat(field(order, "side").internal()).isTrue();

        assertThatThrownBy(() -> orders.edit(order.id(), order.version() + 1, fieldChange("quoteId", "Q-1"), "ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOf(ApiException.class).hasMessageContaining("changed since it was loaded");
        OrderDetail edited = orders.edit(order.id(), order.version(), fieldChange("quoteId", "Q-1"), "ops", WORKFLOW_TEST_ACTOR, PROOF);
        assertThat(edited.version()).isEqualTo(2);
        assertThat(field(edited, "quoteId").source()).isEqualTo(Source.EDITED);

        // A template newer than the one previewed refuses Submit, so the reviewer previews again.
        assertThatThrownBy(() -> orders.submitAs(order.id(), 2, Map.of("pif.client-confirmation", 0), "ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOf(ApiException.class).hasMessageContaining("changed since the preview");
        String workflowActor = "entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
        OrderDetail submitted = orders.submitAs(order.id(), 2, Map.of("pif.client-confirmation", 1), "ops", workflowActor, PROOF);
        assertThat(submitted.status()).isEqualTo(Status.SUBMITTED);
        assertThat(submitted.submittedBy()).isEqualTo("ops");
        assertThat(submitted.templateVersions()).containsEntry("pif.client-confirmation", 1)
                .containsEntry("pif.order-desk", 1);
        verify(workflow).deliverDecision(argThat(decision -> workflowActor.equals(decision.actor())));

        String requestId = UUID.randomUUID().toString();
        requestTask("guest", requestId, "pif.send-order", order.id(), 2);
        JsonNode result = receive(RESULTS);
        assertThat(result.get("requestId").asString()).isEqualTo(requestId);
        assertThat(result.get("variables").get("pifSendOutcome").asString()).isEqualTo("SENT");
        assertThat(orders.detail(order.id()).status()).isEqualTo(Status.SENT);

        List<JsonNode> notifications = List.of(receive(NOTIFICATIONS), receive(NOTIFICATIONS));
        assertThat(notifications).extracting(n -> n.get("template").get("key").asString())
                .containsExactlyInAnyOrder("pif.client-confirmation", "pif.order-desk");
        JsonNode client = notifications.stream()
                .filter(n -> n.get("template").get("key").asString().equals("pif.client-confirmation"))
                .findFirst().orElseThrow();
        assertThat(client.get("recipients").get("to").get(0).get("email").asString())
                .isEqualTo("lim.weijie@example.com");
        assertThat(client.get("recipients").get("cc").get(0).get("email").asString())
                .isEqualTo("marcus.tan@example.com");
        assertThat(client.get("data").get("quoteId").asString()).isEqualTo("Q-1");
        assertThat(client.get("data").get("clientAmount").asString()).isEqualTo("150000");
        assertThat(client.get("template").get("version").asInt()).isEqualTo(1);
        // Nothing internal is in a client's PIF data.
        for (String internal : List.of("reofferPrice", "clientPrice", "side", "feeRemarks", "clients", "clientNames")) {
            assertThat(client.get("data").has(internal)).as(internal).isFalse();
        }
        JsonNode desk = notifications.stream()
                .filter(n -> n.get("template").get("key").asString().equals("pif.order-desk"))
                .findFirst().orElseThrow();
        assertThat(desk.get("recipients").get("groups").get(0).asString()).isEqualTo("pif.products-desk");
        assertThat(desk.get("data").get("feeRemarks").asString()).contains("50bps upfront");
        assertThat(desk.get("data").get("reofferPrice").asString()).isEqualTo("99.5000%");
        assertThat(client.get("correlation").get("source").asString()).isEqualTo("pif");

        // A redelivered request gets the same reply and sends nothing again.
        requestTask("guest", requestId, "pif.send-order", order.id(), 2);
        assertThat(receive(RESULTS).get("variables").get("pifSendOutcome").asString()).isEqualTo("SENT");
        assertThat(rabbit.receive(NOTIFICATIONS, 1000)).isNull();
    }

    @Test
    void pifReviewQueuesTheApprovedBodiesAndRecipientsEvenIfTheDeskGroupChanges() {
        mailbox.deliver("marcus.tan@example.com", "Order for preview approval",
                com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        var deskMembers = List.of(new NotificationClient.Address("desk@example.com", "Desk A"),
                new NotificationClient.Address("desk2@example.com", "Desk B"));
        var changedDesk = List.of(new NotificationClient.Address("changed@example.com", "Changed desk"));
        when(notifications.groupMembers("pif.products-desk")).thenReturn(deskMembers);
        when(notifications.template("pif.order-desk", 1)).thenReturn(new NotificationClient.TemplateVersion(
                "pif.order-desk", 1, "Order for {{recipient.name}}", "Dear {{recipient.name}}, {{feeRemarks}}",
                "<p>{{recipient.name}} · {{feeRemarks}}</p>"));

        var unsaved = orders.previewReviewed(id, fieldChange("product", "Unsaved product"));
        var noChanges = new OrderEditor.Changes(null, null, null, false, null);
        var saved = orders.previewReviewed(id, noChanges);
        assertThat(saved.problems()).isEmpty();
        assertThat(saved.emails()).hasSize(3);
        assertThat(saved.approvalToken()).isNotBlank();
        assertThatThrownBy(() -> orders.submitReviewed(id, 1, null, "ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PREVIEW_REQUIRED"));
        assertThatThrownBy(() -> orders.submitReviewed(id, 1, unsaved.approvalToken(), "ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PREVIEW_OUTDATED"));

        String approvalToken = saved.approvalToken();
        when(notifications.groupMembers("pif.products-desk")).thenReturn(changedDesk);
        assertThatThrownBy(() -> orders.submitReviewed(id, 1, approvalToken, "ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PREVIEW_OUTDATED"));
        assertThat(orders.detail(id).status()).isEqualTo(Status.AWAITING_VERIFICATION);

        verify(workflow, never()).authorize(any(), any());
        when(notifications.groupMembers("pif.products-desk")).thenReturn(deskMembers);
        assertThat(orders.submitReviewed(id, 1, approvalToken, "ops", WORKFLOW_TEST_ACTOR, PROOF).status()).isEqualTo(Status.SUBMITTED);
        when(notifications.groupMembers("pif.products-desk")).thenReturn(changedDesk);
        requestTask("guest", UUID.randomUUID().toString(), "pif.send-order", id, 1);
        assertThat(receive(RESULTS).get("variables").get("pifSendOutcome").asString()).isEqualTo("SENT");

        var previews = saved.emails();
        for (JsonNode command : List.of(receive(NOTIFICATIONS), receive(NOTIFICATIONS))) {
            var template = command.get("template");
            String key = template.get("key").asString();
            int version = template.get("version").asInt();
            var recipients = command.get("recipients");
            assertThat(recipients.has("groups")).isFalse();
            var expected = previews.stream().filter(email -> email.templateKey().equals(key)).toList();
            assertThat(recipients.get("to").size()).isEqualTo(expected.size());
            var copy = recipients.get("cc").get(0);
            assertThat(copy.get("email").asString()).isEqualTo(expected.getFirst().cc().getFirst().email());
            var source = notifications.template(key, version);
            for (int i = 0; i < expected.size(); i++) {
                var preview = expected.get(i);
                var recipient = recipients.get("to").get(i);
                assertThat(version).isEqualTo(preview.templateVersion());
                assertThat(recipient.get("email").asString()).isEqualTo(preview.to().getFirst().email());
                assertThat(recipient.get("name").asString()).isEqualTo(preview.to().getFirst().name());
                Map<String, Object> data = json.convertValue(command.get("data"),
                        new tools.jackson.core.type.TypeReference<>() { });
                data.put("recipient", json.convertValue(recipient, Map.class));
                var plain = com.samskivert.mustache.Mustache.compiler().escapeHTML(false);
                assertThat(plain.compile(source.subject()).execute(data)).isEqualTo(preview.subject());
                assertThat(plain.compile(source.textBody()).execute(data)).isEqualTo(preview.textBody());
                if (source.htmlBody() != null) {
                    assertThat(com.samskivert.mustache.Mustache.compiler().escapeHTML(true)
                            .compile(source.htmlBody()).execute(data)).isEqualTo(preview.htmlBody());
                }
            }
        }
    }

    @Test
    void fieldEditsPreserveExtendedContentAndRejectAStaleVersion() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        jdbc.sql("UPDATE pif_order SET fee_remarks = 'Internal fixture', template_versions = CAST(:versions AS jsonb) WHERE id = :id")
                .param("versions", "{\"pif.client-confirmation\":3}").param("id", id).update();
        var before = orderRepository.find(id).orElseThrow();

        orders.edit(id, before.version(), fieldChange("quoteId", "Q-COMPAT"), "ops", WORKFLOW_TEST_ACTOR, PROOF);

        var edited = orderRepository.find(id).orElseThrow();
        assertThat(edited.version()).isEqualTo(before.version() + 1);
        assertThat(edited.value("quoteId")).isEqualTo("Q-COMPAT");
        assertThat(edited.underlyings()).isEqualTo(before.underlyings());
        assertThat(edited.clients()).isEqualTo(before.clients());
        assertThat(edited.feeRemarks()).isEqualTo(before.feeRemarks());
        assertThat(edited.templateVersions()).isEqualTo(before.templateVersions());
        assertThatThrownBy(() -> orders.edit(id, before.version(), fieldChange("quoteId", "stale"), "ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOf(ApiException.class).hasMessageContaining("changed since it was loaded");
        assertThat(orderRepository.find(id).orElseThrow()).isEqualTo(edited);
        assertThat(orders.detail(id).history()).filteredOn(event -> event.eventType().equals("EDITED")).hasSize(1);
    }

    @Test
    void submitPinsTheCurrentTemplateVersionsAndRetryDoesNotRepeatTheDecision() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        jdbc.sql("UPDATE pif_order SET template_versions = CAST(:versions AS jsonb) WHERE id = :id")
                .param("versions", "{\"pif.client-confirmation\":3,\"pif.order-desk\":4}").param("id", id).update();

        orders.submitAs(id, 1, null, "ops", WORKFLOW_TEST_ACTOR, PROOF);
        var submitted = orderRepository.find(id).orElseThrow();
        orders.submitAs(id, 1, null, "ops", WORKFLOW_TEST_ACTOR, PROOF);

        assertThat(submitted.status()).isEqualTo(Status.SUBMITTED);
        // Submit pins the versions the send will use (the Notification Service's current ones), not older metadata.
        assertThat(submitted.templateVersions()).containsExactlyInAnyOrderEntriesOf(
                Map.of("pif.client-confirmation", 1, "pif.order-desk", 1));
        assertThat(orderRepository.find(id).orElseThrow()).isEqualTo(submitted);
        assertThat(orders.detail(id).history()).filteredOn(event -> event.eventType().equals("SUBMITTED")).hasSize(1);
    }

    @Test
    void unfilteredListIncludesAllStatusesAndRetainsTheTotalAcrossPages() {
        for (int i = 0; i < 3; i++) {
            mailbox.deliver("marcus.tan@example.com", "Order " + i, com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        }
        poller.poll();
        var page = orders.list(List.of(), 0, 10);
        assertThat(page.totalElements()).isEqualTo(3);
        jdbc.sql("UPDATE pif_order SET status = 'RETURNED' WHERE id = :id").param("id", page.items().getFirst().id()).update();
        jdbc.sql("UPDATE pif_order SET status = 'SENT' WHERE id = :id").param("id", page.items().get(1).id()).update();

        assertThat(orders.list(List.of(), 0, 10).items()).extracting(item -> item.status())
                .containsExactlyInAnyOrder(Status.RETURNED, Status.SENT, Status.AWAITING_VERIFICATION);
        assertThat(orders.list(List.of(), 0, 2).items()).hasSize(2);
        assertThat(orders.list(List.of(), 1, 2).items()).hasSize(1);
        assertThat(orders.list(List.of(), 1, 2).totalElements()).isEqualTo(3);
    }

    @Test
    void aSendRequestForAnOrderThatWasNotSubmittedHereGoesBackToVerify() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();

        requestTask("guest", UUID.randomUUID().toString(), "pif.send-order", id, 1);

        assertThat(receive(RESULTS).get("variables").get("pifSendOutcome").asString()).isEqualTo("NOT_SUBMITTED");
        assertThat(orders.detail(id).status()).isEqualTo(Status.AWAITING_VERIFICATION);
        assertThat(rabbit.receive(NOTIFICATIONS, 1000)).isNull();
    }

    @Test
    void theFirstSavedEditOfAReturnedOrderHandsItBackToVerifyAndTellsTheWorkflowOnce() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        orders.returnOrder(id, 1, "Coupon looks wrong, please re-quote", "ops", WORKFLOW_TEST_ACTOR, PROOF);
        clearInvocations(workflow);

        orders.edit(id, 1, fieldChange("quoteId", "Q-REQUOTED"), "ops", WORKFLOW_TEST_ACTOR, PROOF);
        orders.edit(id, 2, fieldChange("quoteId", "Q-REQUOTED-2"), "ops", WORKFLOW_TEST_ACTOR, PROOF);

        ArgumentCaptor<WorkflowClients.WorkflowDecision> delivered = ArgumentCaptor.forClass(WorkflowClients.WorkflowDecision.class);
        verify(workflow).deliverDecision(delivered.capture());
        assertThat(delivered.getValue().taskKey()).isEqualTo("correctOrder");
        assertThat(delivered.getValue().variables()).containsExactly(Map.entry("pifOrderVersion", 2));
        assertThat(orderRepository.find(id).orElseThrow().status()).isEqualTo(Status.AWAITING_VERIFICATION);
    }

    @Test
    void aCorrectionTheWorkflowDidNotGetIsDeliveredBeforeTheNextSubmit() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        orders.returnOrder(id, 1, "Coupon looks wrong, please re-quote", "ops", WORKFLOW_TEST_ACTOR, PROOF);
        clearInvocations(workflow);
        org.mockito.ArgumentMatcher<WorkflowClients.WorkflowDecision> correction =
                decision -> decision != null && "correctOrder".equals(decision.taskKey());
        when(workflow.deliverDecision(argThat(correction)))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("Workflow Service is down"))
                .thenReturn(WorkflowClients.Recorded.COMPLETED);

        assertThatThrownBy(() -> orders.edit(id, 1, fieldChange("quoteId", "Q-REQUOTED"), "ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOf(ApiException.class).hasMessageContaining("could not be updated");
        assertThat(orderRepository.find(id).orElseThrow().status()).isEqualTo(Status.AWAITING_VERIFICATION);

        orders.submitAs(id, 2, null, "ops", WORKFLOW_TEST_ACTOR, PROOF);

        var inOrder = org.mockito.Mockito.inOrder(workflow);
        inOrder.verify(workflow, org.mockito.Mockito.times(2)).deliverDecision(argThat(correction));
        inOrder.verify(workflow).prepareDecision(eq("verifyOrder"), anyString(), any(Long.class), anyMap(), anyString());
    }

    private UUID submittedOrder() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        orders.submitAs(id, 1, null, "ops", WORKFLOW_TEST_ACTOR, PROOF);
        clearInvocations(workflow);
        return id;
    }

    @Test
    void onlyANoteAndAKnownOutcomeCanDecideATimedOutOrderAndARefusalStoresNothing() {
        UUID id = submittedOrder();

        assertThatThrownBy(() -> orders.opsDecision(id, "RETRY", "  ", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> orders.opsDecision(id, "SHRUG", "Broker was down", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST));

        org.mockito.Mockito.verifyNoInteractions(workflow);
        assertThat(orders.detail(id).status()).isEqualTo(Status.SUBMITTED);
        assertThat(orders.detail(id).history()).noneMatch(event -> event.eventType().startsWith("OPS_"));
    }

    @Test
    void opsSeeAnOrderOnlyAfterAnHourAndOnlyWhileItsTimeoutTaskIsWaiting() {
        UUID id = submittedOrder();
        when(workflow.waiting(eq("resolveSendTimeout"), anyString(), any(Long.class))).thenReturn(true);
        assertThat(orders.waitingOnOps()).as("submitted just now").isEmpty();

        jdbc.sql("UPDATE pif_order SET updated_at = updated_at - INTERVAL '61 minutes' WHERE id = :id").param("id", id).update();
        assertThat(orders.waitingOnOps()).extracting(OrderSummary::id).containsExactly(id);

        when(workflow.waiting(eq("resolveSendTimeout"), anyString(), any(Long.class))).thenReturn(false);
        assertThat(orders.waitingOnOps()).as("the send was answered after all").isEmpty();
    }

    private WorkflowClients.WorkflowDecision onlyDelivered() {
        ArgumentCaptor<WorkflowClients.WorkflowDecision> delivered = ArgumentCaptor.forClass(WorkflowClients.WorkflowDecision.class);
        verify(workflow).deliverDecision(delivered.capture());
        return delivered.getValue();
    }

    @Test
    void opsDecideAReturnNoticeThatTimedOutAndAnOrderNotWaitingOnOpsIsRefused() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        assertThatThrownBy(() -> orders.opsDecision(id, "RETRY", "Too early", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT));
        orders.returnOrder(id, 1, "Coupon looks wrong, please re-quote", "ops", WORKFLOW_TEST_ACTOR, PROOF);
        clearInvocations(workflow);

        orders.opsDecision(id, "MARK_HANDLED", "Phoned the TR", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF);

        assertThat(onlyDelivered().taskKey()).isEqualTo("resolveReturnTimeout");
        var order = orders.detail(id);
        assertThat(order.status()).isEqualTo(Status.RETURNED);
        assertThat(order.history()).filteredOn(event -> event.eventType().equals("RETURN_NOTICE_MANUAL")).singleElement()
                .satisfies(event -> assertThat(event.details()).containsEntry("note", "Phoned the TR"));
    }

    @Test
    void anOpsDecisionTheWorkflowDidNotGetIsDeliveredWhenRepeatedAndAppliedOnce() {
        UUID id = submittedOrder();
        org.mockito.ArgumentMatcher<WorkflowClients.WorkflowDecision> sendTimeout =
                decision -> decision != null && "resolveSendTimeout".equals(decision.taskKey());
        when(workflow.deliverDecision(argThat(sendTimeout)))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("Workflow Service is down"))
                .thenReturn(WorkflowClients.Recorded.COMPLETED);
        assertThatThrownBy(() -> orders.opsDecision(id, "MARK_HANDLED", "Sent by hand", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF))
                .isInstanceOf(ApiException.class).hasMessageContaining("could not be updated");

        orders.opsDecision(id, "MARK_HANDLED", "Sent by hand", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF);
        assertThatThrownBy(() -> orders.opsDecision(id, "MARK_HANDLED", "Sent by hand", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF))
                .as("once delivered, the order no longer waits on ops").isInstanceOf(ApiException.class);

        verify(workflow, org.mockito.Mockito.times(2)).deliverDecision(argThat(sendTimeout));
        verify(workflow).prepareDecision(eq("resolveSendTimeout"), anyString(), any(Long.class), anyMap(), anyString());
        assertThat(orders.detail(id).history()).filteredOn(event -> event.eventType().equals("SENT_MANUALLY")).hasSize(1);
    }

    @Test
    void opsRetryingATimedOutSendLeavesTheOrderSubmittedAndRecordsWhy() {
        UUID id = submittedOrder();

        orders.opsDecision(id, "RETRY", "Broker was down", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF);

        assertThat(onlyDelivered().variables()).containsEntry("pifOpsOutcome", "RETRY");
        var order = orders.detail(id);
        assertThat(order.status()).isEqualTo(Status.SUBMITTED);
        assertThat(order.history()).filteredOn(event -> event.eventType().equals("OPS_RETRY")).singleElement()
                .satisfies(event -> assertThat(event.details()).containsEntry("note", "Broker was down"));
    }

    @Test
    void opsCancellingATimedOutSendCancelsTheOrderAndCompletesTheSendTimeoutTask() {
        UUID id = submittedOrder();

        orders.opsDecision(id, "CANCEL", "Client withdrew", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF);

        var decision = onlyDelivered();
        assertThat(decision.taskKey()).isEqualTo("resolveSendTimeout");
        assertThat(decision.variables()).containsEntry("pifOpsOutcome", "CANCEL");
        var order = orders.detail(id);
        assertThat(order.status()).isEqualTo(Status.CANCELLED);
        assertThat(order.history()).filteredOn(event -> event.eventType().equals("CANCELLED")).singleElement()
                .satisfies(event -> assertThat(event.details()).containsEntry("note", "Client withdrew"));
    }

    @Test
    void opsMarkingATimedOutSendAsHandledRecordsItAsSentByHandAndCompletesTheSendTimeoutTask() {
        UUID id = submittedOrder();

        orders.opsDecision(id, "MARK_HANDLED", "Sent from the desk mailbox", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF);

        var decision = onlyDelivered();
        assertThat(decision.taskKey()).isEqualTo("resolveSendTimeout");
        assertThat(decision.variables()).containsOnly(Map.entry("pifOpsOutcome", "MARK_HANDLED"),
                Map.entry("pifOpsNote", "Sent from the desk mailbox"));
        var order = orders.detail(id);
        assertThat(order.status()).isEqualTo(Status.SENT);
        assertThat(order.history()).filteredOn(event -> event.eventType().equals("SENT_MANUALLY")).singleElement()
                .satisfies(event -> {
                    assertThat(event.actor()).isEqualTo("pif-ops");
                    assertThat(event.details()).containsEntry("note", "Sent from the desk mailbox");
                });
    }

    @Test
    void aReturnedOrderNotifiesTheTr() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();

        orders.returnOrder(id, 1, "Coupon looks wrong, please re-quote", "ops", WORKFLOW_TEST_ACTOR, PROOF);
        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 1);

        assertThat(receive(RESULTS).get("variables").get("pifReturnOutcome").asString()).isEqualTo("RETURNED");
        JsonNode notice = receive(NOTIFICATIONS);
        assertThat(notice.get("template").get("key").asString()).isEqualTo("pif.order-returned");
        assertThat(notice.get("recipients").get("to").get(0).get("email").asString())
                .isEqualTo("marcus.tan@example.com");
        assertThat(notice.get("data").get("note").asString()).isEqualTo("Coupon looks wrong, please re-quote");
    }

    @Test
    void aRequestForAnOrderThatDoesNotExistFailsWithAReasonInsteadOfBeingDeadLettered() {
        String requestId = UUID.randomUUID().toString();
        requestTask("guest", requestId, "pif.send-order", UUID.randomUUID(), 1);

        JsonNode result = receive(RESULTS);
        assertThat(result.get("requestId").asString()).isEqualTo(requestId);
        assertThat(result.get("outcome").asString()).isEqualTo("FAILED");
        assertThat(result.get("errorCode").asString()).isEqualTo("ORDER_NOT_FOUND");
        assertThat(rabbit.receive("pif.tasks.dlq", 1000)).isNull();
        assertThat(rabbit.receive(NOTIFICATIONS, 500)).isNull();
    }

    @Test
    void aSecondSendRequestForTheSameOrderVersionRepliesSentAndSendsNothing() {
        UUID id = submittedOrder();
        requestTask("guest", UUID.randomUUID().toString(), "pif.send-order", id, 1);
        assertThat(receive(RESULTS).get("variables").get("pifSendOutcome").asString()).isEqualTo("SENT");
        receive(NOTIFICATIONS);
        receive(NOTIFICATIONS);

        // A retry after a timeout is a new request; the late first one may still arrive too.
        requestTask("guest", UUID.randomUUID().toString(), "pif.send-order", id, 1);

        assertThat(receive(RESULTS).get("variables").get("pifSendOutcome").asString()).isEqualTo("SENT");
        assertThat(rabbit.receive(NOTIFICATIONS, 1000)).isNull();
    }

    @Test
    void aSecondReturnRequestForTheSameReturnRepliesReturnedAndNotifiesTheTrOnce() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        orders.returnOrder(id, 1, "Coupon looks wrong, please re-quote", "ops", WORKFLOW_TEST_ACTOR, PROOF);
        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 1);
        assertThat(receive(RESULTS).get("variables").get("pifReturnOutcome").asString()).isEqualTo("RETURNED");
        receive(NOTIFICATIONS);

        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 1);

        assertThat(receive(RESULTS).get("variables").get("pifReturnOutcome").asString()).isEqualTo("RETURNED");
        assertThat(rabbit.receive(NOTIFICATIONS, 1000)).isNull();
    }

    @Test
    void aLateReturnRequestAfterCorrectionReplaysTheOriginalResultWithoutReturningTheNewVersion() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        orders.returnOrder(id, 1, "Please re-quote", "ops", WORKFLOW_TEST_ACTOR, PROOF);
        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 1);
        JsonNode original = receive(RESULTS).get("variables");
        receive(NOTIFICATIONS);
        orders.edit(id, 1, fieldChange("coupon", "8.00%"), "ops", WORKFLOW_TEST_ACTOR, PROOF);

        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 1);

        assertThat(receive(RESULTS).get("variables")).isEqualTo(original);
        assertThat(orders.detail(id).status()).isEqualTo(Status.AWAITING_VERIFICATION);
        assertThat(orders.detail(id).version()).isEqualTo(2);
        assertThat(rabbit.receive(NOTIFICATIONS, 500)).isNull();
        // The next Return is a different business operation and must still notify once.
        orders.returnOrder(id, 2, "Please check again", "ops", WORKFLOW_TEST_ACTOR, PROOF);
        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 2);
        assertThat(receive(RESULTS).get("variables").get("pifReturnOutcome").asString()).isEqualTo("RETURNED");
        assertThat(receive(NOTIFICATIONS).get("data").get("note").asString()).isEqualTo("Please check again");
    }

    @Test
    void aStaleReturnVersionCannotReturnOrNotifyTheCurrentOrder() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        orders.edit(id, 1, fieldChange("coupon", "8.00%"), "ops", WORKFLOW_TEST_ACTOR, PROOF);
        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 1);

        assertThat(receive(RESULTS).get("variables").get("pifReturnOutcome").asString()).isEqualTo("NOT_RETURNED");
        assertThat(orders.detail(id).status()).isEqualTo(Status.AWAITING_VERIFICATION);
        assertThat(rabbit.receive(NOTIFICATIONS, 500)).isNull();
    }

    @Test
    void aLateReturnRequestAfterOpsToldTheTrManuallyDoesNotSendAnotherNotice() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        orders.returnOrder(id, 1, "Please re-quote", "ops", WORKFLOW_TEST_ACTOR, PROOF);
        orders.opsDecision(id, "MARK_HANDLED", "Called the TR", "pif-ops", WORKFLOW_TEST_ACTOR, PROOF);
        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 1);
        assertThat(receive(RESULTS).get("variables").get("pifReturnOutcome").asString()).isEqualTo("RETURNED");
        assertThat(rabbit.receive(NOTIFICATIONS, 500)).isNull();
        orders.edit(id, 1, fieldChange("coupon", "8.00%"), "ops", WORKFLOW_TEST_ACTOR, PROOF);

        requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, 1);

        assertThat(receive(RESULTS).get("variables").get("pifReturnOutcome").asString()).isEqualTo("RETURNED");
        assertThat(rabbit.receive(NOTIFICATIONS, 500)).isNull();
        assertThat(orders.detail(id).status()).isEqualTo(Status.AWAITING_VERIFICATION);
    }

    @Test
    void aTransientFailureRollsBackTheNotificationsAndIsRedeliveredByTheBroker() {
        UUID id = submittedOrder();
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        org.mockito.Mockito.doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            if (attempts.incrementAndGet() == 1) throw new org.springframework.dao.DataAccessResourceFailureException("Temporary test failure");
            return result;
        }).when(sender).sendOrder(any(), anyString());

        requestTask("guest", UUID.randomUUID().toString(), "pif.send-order", id, 1);

        assertThat(receive(RESULTS).get("outcome").asString()).isEqualTo("COMPLETED");
        assertThat(attempts.get()).isEqualTo(2);
        receive(NOTIFICATIONS);
        receive(NOTIFICATIONS);
        assertThat(rabbit.receive(NOTIFICATIONS, 500)).isNull();
        assertThat(rabbit.receive("pif.tasks.dlq", 500)).isNull();
    }

    @Test
    void aPersistentlyFailingRequestExhaustsTheQuorumDeliveryLimitWithoutAFailedResult() throws Exception {
        UUID id = submittedOrder();
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("Temporary test failure"))
                .when(sender).sendOrder(any(), anyString());

        requestTask("guest", UUID.randomUUID().toString(), "pif.send-order", id, 1);

        Message deadLetter = rabbit.receive("pif.tasks.dlq", 15_000);
        assertThat(deadLetter).isNotNull();
        assertThat(deadLetter.getMessageProperties().getHeaders().get("x-first-death-reason")).isEqualTo("delivery_limit");
        var queues = RABBIT.execInContainer("rabbitmqctl", "list_queues", "name", "arguments").getStdout();
        assertThat(queues).contains("x-queue-type", "quorum", "x-delivery-limit");
        assertThat(rabbit.receive(RESULTS, 500)).isNull();
        assertThat(rabbit.receive(NOTIFICATIONS, 500)).isNull();
        assertThat(orders.detail(id).status()).isEqualTo(Status.SUBMITTED);
    }

    @Test
    void concurrentRequestsForOneSendVersionQueueOnlyOneSetOfNotifications() {
        UUID id = submittedOrder();
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();
        requestTask("guest", first, "pif.send-order", id, 1);
        requestTask("guest", second, "pif.send-order", id, 1);
        requestTask("guest", first, "pif.send-order", id, 1);

        List<JsonNode> results = List.of(receive(RESULTS), receive(RESULTS), receive(RESULTS));
        assertThat(results).extracting(result -> result.get("requestId").asString()).containsExactlyInAnyOrder(first, first, second);
        assertThat(results).allSatisfy(result -> assertThat(result.get("variables").get("pifSendOutcome").asString()).isEqualTo("SENT"));
        receive(NOTIFICATIONS);
        receive(NOTIFICATIONS);
        assertThat(rabbit.receive(NOTIFICATIONS, 500)).isNull();
        assertThat(orders.detail(id).history()).filteredOn(event -> event.eventType().equals("SENT")).hasSize(1);
    }

    @Test
    void upgradingLegacyHandledReturnsRetainsTheirVersionsAfterLaterCorrections() {
        mailbox.deliver("marcus.tan@example.com", "Order", com.uobkh.pif.extraction.KeyValueQuoteExtractorTest.ORDER);
        poller.poll();
        UUID id = onlyOrderId();
        for (int version = 1; version <= 2; version++) {
            orders.returnOrder(id, version, "Please re-quote", "ops", WORKFLOW_TEST_ACTOR, PROOF);
            requestTask("guest", UUID.randomUUID().toString(), "pif.return-order", id, version);
            receive(RESULTS);
            receive(NOTIFICATIONS);
            orders.edit(id, version, fieldChange("coupon", version + ".00%"), "ops", WORKFLOW_TEST_ACTOR, PROOF);
        }
        // Build a real pre-V17 schema, including its audit history and handled results.
        org.flywaydb.core.Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("legacy_pif").defaultSchema("legacy_pif").target("16").load().migrate();
        for (String table : List.of("inbound_email", "pif_order", "order_audit_event")) {
            // Only the columns the legacy schema has: later migrations add more to the current one.
            String columns = jdbc.sql("""
                    SELECT string_agg(column_name, ', ' ORDER BY ordinal_position) FROM information_schema.columns
                     WHERE table_schema = 'legacy_pif' AND table_name = :table
                    """).param("table", table).query(String.class).single();
            jdbc.sql("INSERT INTO legacy_pif." + table + " (" + columns + ") SELECT " + columns + " FROM pif." + table)
                    .update();
        }
        jdbc.sql("""
                INSERT INTO legacy_pif.handled_task(request_id, task_id, topic, order_id, result, handled_at)
                SELECT request_id, task_id, topic, order_id, result, handled_at FROM pif.handled_task
                """).update();
        org.flywaydb.core.Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("legacy_pif").defaultSchema("legacy_pif").load().migrate();

        assertThat(jdbc.sql("SELECT order_version FROM legacy_pif.handled_task").query(Integer.class).list())
                .containsExactlyInAnyOrder(1, 2);
        assertThat(orders.detail(id).version()).isEqualTo(3);
    }

    @Test
    void anUnregisteredSenderIsSetAsideWithoutACase() {
        mailbox.deliver("marcus.tan@other.example", "URGENT order", "Issuer: SocGen");
        poller.poll();
        poller.poll(); // Read once only.

        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_order").query(Long.class).single()).isZero();
        assertThat(emails.rejections(10)).singleElement()
                .satisfies(rejection -> assertThat(rejection.code()).isEqualTo("SENDER_NOT_REGISTERED"));
    }

    @Test
    void aTaskRequestFromAnotherPublisherIsDeadLettered() throws Exception {
        CachingConnectionFactory connections = new CachingConnectionFactory(RABBIT.getHost(), RABBIT.getAmqpPort());
        connections.setUsername("intruder");
        connections.setPassword("intruder-password");
        try {
            RabbitTemplate intruder = new RabbitTemplate(connections);
            intruder.send("workflow.tasks", "pif.send-order", task("intruder", UUID.randomUUID().toString(),
                    "pif.send-order", UUID.randomUUID(), 1));
        } finally {
            connections.destroy();
        }
        await().atMost(Duration.ofSeconds(15)).until(() -> rabbit.receive("pif.tasks.dlq") != null);
        assertThat(rabbit.receive(RESULTS, 500)).isNull();
    }

    private void requestTask(String user, String requestId, String topic, UUID orderId, int version) {
        rabbit.send("workflow.tasks", topic, task(user, requestId, topic, orderId, version));
    }

    private Message task(String user, String requestId, String topic, UUID orderId, int version) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("requestId", requestId);
        request.put("taskId", "exec-1");
        request.put("topic", topic);
        request.put("processInstanceId", "proc-1");
        request.put("variables", Map.of("pifOrderId", orderId.toString(), "pifOrderVersion", version));
        request.put("requestedAt", "2026-10-16T00:00:00Z");
        return MessageBuilder.withBody(json.writeValueAsBytes(request))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setUserId(user)
                .build();
    }

    private JsonNode receive(String queue) {
        Message message = rabbit.receive(queue, 15_000);
        assertThat(message).as("a message on %s", queue).isNotNull();
        return json.readTree(message.getBody());
    }

    private void drain(String queue) {
        while (rabbit.receive(queue) != null) {
            // discard
        }
    }

    private UUID onlyOrderId() {
        return jdbc.sql("SELECT id FROM pif_order").query(UUID.class).single();
    }

    private static OrderEditor.Changes fieldChange(String key, String value) {
        return new OrderEditor.Changes(Map.of(key, value), null, null, false, null);
    }

    private static FieldView field(OrderDetail order, String key) {
        return order.fields().stream().filter(field -> field.key().equals(key)).findFirst().orElseThrow();
    }

    /** An in-memory order mailbox. */
    static class FakeMailbox implements OrderMailbox {
        private final Map<String, byte[]> messages = new ConcurrentHashMap<>();
        private final Set<String> read = ConcurrentHashMap.newKeySet();
        private final List<String> order = new ArrayList<>();

        synchronized void deliver(String from, String subject, String body) {
            String ref = UUID.randomUUID().toString();
            String mime = "Message-ID: <" + ref + "@test>\r\nFrom: " + from + "\r\nTo: pif-orders@example.com\r\n"
                    + "Subject: " + subject + "\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n"
                    + body.replace("\n", "\r\n");
            messages.put(ref, mime.getBytes(StandardCharsets.UTF_8));
            order.add(ref);
        }

        @Override
        public synchronized List<String> unread(int limit) {
            return order.stream().filter(ref -> !read.contains(ref)).limit(limit).toList();
        }

        @Override
        public byte[] raw(String reference) {
            return messages.get(reference);
        }

        @Override
        public void markRead(String reference) {
            read.add(reference);
        }
    }
}
