package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.extraction.Instructions;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.Reasoning;
import com.uobkh.pif.extraction.MemoryInstructionStore;
import com.uobkh.pif.extraction.InstructionsRepository;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.extraction.BedrockProperties;
import com.uobkh.pif.intake.EmailParser;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Upload, background run, review, retry and delete against real PostgreSQL with the V2 migration. Bedrock is a stub
 * whose replies the test completes by hand, to show the runner returns while calls are still in flight.
 */
@Testcontainers(disabledWithoutDocker = true)
class BatchTestIntegrationTest {
    private static final String MODEL = BedrockProperties.DEFAULT_MODEL;

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");

    private static JdbcClient jdbc;
    private static BatchTestRepository repository;

    private final Map<String, CompletableFuture<ModelExtractor.Result>> calls = new ConcurrentHashMap<>();
    private BatchTestController controller;
    private Instructions instructions;
    private BatchTestRunner runner;

    @Test
    void storesFormattedHtmlForThePreviewButClaimsOnlyTextForExtraction() throws IOException {
        String html = "<table><tr><td>Coupon</td><td>12%</td></tr></table>";
        byte[] mime = GraphMimeMessage.build("sender@example.com", "orders@example.com", "Table order", html,
                GraphMimeMessage.Format.HTML, Clock.systemUTC().instant());
        var request = superadmin();
        request.setContentType("application/zip");
        request.setContent(OrderArchiveTest.zip(Map.of("table.eml", mime)));
        var run = controller.upload("table.zip", MODEL, null, null, null, request, "tr.one").getBody();
        var summary = repository.emails(run.id()).getFirst();
        var displayed = controller.email(summary.id(), superadmin()).getBody();
        assertThat(displayed.htmlBody()).contains(html);
        assertThat(displayed.textBody()).contains("Coupon\t12%").doesNotContain("<table");
        var now = Clock.systemUTC().instant();
        var claim = repository.claim(1, 3, now, now.plusSeconds(300)).getFirst();
        assertThat(claim.textBody()).isEqualTo(displayed.textBody());
        assertThat(JsonMapper.builder().build().writeValueAsString(claim)).doesNotContain("htmlBody", "<table");
    }

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).schemas("pif").defaultSchema("pif").load().migrate();
        dataSource.setSchema("pif");
        jdbc = JdbcClient.create(dataSource);
        repository = new BatchTestRepository(jdbc, JsonMapper.builder().build());
    }

    @BeforeEach
    void wire() {
        jdbc.sql("DELETE FROM batch_test_run").update();
        jdbc.sql("DELETE FROM bedrock_test_instruction").update();
        Clock clock = Clock.systemUTC();
        BatchTestProperties settings = bind("pif.batch-test", BatchTestProperties.class,
                Map.of("pif.batch-test.enabled", "true", "pif.batch-test.concurrency", "2"));
        BedrockTestProperties access = bind("pif.bedrock-test", BedrockTestProperties.class, Map.of());
        BedrockProperties bedrock = new BedrockProperties("ap-southeast-1", MODEL, true);
        instructions = new Instructions(new InstructionsRepository(jdbc), JsonMapper.builder().build(), clock);
        controller = new BatchTestController(settings, access, bedrock, repository, new EmailParser(clock), clock,
                instructions);
        // Each call waits until the test completes it, keyed by the email's subject.
        ModelExtractor extractor = new ModelExtractor(JsonMapper.builder().build());
        runner = new BatchTestRunner(repository, settings, bedrock, clock, new BatchTestRunner.Extraction() {
            @Override
            public CompletableFuture<ModelExtractor.Result> start(BatchTestRepository.Claim claim) {
                return calls.computeIfAbsent(claim.subject(), subject -> new CompletableFuture<>());
            }

            @Override
            public ModelExtractor.SentRequest request(BatchTestRepository.Claim claim) {
                return extractor.sentRequest(claim.model(), claim.prompt(), claim.contract(),
                        new Reasoning(claim.thinking(), claim.effort()), claim.subject(), claim.textBody());
            }
        });
    }

    @Test
    void runsEveryEmailInTheBackgroundAndRecordsResultsMissingFieldsAndFailures() throws IOException {
        var run = upload(Map.of("a.eml", "Order A", "b.eml", "Order B", "c.eml", "Order C"), "readme.txt");
        assertThat(run.total()).isEqualTo(4);
        assertThat(run.skipped()).isEqualTo(1);
        assertThat(run.waiting()).isEqualTo(3);
        assertThat(run.prompt()).isEqualTo(BatchTestController.PROMPT);

        // Two slots: the tick starts two calls and returns at once; the third waits for a free slot.
        runner.tick();
        assertThat(calls).containsOnlyKeys("Order A", "Order B");
        runner.tick();
        assertThat(calls).hasSize(2);

        calls.get("Order A").complete(result(client("FCN", "16.57% p.a.", null)));
        calls.get("Order B").completeExceptionally(
                new ModelExtractor.ReplyRejected("The model's reply was not a JSON array.", "Sure! Here is"));
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);
        runner.tick();
        calls.get("Order C").complete(result(client("ELN", null, "1000123"), client("ELN", null, "1000456")));
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);

        var detail = controller.run(run.id(), superadmin()).getBody();
        assertThat(detail.run().done()).isEqualTo(2);
        assertThat(detail.run().failed()).isEqualTo(1);
        assertThat(detail.run().flagged()).isEqualTo(2);
        assertThat(detail.run().inputTokens()).isEqualTo(2000);
        assertThat(detail.run().cacheReadTokens()).isEqualTo(1800);
        assertThat(detail.emails()).extracting(BatchTestRepository.EmailSummary::fileName,
                        BatchTestRepository.EmailSummary::status, BatchTestRepository.EmailSummary::clients,
                        BatchTestRepository.EmailSummary::errorCode)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("a.eml", "DONE", 1, null),
                        org.assertj.core.groups.Tuple.tuple("b.eml", "FAILED", 0, "EXTRACTION_NOT_JSON"),
                        org.assertj.core.groups.Tuple.tuple("c.eml", "DONE", 2, null),
                        org.assertj.core.groups.Tuple.tuple("readme.txt", "SKIPPED", 0, null));

        var first = controller.email(detail.emails().getFirst().id(), superadmin()).getBody();
        assertThat(first.textBody()).isEqualTo("Body of Order A");
        assertThat(first.attachments()).containsExactly("term-sheet.pdf");
        assertThat(first.clients()).singleElement().satisfies(client -> {
            assertThat(client.values()).containsEntry("structureType", "FCN").containsEntry("clientId", null);
            assertThat(client.missing()).contains("clientId").doesNotContain("structureType", "couponRate");
        });
        var failed = controller.email(detail.emails().get(1).id(), superadmin()).getBody();
        // The refused reply is kept whole as the raw output, and the request shows what was sent.
        assertThat(failed.errorMessage()).isEqualTo("The model's reply was not a JSON array.");
        assertThat(failed.rawOutput()).isEqualTo("Sure! Here is");
        assertThat(failed.request().modelId()).isEqualTo(MODEL);
        assertThat(failed.request().inferenceConfig()).containsEntry("maxTokens", 5000);
        assertThat(failed.request().system()).hasSize(2);
        assertThat(failed.request().system().getFirst().text()).startsWith(BatchTestController.PROMPT.strip())
                .contains("Output contract");
        assertThat(failed.request().system().get(1).cachePoint()).containsEntry("type", "default");
        assertThat(failed.request().messages()).singleElement().satisfies(message -> {
            assertThat(message.role()).isEqualTo("user");
            assertThat(message.content()).singleElement().satisfies(content ->
                    assertThat(content.get("text")).contains("<subject>\nOrder B\n</subject>")
                            .contains("<email_body>\nBody of Order B\n</email_body>"));
        });
        assertThat(first.request().messages().getFirst().content().getFirst().get("text")).contains("Order A");
    }

    @Test
    void countsAnEmptyReplyAsNotAnOrderRatherThanMissingInfo() throws IOException {
        var run = upload(Map.of("a.eml", "Thanks"), null);
        runner.tick();
        calls.get("Thanks").complete(result());
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);

        var detail = controller.run(run.id(), superadmin()).getBody();
        assertThat(detail.run().done()).isEqualTo(1);
        assertThat(detail.run().notOrders()).isEqualTo(1);
        assertThat(detail.run().flagged()).isZero();
        assertThat(detail.emails()).singleElement().satisfies(email -> {
            assertThat(email.status()).isEqualTo("DONE");
            assertThat(email.clients()).isZero();
            assertThat(email.missing()).isZero();
        });
    }

    @Test
    void retriesFailedEmailsAndDropsAResultFromASupersededClaim() throws IOException {
        var run = upload(Map.of("a.eml", "Order A"), null);
        runner.tick();
        calls.remove("Order A").completeExceptionally(new RuntimeException("connection reset"));
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);
        var failed = controller.run(run.id(), superadmin()).getBody().emails().getFirst();
        assertThat(failed.errorCode()).isEqualTo("BEDROCK_CLIENT_ERROR");

        assertThat(controller.retry(run.id(), superadmin()).getBody().requeued()).isEqualTo(1);
        runner.tick();
        // The first claim's late answer must not overwrite the current one.
        var stale = new BatchTestRepository.Claim(failed.id(), UUID.randomUUID(), MODEL, "ap-southeast-1", "", null,
                null, null, "Order A", "");
        assertThat(repository.complete(stale, result(client("FCN", "1%", "1")), null, 1, Clock.systemUTC().instant()))
                .isFalse();
        calls.get("Order A").complete(result(client("FCN", "2%", "2")));
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);
        var email = controller.email(failed.id(), superadmin()).getBody();
        assertThat(email.status()).isEqualTo("DONE");
        assertThat(email.attempts()).isEqualTo(1);
        assertThat(email.clients().getFirst().values()).containsEntry("couponRate", "2%");

        controller.delete(run.id(), superadmin(), "tr.one");
        assertThat(controller.runs(superadmin()).getBody()).isEmpty();
    }

    @Test
    void refusesWithoutTheRoleAndRejectsWhatIsNotAZip() {
        var other = new MockHttpServletRequest();
        other.setAttribute(GatewayAuthentication.ROLES, List.of("ta"));
        assertThatThrownBy(() -> controller.runs(other)).isInstanceOfSatisfying(ApiException.class,
                denied -> assertThat(denied.status()).isEqualTo(HttpStatus.FORBIDDEN));

        var notZip = superadmin();
        notZip.setContent(OrderArchiveTest.utf8("plain text"));
        assertThatThrownBy(() -> controller.upload("orders.zip", null, null, null, null, notZip, "tr.one"))
                .isInstanceOfSatisfying(ApiException.class, invalid -> assertThat(invalid.code()).isEqualTo("INVALID_ARCHIVE"));
        assertThat(controller.runs(superadmin()).getBody()).isEmpty();
    }

    @Test
    void runsAnUploadWithThePromptItsUploaderStaged() throws IOException {
        String edited = "Extract only the coupon.";
        UUID promptId = controller.stagePrompt(new BatchTestController.PromptRequest(edited, null), superadmin(), "tr.one")
                .getBody().id();

        var run = upload(Map.of("a.eml", "Order A"), null, promptId);
        assertThat(run.prompt()).isEqualTo(edited);
        var now = Clock.systemUTC().instant();
        assertThat(repository.claim(1, 3, now, now.plusSeconds(300)).getFirst().prompt()).isEqualTo(edited);
        assertThat(upload(Map.of("b.eml", "Order B"), null).prompt()).isEqualTo(BatchTestController.PROMPT);

        // Another reviewer cannot run with it, and an empty prompt is refused rather than sent.
        var request = superadmin();
        request.setContent(OrderArchiveTest.zip(Map.of("c.eml", OrderArchiveTest.utf8(OrderArchiveTest.eml("C", "C")))));
        assertThatThrownBy(() -> controller.upload("orders.zip", MODEL, promptId, null, null, request, "tr.two"))
                .isInstanceOfSatisfying(ApiException.class, missing -> assertThat(missing.code()).isEqualTo("PROMPT_NOT_FOUND"));
        assertThatThrownBy(() -> controller.stagePrompt(new BatchTestController.PromptRequest(" ", null), superadmin(), "tr.one"))
                .isInstanceOfSatisfying(ApiException.class, empty -> assertThat(empty.code()).isEqualTo("PROMPT_REQUIRED"));
    }

    @Test
    void aRunKeepsItsThinkingAndEffortAndEveryCallSendsThem() throws IOException {
        var run = upload(Map.of("a.eml", "Order A"), null, null, "disabled", "LOW");
        assertThat(run.thinking()).isEqualTo("disabled");
        assertThat(run.effort()).isEqualTo("low");
        assertThat(upload(Map.of("b.eml", "Order B"), null).thinking()).isNull();
        runner.tick();
        calls.get("Order A").complete(result(client("FCN", "2%", "2")));
        calls.get("Order B").complete(result(client("FCN", "2%", "2")));
        await().atMost(Duration.ofSeconds(10)).until(runner::idle);
        var detail = controller.run(run.id(), superadmin()).getBody();
        var email = controller.email(detail.emails().getFirst().id(), superadmin()).getBody();
        assertThat(email.request().additionalModelRequestFields()).isEqualTo(Map.of(
                "thinking", Map.of("type", "disabled"), "output_config", Map.of("effort", "low")));
        assertThatThrownBy(() -> upload(Map.of("c.eml", "Order C"), null, null, null, "extreme"))
                .isInstanceOfSatisfying(ApiException.class, bad -> assertThat(bad.code()).isEqualTo("INVALID_EFFORT"));
    }

    @Test
    void runsWithTheSavedPromptAndContractOrAStagedContractAndKeepsWhichOne() throws IOException {
        var builtIn = upload(Map.of("a.eml", "Order A"), null);
        assertThat(builtIn.contract()).isEqualTo(instructions.view().builtInContract());

        var prompt = controller.save("prompt", new BedrockTestController.SaveInstruction("Saved prompt.", null),
                superadmin(), "tr.one").getBody();
        controller.save("contract", new BedrockTestController.SaveInstruction("Saved contract.", null), superadmin(),
                "tr.one");
        assertThat(controller.config(superadmin()).getBody().prompt()).isEqualTo("Saved prompt.");
        assertThat(controller.config(superadmin()).getBody().instructions().contract().savedBy()).isEqualTo("tr.one");
        var saved = upload(Map.of("b.eml", "Order B"), null);
        assertThat(saved.prompt()).isEqualTo("Saved prompt.");
        assertThat(saved.contract()).isEqualTo("Saved contract.");

        // A staged contract rides with the staged prompt; the claim carries both to the call.
        UUID promptId = controller.stagePrompt(new BatchTestController.PromptRequest("Edited prompt.", "Edited contract."),
                superadmin(), "tr.one").getBody().id();
        var edited = upload(Map.of("c.eml", "Order C"), null, promptId);
        assertThat(edited.contract()).isEqualTo("Edited contract.");
        var now = Clock.systemUTC().instant();
        assertThat(repository.claim(3, 3, now, now.plusSeconds(300)))
                .extracting(BatchTestRepository.Claim::subject, BatchTestRepository.Claim::contract)
                .contains(org.assertj.core.groups.Tuple.tuple("Order C", "Edited contract."),
                        org.assertj.core.groups.Tuple.tuple("Order B", "Saved contract."));

        // The database refuses a save that did not start from the newest version.
        assertThatThrownBy(() -> controller.save("prompt", new BedrockTestController.SaveInstruction("Stale.", null),
                superadmin(), "tr.two"))
                .isInstanceOfSatisfying(ApiException.class, stale -> assertThat(stale.code()).isEqualTo("INSTRUCTION_CHANGED"));
        assertThat(controller.save("prompt", new BedrockTestController.SaveInstruction("Newer.", prompt.version()),
                superadmin(), "tr.two").getBody().value()).isEqualTo("Newer.");
    }

    private BatchTestRepository.Run upload(Map<String, String> orders, String extra) throws IOException {
        return upload(orders, extra, null);
    }

    private BatchTestRepository.Run upload(Map<String, String> orders, String extra, UUID promptId) throws IOException {
        return upload(orders, extra, promptId, null, null);
    }

    private BatchTestRepository.Run upload(Map<String, String> orders, String extra, UUID promptId, String thinking,
                                           String effort) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        orders.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(order -> entries.put(order.getKey(),
                OrderArchiveTest.utf8(OrderArchiveTest.eml(order.getValue(), "Body of " + order.getValue()))));
        if (extra != null) entries.put(extra, OrderArchiveTest.utf8("notes"));
        var request = superadmin();
        request.setContentType("application/zip");
        request.setContent(OrderArchiveTest.zip(entries));
        var response = controller.upload("orders.zip", MODEL, promptId, thinking, effort, request, "tr.one");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody();
    }

    private static ModelExtractor.Result result(ModelExtractor.Client... clients) {
        return new ModelExtractor.Result(List.of(clients), List.of(), "[]", new ModelExtractor.Tokens(1000, 200, 900, 0));
    }

    /** A client with three of the fields; every other field is null and so missing. */
    private static ModelExtractor.Client client(String type, String coupon, String clientId) {
        Map<String, String> values = new LinkedHashMap<>();
        for (ModelFields.Field field : ModelFields.FIELDS) values.put(field.key(), null);
        values.put("structureType", type);
        values.put("couponRate", coupon);
        values.put("clientId", clientId);
        List<String> missing = values.entrySet().stream().filter(entry -> entry.getValue() == null)
                .map(Map.Entry::getKey).toList();

        return new ModelExtractor.Client(values, missing);
    }

    private static MockHttpServletRequest superadmin() {
        var request = new MockHttpServletRequest();
        request.setAttribute(GatewayAuthentication.ROLES, List.of("superadmin"));
        return request;
    }

    private static <T> T bind(String prefix, Class<T> type, Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate(prefix, Bindable.of(type));
    }
}
