package com.uobkh.pif.intake;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.directory.ClientContacts;
import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.directory.LocalClientContacts;
import com.uobkh.pif.extraction.BedrockProperties;
import com.uobkh.pif.extraction.Instructions;
import com.uobkh.pif.extraction.MemoryInstructionStore;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.intake.graph.GraphIntake;
import com.uobkh.pif.intake.graph.MailboxEventRepository;
import com.uobkh.pif.manualintake.ManualIntakeRepository;
import com.uobkh.pif.manualintake.ManualIntakeService;
import com.uobkh.pif.order.OrderAccess;
import com.uobkh.pif.order.OrderAuditRepository;
import com.uobkh.pif.order.OrderRepository;
import com.uobkh.pif.order.OrderValidation;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.register.Register;
import com.uobkh.pif.workflow.CaseStarter;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Mailbox intake from a recorded Graph event to an order with its case requested, against real PostgreSQL with every
 * migration: the sender gates, the extraction queue, ownership, one order per email, and "not an order". Graph,
 * Bedrock and Case API are stubs; all data is synthetic.
 */
@Testcontainers(disabledWithoutDocker = true)
class MailboxIntakeIntegrationTest {
    private static final String TENANT = "10000000-0000-0000-0000-000000000001";
    private static final String TR = "marcus.tan@uobkh.test";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");

    private static JdbcClient jdbc;
    private static TransactionTemplate transactions;

    private final JsonMapper json = JsonMapper.builder().findAndAddModules().build();
    private final Clock clock = Clock.systemUTC();
    private final Map<String, List<ModelExtractor.Client>> replies = new LinkedHashMap<>();
    private final Map<String, Throwable> failures = new LinkedHashMap<>();
    private IntakeExtractionRepository queue;
    private CaseStarter cases;
    private GraphIntake intake;
    private EntraSenderCheck entraSenderCheck;
    private IntakeExtractionRunner runner;
    private MailboxOrders orders;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).schemas("pif").defaultSchema("pif").load().migrate();
        dataSource.setSchema("pif");
        jdbc = JdbcClient.create(dataSource);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @BeforeEach
    void wire() {
        jdbc.sql("DELETE FROM order_audit_event").update();
        jdbc.sql("UPDATE inbound_email SET order_id = NULL").update();
        jdbc.sql("DELETE FROM mailbox_event").update();
        jdbc.sql("DELETE FROM pif_order").update();
        jdbc.sql("DELETE FROM inbound_email").update();
        replies.clear();
        failures.clear();
        Register register = new Register() {
            @Override
            public Optional<TradingRepresentative> trByEmail(String email) {
                return TR.equalsIgnoreCase(email) ? Optional.of(new TradingRepresentative("TR101", "Marcus Tan", TR))
                        : Optional.empty();
            }

            @Override
            public Optional<Client> clientByAccount(String account) {
                return "1000123".equals(account)
                        ? Optional.of(new Client("1000123", "Lim Wei Jie", "lim@example.com", "TR101")) : Optional.empty();
            }

            @Override
            public List<Client> clientsOfTr(String trCode) {
                return List.of();
            }
        };
        Directory directory = new Directory() {
            @Override
            public List<Dealer> dealersByEmail(String email) {
                return TR.equalsIgnoreCase(email) ? List.of(new Dealer("TR101", Kind.TR, true)) : List.of();
            }

            @Override
            public Optional<Account> account(String accountNumber) {
                return switch (accountNumber) {
                    case "1000123" -> Optional.of(new Account("TR101", Kind.TR));
                    case "1000456" -> Optional.of(new Account("E200", Kind.EAM));
                    case "1000789" -> Optional.of(new Account("TR999", Kind.TR));
                    default -> Optional.empty();
                };
            }
        };
        PifProperties properties = new PifProperties(new PifProperties.Intake("orders@uobkh.test",
                PifProperties.MailboxProvider.GRAPH, "", 1, 1, true, List.of("uobkh.test"), List.of()),
                null, new PifProperties.Validation(List.of()), null, null, null, null, null);
        InboundEmailRepository emails = new InboundEmailRepository(jdbc);
        queue = new IntakeExtractionRepository(jdbc);
        entraSenderCheck = mock(EntraSenderCheck.class);
        when(entraSenderCheck.check(any())).thenReturn(Optional.empty());
        intake = new GraphIntake(new EmailParser(clock), new SenderCheck(register, properties, TENANT), entraSenderCheck,
                directory, emails,
                json, clock);
        cases = mock(CaseStarter.class);
        orders = new MailboxOrders(queue, new OrderRepository(jdbc, json), new OrderAuditRepository(jdbc, json), directory,
                register, new LocalClientContacts(register), entraSenderCheck, cases, transactions, json, clock, false);
        runner = new IntakeExtractionRunner(queue, new IntakeExtractionProperties(3, Duration.ofMinutes(5), 3, "", "low"),
                new BedrockProperties("ap-southeast-1", BedrockProperties.DEFAULT_MODEL, true),
                new Instructions(new MemoryInstructionStore(), json, clock), orders, json, clock,
                new IntakeExtractionRunner.Extraction() {
                    @Override
                    public CompletableFuture<ModelExtractor.Result> start(IntakeExtractionRepository.Claim claim,
                                                                          IntakeExtractionRunner.Plan plan) {
                        if (failures.containsKey(claim.subject())) {
                            return CompletableFuture.failedFuture(failures.get(claim.subject()));
                        }
                        return CompletableFuture.completedFuture(new ModelExtractor.Result(replies.get(claim.subject()),
                                List.of(), "[]", new ModelExtractor.Tokens(100, 20, 900, 0)));
                    }

                    @Override
                    public ModelExtractor.SentRequest request(IntakeExtractionRepository.Claim claim,
                                                              IntakeExtractionRunner.Plan plan) {
                        return new ModelExtractor.SentRequest(plan.model(), List.of(), List.of(), Map.of("maxTokens", 5000),
                                Map.of("output_config", Map.of("effort", plan.reasoning().effort())));
                    }
                });
    }

    @Test
    void eventsAreRecordedOnceAndSendersAreGatedBeforeBedrock() {
        var events = new MailboxEventRepository(jdbc);
        assertThat(events.record(List.of("g1", "g2", "g1"), "DELTA", clock.instant())).isEqualTo(2);
        assertThat(events.record(List.of("g1"), "WEBHOOK", clock.instant())).isZero();
        var now = clock.instant();
        assertThat(events.claim(10, 5, now, now.plusSeconds(60))).hasSize(2);

        long accepted = intake.process("g1", mime(TR, "<a@test>", "Order A", true));
        long unknown = intake.process("g2", mime("someone@uobkh.test", "<b@test>", "Order B", true));
        long spoofed = intake.process("g3", mime(TR, "<c@test>", "Order C", false));
        // The same email under another Graph id (a second copy) is the same row.
        assertThat(intake.process("g4", mime(TR, "<a@test>", "Order A", true))).isEqualTo(accepted);

        assertThat(row(accepted)).containsEntry("outcome", "ACCEPTED").containsEntry("extraction_status", "PENDING");
        assertThat(row(unknown)).containsEntry("outcome", "ACCEPTED").containsEntry("extraction_status", "PENDING");
        assertThat(row(spoofed)).containsEntry("rejection_code", "SENDER_NOT_AUTHENTICATED")
                .containsEntry("extraction_status", null);
    }

    @Test
    void manualUploadChecksEntraBeforeAcceptingMastersearchDealerCodes() {
        var uploads = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases);
        byte[] email = mime(TR, "<entra-recheck@test>", "Order A", true);
        when(entraSenderCheck.check(TR)).thenReturn(Optional.of(new SenderCheck.Rejected("SENDER_DISABLED",
                "The sender's directory account is disabled")));

        var disabled = uploads.upload(email, "tester@uobkh.test");
        assertThat(disabled.rejectionCode()).isEqualTo("SENDER_DISABLED");
        assertThat(row(disabled.inboundEmailId())).containsEntry("extraction_status", null);

        when(entraSenderCheck.check(TR)).thenReturn(Optional.empty());
        var accepted = uploads.upload(email, "tester@uobkh.test");
        assertThat(accepted.inboundEmailId()).isEqualTo(disabled.inboundEmailId());
        assertThat(accepted.outcome()).isEqualTo("ACCEPTED");
        assertThat(jdbc.sql("SELECT sender_dealer_codes::text FROM inbound_email WHERE id = :id")
                .param("id", accepted.inboundEmailId()).query(String.class).single()).contains("TR101");
    }

    @Test
    void activeEntraUserWithoutMastersearchDealerIsAcceptedAndKeptUnowned() {
        replies.put("Order A", List.of(client("FCN", "1000123", "USD 150,000")));
        long id = intake.process("no-dealer", mime("unknown@uobkh.test", "<no-dealer@test>", "Order A", true));
        assertThat(row(id)).containsEntry("outcome", "ACCEPTED").containsEntry("extraction_status", "PENDING");
        assertThat(jdbc.sql("SELECT sender_dealer_codes::text FROM inbound_email WHERE id = :id")
                .param("id", id).query(String.class).single()).isEqualTo("[]");
        verify(entraSenderCheck).check("unknown@uobkh.test");

        runner.tick();
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);

        UUID orderId = orderOf(id);
        PifOrder order = new OrderRepository(jdbc, json).find(orderId).orElseThrow();
        assertThat(order.trCode()).isNull();
        assertThat(order.clients()).singleElement().satisfies(client ->
                assertThat(client.ownership()).isEqualTo(PifOrder.Ownership.OTHER_TR));
        assertThat(new OrderValidation(new PifProperties(null, null, new PifProperties.Validation(List.of()), null,
                null, null, null, null)).check(order))
                .extracting(OrderValidation.Flag::code).contains("SENDER_OWNERSHIP_UNRESOLVED");
        verify(cases).startFromMailbox(orderId);
    }

    @Test
    void onlyDevTestingSweepRetriesTheCaseOfAnOrderWhoseSenderOwnerIsUnresolved() {
        replies.put("Order A", List.of(client("FCN", "1000123", "USD 150,000")));
        long id = intake.process("no-dealer", mime("unknown@uobkh.test", "<no-dealer@test>", "Order A", true));
        runner.tick();
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);
        UUID orderId = orderOf(id);
        // Older than the sweep's settling minute.
        jdbc.sql("UPDATE pif_order SET created_at = created_at - interval '5 minutes' WHERE id = :id")
                .param("id", orderId).update();

        orders.sweep();
        verify(cases, times(1)).startFromMailbox(orderId);

        new MailboxOrders(queue, new OrderRepository(jdbc, json), new OrderAuditRepository(jdbc, json),
                mock(Directory.class), mock(Register.class), mock(ClientContacts.class), entraSenderCheck, cases, transactions, json, clock,
                true).sweep();
        verify(cases, times(2)).startFromMailbox(orderId);
    }

    @Test
    void reuploadOfAFormerlyUnregisteredManualFileIsRecheckedAndAccepted() {
        byte[] email = mime("unknown@uobkh.test", "<recheck@test>", "Order A", true);
        String messageId = "manual:" + HexFormat.of().formatHex(sha256(email));
        InboundEmail parsed = new EmailParser(clock).parse(email);
        InboundEmail stored = new InboundEmail(messageId, parsed.from(), parsed.to(), parsed.subject(), parsed.receivedAt(),
                parsed.textBody(), parsed.authenticationResults(), parsed.raw());
        long first = new InboundEmailRepository(jdbc).insertGraph(stored, messageId, "REJECTED", "SENDER_NOT_REGISTERED",
                "The sender was not a registered trading representative", null, clock.instant());

        var upload = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases)
                .upload(email, "tester@uobkh.test");

        assertThat(upload.inboundEmailId()).isEqualTo(first);
        assertThat(upload.outcome()).isEqualTo("ACCEPTED");
        assertThat(row(first)).containsEntry("extraction_status", "PENDING").containsEntry("rejection_code", null);
        assertThat(jdbc.sql("SELECT sender_dealer_codes::text FROM inbound_email WHERE id = :id")
                .param("id", first).query(String.class).single()).isEqualTo("[]");
    }

    @Test
    void unavailableEntraDoesNotSaveAPermanentRejection() {
        when(entraSenderCheck.check(TR)).thenThrow(new Directory.Unavailable("Entra lookup failed"));
        assertThatThrownBy(() -> new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases)
                .upload(mime(TR, "<entra-unavailable@test>", "Order A", true), "tester@uobkh.test"))
                .isInstanceOf(Directory.Unavailable.class);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inbound_email").query(Long.class).single()).isZero();
    }

    @Test
    void anExtractedOrderGetsItsClientsOwnershipAndExactlyOneCase() {
        replies.put("Order A", List.of(client("FCN", "1000123", "USD 150,000"), client("FCN", "1000456", "USD 50,000"),
                client("FCN", "1000789", "USD 10,000"), client("FCN", null, "USD 5,000")));
        long emailId = intake.process("g1", mime(TR, "<a@test>", "Order A", true));

        runner.tick();
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);

        UUID orderId = jdbc.sql("SELECT order_id FROM inbound_email WHERE id = :id").param("id", emailId)
                .query((rs, row) -> rs.getObject("order_id", UUID.class)).single();
        PifOrder order = new OrderRepository(jdbc, json).find(orderId).orElseThrow();
        assertThat(order.trCode()).isEqualTo("TR101");
        assertThat(order.value("product")).isEqualTo("FCN");
        assertThat(order.clients()).extracting(PifOrder.Client::ownership).containsExactly(PifOrder.Ownership.OWN_TR,
                PifOrder.Ownership.EAM, PifOrder.Ownership.OTHER_TR, PifOrder.Ownership.MISSING);
        assertThat(order.clients().getFirst().name()).isEqualTo("Lim Wei Jie");
        assertThat(row(emailId)).containsEntry("extraction_status", "DONE").containsEntry("cache_read_tokens", 900);
        verify(cases, times(1)).startFromMailbox(orderId);

        // A repeat (the sweep, another replica) makes no second order.
        orders.create(emailId);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_order").query(Long.class).single()).isEqualTo(1);
        verify(cases, times(1)).startFromMailbox(any());
    }

    @Test
    void anEmailBedrockFindsNoOrderInIsSetAsideWithoutAnOrder() {
        replies.put("Thanks", List.of());
        long emailId = intake.process("g1", mime(TR, "<t@test>", "Thanks", true));

        runner.tick();
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);

        assertThat(row(emailId)).containsEntry("outcome", "REJECTED").containsEntry("rejection_code", "NOT_AN_ORDER")
                .containsEntry("order_id", null);
        verify(cases, times(0)).startFromMailbox(any());
    }

    @Test
    void extractionFailureStillCreatesEmptyOrderAndCaseWithSafeAudit() {
        failures.put("Broken order", new ApiException(HttpStatus.BAD_GATEWAY, "BEDROCK_ACCESS_DENIED",
                "AWS denied access.", List.of("safe-detail")));
        long emailId = intake.process("g1", mime(TR, "<f@test>", "Broken order", true));

        runner.tick();
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);

        UUID orderId = jdbc.sql("SELECT order_id FROM inbound_email WHERE id = :id").param("id", emailId)
                .query((rs, row) -> rs.getObject("order_id", UUID.class)).single();
        PifOrder order = new OrderRepository(jdbc, json).find(orderId).orElseThrow();
        assertThat(order.status()).isEqualTo(PifOrder.Status.RECEIVED);
        assertThat(order.fields()).isEmpty();
        assertThat(order.underlyings()).isEmpty();
        assertThat(order.clients()).isEmpty();
        assertThat(row(emailId)).containsEntry("extraction_status", "FAILED")
                .containsEntry("rejection_code", null);
        assertThat(new OrderAuditRepository(jdbc, json).list(orderId))
                .extracting(OrderAuditRepository.AuditEvent::eventType)
                .containsExactly("RECEIVED", "EXTRACTION_FAILED", "OWNERSHIP_CHECKED");
        assertThat(new OrderAuditRepository(jdbc, json).list(orderId).get(1).details())
                .containsEntry("errorCode", "BEDROCK_ACCESS_DENIED");
        verify(cases).startFromMailbox(orderId);

        // A repeat sweep/create call cannot create a second order for the same email.
        assertThat(queue.retry(emailId)).isFalse();
        orders.create(emailId);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_order WHERE inbound_email_id = :id").param("id", emailId)
                .query(Long.class).single()).isEqualTo(1);
        verify(cases, times(1)).startFromMailbox(orderId);
    }

    @Test
    void abandonedClaimIsPickedUpBySweepAsFailedExtraction() {
        long emailId = intake.process("g1", mime(TR, "<a@test>", "Abandoned", true));
        Instant now = clock.instant();
        // Three expired claims exhaust the limit; the next claim marks the row ABANDONED/FAILED.
        for (int attempt = 0; attempt < 4; attempt++) {
            queue.claim(1, 3, now, now.minusSeconds(1));
        }
        assertThat(row(emailId)).containsEntry("extraction_status", "FAILED");
        assertThat(jdbc.sql("SELECT extraction_error_code FROM inbound_email WHERE id = :id").param("id", emailId)
                .query(String.class).single()).isEqualTo("ABANDONED");

        orders.sweep();

        UUID orderId = jdbc.sql("SELECT order_id FROM inbound_email WHERE id = :id").param("id", emailId)
                .query((rs, row) -> rs.getObject("order_id", UUID.class)).single();
        PifOrder order = new OrderRepository(jdbc, json).find(orderId).orElseThrow();
        assertThat(order.clients()).isEmpty();
        assertThat(new OrderAuditRepository(jdbc, json).list(orderId).get(1).eventType())
                .isEqualTo("EXTRACTION_FAILED");
        assertThat(new OrderAuditRepository(jdbc, json).list(orderId).get(1).details())
                .containsEntry("errorCode", "ABANDONED");
        verify(cases).startFromMailbox(orderId);
    }

    @Test
    void aSampleEmailATesterUploadsKeepsItsRealTrAndRecordsTheTesterAsItsUploader() {
        replies.put("Order A", List.of(client("FCN", "1000123", "USD 150,000")));
        replies.put("Order B", List.of(client("FCN", "1000123", "USD 150,000")));
        var uploads = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases);
        long uploaded = uploads.upload(mime(TR, "<a@test>", "Order A", true), "Tester@uobkh.test").inboundEmailId();
        long mailed = intake.process("g2", mime(TR, "<b@test>", "Order B", true));

        runner.tick();
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);

        var repository = new OrderRepository(jdbc, json);
        assertThat(repository.owner(orderOf(uploaded))).contains(new OrderAccess.Owner("TR101", "Tester@uobkh.test"));
        assertThat(repository.owner(orderOf(mailed))).contains(new OrderAccess.Owner("TR101", null));
    }

    @Test
    void aRejectedManualUploadIsRecheckedAfterItsSenderDomainIsAllowedWithoutDuplicatingTheOrder() {
        var rejectedUploads = new ManualIntakeService(domainBlockedIntake(), new ManualIntakeRepository(jdbc), cases);
        var uploads = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases);
        byte[] email = mime(TR, "<retry@test>", "Order A", true);
        long id = rejectedUploads.upload(email, "first@uobkh.test").inboundEmailId();
        assertThat(row(id)).containsEntry("outcome", "REJECTED")
                .containsEntry("rejection_code", "SENDER_DOMAIN_NOT_ALLOWED");

        var retried = uploads.upload(email, "second@uobkh.test");

        assertThat(retried.inboundEmailId()).isEqualTo(id);
        assertThat(retried.outcome()).isEqualTo("ACCEPTED");
        assertThat(row(id)).containsEntry("extraction_status", "PENDING").containsEntry("rejection_code", null);
        assertThat(jdbc.sql("SELECT uploaded_by FROM inbound_email WHERE id = :id").param("id", id)
                .query(String.class).single()).isEqualTo("first@uobkh.test");
        replies.put("Order A", List.of(client("FCN", "1000123", "USD 150,000")));
        runner.tick();
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);
        UUID orderId = orderOf(id);
        assertThat(row(id)).containsEntry("extraction_status", "DONE");

        assertThat(uploads.upload(email, "second@uobkh.test").orderId()).isEqualTo(orderId);
        assertThat(row(id)).containsEntry("extraction_status", "DONE");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inbound_email").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_order").query(Long.class).single()).isEqualTo(1);
        verify(cases, times(1)).startFromMailbox(orderId);
    }

    @Test
    void recheckingAManualRejectionStillRequiresSenderAuthentication() {
        byte[] email = mime(TR, "<unauthenticated@test>", "Order A", false);
        long id = new ManualIntakeService(domainBlockedIntake(), new ManualIntakeRepository(jdbc), cases)
                .upload(email, "tester@uobkh.test").inboundEmailId();
        assertThat(row(id)).containsEntry("rejection_code", "SENDER_DOMAIN_NOT_ALLOWED");

        var retried = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases)
                .upload(email, "tester@uobkh.test");

        assertThat(retried.inboundEmailId()).isEqualTo(id);
        assertThat(retried.rejectionCode()).isEqualTo("SENDER_NOT_AUTHENTICATED");
        assertThat(row(id)).containsEntry("outcome", "REJECTED").containsEntry("extraction_status", null);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_order").query(Long.class).single()).isZero();
    }

    @Test
    void graphRedeliveryKeepsItsOriginalRejectedVerdict() {
        byte[] email = mime(TR, "<graph-rejection@test>", "Order A", true);
        long id = domainBlockedIntake().process("graph-first", email);

        assertThat(intake.process("graph-second", email)).isEqualTo(id);

        assertThat(row(id)).containsEntry("outcome", "REJECTED")
                .containsEntry("rejection_code", "SENDER_DOMAIN_NOT_ALLOWED")
                .containsEntry("extraction_status", null);
    }

    private GraphIntake domainBlockedIntake() {
        PifProperties blocked = new PifProperties(new PifProperties.Intake("orders@uobkh.test",
                PifProperties.MailboxProvider.GRAPH, "", 1, 1, true, List.of("example.com"), List.of()),
                null, new PifProperties.Validation(List.of()), null, null, null, null, null);
        return new GraphIntake(new EmailParser(clock), new SenderCheck(mock(Register.class), blocked, TENANT),
                entraSenderCheck, mock(Directory.class), new InboundEmailRepository(jdbc), json, clock);
    }

    @Test
    void theSameSampleUploadedAgainByAnotherTesterKeepsItsFirstUploader() {
        var uploads = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases);
        byte[] email = mime(TR, "<a@test>", "Order A", true);
        long first = uploads.upload(email, "first@uobkh.test").inboundEmailId();
        assertThat(uploads.upload(email, "second@uobkh.test").inboundEmailId()).isEqualTo(first);
        assertThat(jdbc.sql("SELECT uploaded_by FROM inbound_email WHERE id = :id").param("id", first)
                .query(String.class).single()).isEqualTo("first@uobkh.test");
    }

    @Test
    void anOutlookMsgWithItsInternetHeadersPassesTheSameSenderChecksAsAnEml() throws IOException {
        var uploads = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases);
        String internal = "From: " + TR + "\r\nTo: orders@uobkh.test\r\nSubject: Order M\r\n"
                + "X-MS-Exchange-Organization-AuthAs: Internal\r\nX-MS-Exchange-CrossTenant-AuthAs: Internal\r\n"
                + "X-MS-Exchange-CrossTenant-Id: " + TENANT + "\r\nContent-Type: text/plain\r\n";
        String spoofed = "From: " + TR + "\r\nTo: orders@uobkh.test\r\nSubject: Order S\r\n";

        long accepted = uploads.upload(msg("Order M", "Please place the order.", internal), "tester@uobkh.test")
                .inboundEmailId();
        long refused = uploads.upload(msg("Order S", "Please place the order.", spoofed), "tester@uobkh.test")
                .inboundEmailId();

        assertThat(row(accepted)).containsEntry("outcome", "ACCEPTED").containsEntry("extraction_status", "PENDING");
        assertThat(row(refused)).containsEntry("rejection_code", "SENDER_NOT_AUTHENTICATED");
        assertThat(jdbc.sql("SELECT subject FROM inbound_email WHERE id = :id").param("id", accepted)
                .query(String.class).single()).isEqualTo("Order M");
    }

    @Test
    void anOutlookMsgThatKeptNoInternetHeadersIsRefusedBecauseItsSenderCannotBeChecked() throws IOException {
        var uploads = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases);
        assertThatThrownBy(() -> uploads.upload(msg("Order N", "Please place the order.", null), "tester@uobkh.test"))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(error.code()).isEqualTo("MSG_HEADERS_MISSING");
                });
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inbound_email").query(Long.class).single()).isZero();
    }

    @Test
    void anHtmlOnlyMsgQueuesItsBodyAndReuploadRepairsTheHistoricalEmptyBodyRejection() throws IOException {
        var uploads = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases);
        String headers = new String(mime(TR, "<html-only@test>", "HTML order", true), StandardCharsets.UTF_8)
                .split("\r\n\r\n", 2)[0];
        byte[] email = msg("HTML order", null, "<p>Please place the order.</p><p>Coupon: 12%</p>", headers);
        long id = uploads.upload(email, "first@uobkh.test").inboundEmailId();
        assertThat(jdbc.sql("SELECT text_body FROM inbound_email WHERE id=:id").param("id", id)
                .query(String.class).single()).contains("Please place the order.", "Coupon: 12%");

        // Reproduce the persisted state from the old parser, before the same file is uploaded again.
        jdbc.sql("""
                UPDATE inbound_email SET text_body='', outcome='REJECTED', rejection_code='NOT_AN_ORDER',
                    rejection_reason='Bedrock found no order in the email', extraction_status='DONE',
                    extraction_raw='[]', extraction_clients='[]', extraction_attempts=1,
                    extraction_request='{"system":[]}', input_tokens=83, output_tokens=4
                WHERE id=:id
                """).param("id", id).update();
        replies.put("HTML order", List.of(client("FCN", "1000123", "USD 150,000")));

        var retried = uploads.upload(email, "second@uobkh.test");
        assertThat(retried.inboundEmailId()).isEqualTo(id);
        assertThat(retried.outcome()).isEqualTo("ACCEPTED");
        assertThat(row(id)).containsEntry("extraction_status", "PENDING").containsEntry("rejection_code", null);
        assertThat(jdbc.sql("SELECT text_body FROM inbound_email WHERE id=:id").param("id", id)
                .query(String.class).single()).contains("Please place the order.");
        assertThat(jdbc.sql("SELECT extraction_attempts FROM inbound_email WHERE id=:id").param("id", id)
                .query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT extraction_request IS NULL AND extraction_raw IS NULL AND input_tokens IS NULL "
                + "FROM inbound_email WHERE id=:id").param("id", id).query(Boolean.class).single()).isTrue();

        runner.tick();
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);
        UUID orderId = orderOf(id);
        assertThat(uploads.upload(email, "second@uobkh.test").orderId()).isEqualTo(orderId);
        assertThat(new OrderRepository(jdbc, json).owner(orderId))
                .contains(new OrderAccess.Owner("TR101", "first@uobkh.test"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inbound_email").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pif_order").query(Long.class).single()).isEqualTo(1);
        verify(cases, times(1)).startFromMailbox(orderId);
    }

    @Test
    void nonemptyNotAnOrderResultsAndGraphRejectionsAreNotRequeued() {
        byte[] email = mime(TR, "<not-order-replay@test>", "Question", true);
        var uploads = new ManualIntakeService(intake, new ManualIntakeRepository(jdbc), cases);
        long manualId = uploads.upload(email, "first@uobkh.test").inboundEmailId();
        long graphId = intake.process("graph-html", mime(TR, "<graph-empty@test>", "Question", true));
        jdbc.sql("""
                UPDATE inbound_email SET outcome='REJECTED', rejection_code='NOT_AN_ORDER',
                    extraction_status='DONE', extraction_raw='[]', extraction_clients='[]'
                """).update();
        jdbc.sql("UPDATE inbound_email SET text_body='' WHERE id=:id").param("id", graphId).update();

        assertThat(uploads.upload(email, "second@uobkh.test").rejectionCode()).isEqualTo("NOT_AN_ORDER");
        intake.process("graph-html", mime(TR, "<graph-empty@test>", "Question", true));
        assertThat(row(manualId)).containsEntry("outcome", "REJECTED").containsEntry("extraction_status", "DONE");
        assertThat(row(graphId)).containsEntry("outcome", "REJECTED").containsEntry("extraction_status", "DONE");
    }

    private UUID orderOf(long emailId) {
        return jdbc.sql("SELECT order_id FROM inbound_email WHERE id = :id").param("id", emailId)
                .query((rs, row) -> rs.getObject("order_id", UUID.class)).single();
    }

    /** A synthetic Outlook .msg: subject, plain body and, when given, the internet headers Outlook keeps. */
    private static byte[] msg(String subject, String body, String headers) throws IOException {
        return msg(subject, body, null, headers);
    }

    private static byte[] msg(String subject, String body, String html, String headers) throws IOException {
        try (var fs = new POIFSFileSystem(); var out = new ByteArrayOutputStream()) {
            fs.getRoot().createDocument("__substg1.0_0037001F", unicode(subject));
            if (body != null) fs.getRoot().createDocument("__substg1.0_1000001F", unicode(body));
            if (html != null) fs.getRoot().createDocument("__substg1.0_10130102",
                    new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
            if (headers != null) fs.getRoot().createDocument("__substg1.0_007D001F", unicode(headers));
            fs.writeFilesystem(out);
            return out.toByteArray();
        }
    }

    private static ByteArrayInputStream unicode(String value) {
        return new ByteArrayInputStream((value + "\0").getBytes(StandardCharsets.UTF_16LE));
    }

    private Map<String, Object> row(long id) {
        return jdbc.sql("""
                SELECT outcome, rejection_code, extraction_status, cache_read_tokens, order_id FROM inbound_email
                 WHERE id = :id
                """).param("id", id).query().singleRow();
    }

    private static ModelExtractor.Client client(String structure, String account, String amount) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("structureType", structure);
        values.put("tenor", "6");
        values.put("sharesOrNotional", amount);
        values.put("clientId", account);
        return new ModelExtractor.Client(values, new ArrayList<>());
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** A synthetic received message; internal ones carry Exchange's stamps for the tenant, others nothing. */
    private static byte[] mime(String from, String messageId, String subject, boolean internal) {
        String stamps = internal ? "X-MS-Exchange-Organization-AuthAs: Internal\r\n"
                + "X-MS-Exchange-CrossTenant-AuthAs: Internal\r\nX-MS-Exchange-CrossTenant-Id: " + TENANT + "\r\n" : "";
        return ("From: " + from + "\r\nTo: orders@uobkh.test\r\nSubject: " + subject + "\r\nMessage-ID: " + messageId
                + "\r\nDate: Tue, 10 Nov 2026 09:00:00 +0800\r\n" + stamps
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\nPlease place the order.\r\n")
                .getBytes(StandardCharsets.UTF_8);
    }
}
