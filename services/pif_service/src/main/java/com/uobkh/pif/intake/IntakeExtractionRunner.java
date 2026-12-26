package com.uobkh.pif.intake;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.extraction.BedrockErrors;
import com.uobkh.pif.extraction.BedrockOrderExtractor;
import com.uobkh.pif.extraction.BedrockProperties;
import com.uobkh.pif.extraction.Instructions;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.extraction.Reasoning;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends accepted mailbox emails to Bedrock, the way the batch test does: database rows are the queue, claims use SKIP
 * LOCKED with a lease, calls go out on the async client without holding a thread, and a small executor stores each
 * answer in a short transaction and then creates the order ({@link MailboxOrders}). The prompt and contract are the
 * saved ones; thinking and effort come from {@code pif.extraction}. With Bedrock disabled, accepted emails wait.
 * Only ids and codes are logged.
 */
@Component
public class IntakeExtractionRunner {
    private static final Logger log = LoggerFactory.getLogger(IntakeExtractionRunner.class);

    /** What one claim is sent with: the model, saved prompt and contract, and reasoning. */
    record Plan(String model, String prompt, String contract, Reasoning reasoning) { }

    /** Starts one extraction; the future completes when Bedrock answers. */
    interface Extraction {
        CompletableFuture<ModelExtractor.Result> start(IntakeExtractionRepository.Claim claim, Plan plan);

        ModelExtractor.SentRequest request(IntakeExtractionRepository.Claim claim, Plan plan);
    }

    private final IntakeExtractionRepository repository;
    private final IntakeExtractionProperties settings;
    private final BedrockProperties bedrock;
    private final Instructions instructions;
    private final MailboxOrders orders;
    private final JsonMapper json;
    private final Clock clock;
    private final Extraction extraction;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final ExecutorService completions = Executors.newFixedThreadPool(2, Thread.ofPlatform()
            .name("intake-extraction-result-", 0).daemon().factory());
    private BedrockRuntimeAsyncClient client;

    @Autowired
    IntakeExtractionRunner(IntakeExtractionRepository repository, IntakeExtractionProperties settings,
                           BedrockProperties bedrock, Instructions instructions, MailboxOrders orders, JsonMapper json,
                           Clock clock) {
        this(repository, settings, bedrock, instructions, orders, json, clock, null);
    }

    IntakeExtractionRunner(IntakeExtractionRepository repository, IntakeExtractionProperties settings,
                           BedrockProperties bedrock, Instructions instructions, MailboxOrders orders, JsonMapper json,
                           Clock clock, Extraction extraction) {
        this.repository = repository;
        this.settings = settings;
        this.bedrock = bedrock;
        this.instructions = instructions;
        this.orders = orders;
        this.json = json;
        this.clock = clock;
        ModelExtractor extractor = new ModelExtractor(json);
        this.extraction = extraction != null ? extraction : new Extraction() {
            @Override
            public CompletableFuture<ModelExtractor.Result> start(IntakeExtractionRepository.Claim claim, Plan plan) {
                return extractor.extractAsync(client(), plan.model(), plan.prompt(), plan.contract(), plan.reasoning(),
                        subject(claim), claim.textBody());
            }

            @Override
            public ModelExtractor.SentRequest request(IntakeExtractionRepository.Claim claim, Plan plan) {
                return extractor.sentRequest(plan.model(), plan.prompt(), plan.contract(), plan.reasoning(),
                        subject(claim), claim.textBody());
            }
        };
    }

    @Scheduled(fixedDelayString = "${pif.extraction.poll-interval-ms:2000}", initialDelay = 15_000)
    void tick() {
        if (!bedrock.enabled()) return;
        int free = settings.concurrency() - inFlight.get();
        if (free <= 0) return;
        Instant now = clock.instant();
        List<IntakeExtractionRepository.Claim> claims =
                repository.claim(free, settings.maxAttempts(), now, now.plus(settings.lease()));
        if (claims.isEmpty()) return;
        Plan plan = new Plan(bedrock.model(), instructions.prompt().value(), instructions.contract().value(),
                Reasoning.of(settings.thinking(), settings.effort()));
        claims.forEach(claim -> start(claim, plan));
    }

    /** Waits (for tests) until nothing is in flight. */
    boolean idle() {
        return inFlight.get() == 0;
    }

    private void start(IntakeExtractionRepository.Claim claim, Plan plan) {
        inFlight.incrementAndGet();
        CompletableFuture<ModelExtractor.Result> call;
        ModelExtractor.SentRequest sent = null;
        try {
            sent = extraction.request(claim, plan);
            call = extraction.start(claim, plan);
        } catch (RuntimeException failure) {
            call = CompletableFuture.failedFuture(failure);
        }
        ModelExtractor.SentRequest request = sent;
        call.whenCompleteAsync((result, failure) -> {
            try {
                if (failure == null) {
                    boolean notAnOrder = result.clients().isEmpty();
                    boolean stored = repository.complete(claim, stored(plan, result, request), notAnOrder, clock.instant());
                    log.info("Mailbox email {} extracted: {} client(s){}", claim.id(), result.clients().size(),
                            stored ? "" : " (claim taken over; result dropped)");
                    if (stored && !notAnOrder) orders.create(claim.id());
                } else {
                    fail(claim, plan, failure, request);
                }
            } catch (RuntimeException storing) {
                // The row stays RUNNING and is claimed again once its lease passes; the order sweep retries too.
                log.warn("Could not finish the extraction of mailbox email {}", claim.id(), storing);
            } finally {
                inFlight.decrementAndGet();
            }
        }, completions);
    }

    private IntakeExtractionRepository.Stored stored(Plan plan, ModelExtractor.Result result,
                                                     ModelExtractor.SentRequest request) {
        return new IntakeExtractionRepository.Stored(plan.model(), json.writeValueAsString(plan.reasoning()),
                json.writeValueAsString(result.clients()), json.writeValueAsString(result.warnings()), result.rawOutput(),
                request == null ? null : json.writeValueAsString(request), result.tokens().input(),
                result.tokens().output(), result.tokens().cacheRead(), result.tokens().cacheWrite());
    }

    private void fail(IntakeExtractionRepository.Claim claim, Plan plan, Throwable failure,
                      ModelExtractor.SentRequest request) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause() : failure;
        ApiException error = cause instanceof ApiException api ? api
                : BedrockErrors.translate(cause instanceof Exception exception ? exception
                        : new RuntimeException(cause), bedrock.region(), plan.model());
        String raw = error instanceof ModelExtractor.ReplyRejected rejected ? rejected.rawOutput() : null;
        String message = error.getMessage() + (raw != null || error.details().isEmpty() ? ""
                : "\n" + String.join("\n", error.details()));
        log.info("Mailbox email {} extraction failed: {}", claim.id(), error.code());
        boolean stored = repository.fail(claim, plan.model(), error.code(), message, raw,
                request == null ? null : json.writeValueAsString(request), clock.instant());
        if (stored) orders.create(claim.id());
    }

    private static String subject(IntakeExtractionRepository.Claim claim) {
        return claim.subject() == null ? "" : claim.subject();
    }

    private synchronized BedrockRuntimeAsyncClient client() {
        if (client == null) client = BedrockOrderExtractor.newAsyncClient(bedrock.region(), Math.max(1, settings.concurrency()));
        return client;
    }

    @PreDestroy
    void close() {
        completions.shutdown();
        if (client != null) client.close();
    }
}
