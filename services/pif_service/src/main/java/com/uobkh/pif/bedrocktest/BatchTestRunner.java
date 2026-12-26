package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.extraction.Instructions;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.Reasoning;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.extraction.BedrockErrors;
import com.uobkh.pif.extraction.BedrockOrderExtractor;
import com.uobkh.pif.extraction.BedrockProperties;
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
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Works through the batch test's PENDING emails without ever waiting on Bedrock in a thread: each tick claims as many
 * emails as this replica has free slots ({@code pif.batch-test.concurrency}), starts their calls on the async client
 * and returns. When a reply arrives, a small executor stores it in a short transaction. Safe on every replica at once:
 * claims use {@code FOR UPDATE SKIP LOCKED}, and an email whose replica stopped is claimed again after its lease.
 */
@Component
class BatchTestRunner {
    private static final Logger log = LoggerFactory.getLogger(BatchTestRunner.class);

    /** Starts one extraction; the future completes when Bedrock answers. */
    interface Extraction {
        CompletableFuture<ModelExtractor.Result> start(BatchTestRepository.Claim claim);

        /** The request start sends for this claim, stored with the result for the reviewer. */
        default ModelExtractor.SentRequest request(BatchTestRepository.Claim claim) { return null; }
    }

    private final BatchTestRepository repository;
    private final BatchTestProperties settings;
    private final BedrockProperties bedrock;
    private final Clock clock;
    private final Extraction extraction;
    private final AtomicInteger inFlight = new AtomicInteger();
    // Stores results off the SDK's event-loop threads; database work is short, so two threads are plenty.
    private final ExecutorService completions = Executors.newFixedThreadPool(2, Thread.ofPlatform()
            .name("batch-test-result-", 0).daemon().factory());
    private final Map<String, BedrockRuntimeAsyncClient> clients = new ConcurrentHashMap<>();

    @Autowired
    BatchTestRunner(BatchTestRepository repository, BatchTestProperties settings, BedrockProperties bedrock,
                    JsonMapper json, Clock clock) {
        this.repository = repository;
        this.settings = settings;
        this.bedrock = bedrock;
        this.clock = clock;
        ModelExtractor extractor = new ModelExtractor(json);
        this.extraction = new Extraction() {
            @Override
            public CompletableFuture<ModelExtractor.Result> start(BatchTestRepository.Claim claim) {
                return extractor.extractAsync(client(claim.region()), claim.model(), claim.prompt(),
                        contract(claim), reasoning(claim), subject(claim), claim.textBody());
            }

            @Override
            public ModelExtractor.SentRequest request(BatchTestRepository.Claim claim) {
                return extractor.sentRequest(claim.model(), claim.prompt(), contract(claim), reasoning(claim),
                        subject(claim), claim.textBody());
            }

            // A run from before contracts were kept used the built-in one.
            private String contract(BatchTestRepository.Claim claim) {
                return claim.contract() == null ? extractor.builtInContract() : claim.contract();
            }
        };
    }

    BatchTestRunner(BatchTestRepository repository, BatchTestProperties settings, BedrockProperties bedrock,
                    Clock clock, Extraction extraction) {
        this.repository = repository;
        this.settings = settings;
        this.bedrock = bedrock;
        this.clock = clock;
        this.extraction = extraction;
    }

    @Scheduled(fixedDelayString = "${pif.batch-test.poll-interval-ms:2000}")
    void tick() {
        if (!settings.enabled() || !bedrock.enabled()) return;
        int free = settings.concurrency() - inFlight.get();
        if (free <= 0) return;
        Instant now = clock.instant();
        List<BatchTestRepository.Claim> claims =
                repository.claim(free, settings.maxAttempts(), now, now.plus(settings.lease()));
        claims.forEach(this::start);
    }

    /** Waits (for tests) until nothing is in flight. */
    boolean idle() {
        return inFlight.get() == 0;
    }

    private void start(BatchTestRepository.Claim claim) {
        inFlight.incrementAndGet();
        long started = System.nanoTime();
        CompletableFuture<ModelExtractor.Result> call;
        ModelExtractor.SentRequest sent = null;
        try {
            sent = extraction.request(claim);
            call = extraction.start(claim);
        } catch (RuntimeException failure) {
            call = CompletableFuture.failedFuture(failure);
        }
        ModelExtractor.SentRequest request = sent;
        call.whenCompleteAsync((result, failure) -> {
            try {
                long elapsedMs = (System.nanoTime() - started) / 1_000_000;
                boolean stored = failure == null
                        ? repository.complete(claim, result, request, elapsedMs, clock.instant())
                        : fail(claim, failure, request, elapsedMs);
                if (!stored) log.info("Batch test email {} was taken over or deleted; result dropped", claim.id());
            } catch (RuntimeException storing) {
                // The row stays RUNNING and is claimed again once its lease passes.
                log.warn("Could not store the batch test result for email {}", claim.id(), storing);
            } finally {
                inFlight.decrementAndGet();
            }
        }, completions);
    }

    private boolean fail(BatchTestRepository.Claim claim, Throwable failure, ModelExtractor.SentRequest request,
                         long elapsedMs) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause() : failure;
        ApiException error = cause instanceof ApiException api ? api
                : BedrockErrors.translate(cause instanceof Exception exception ? exception
                        : new RuntimeException(cause), claim.region(), claim.model());
        // A refused reply is stored whole as the raw output, not squeezed into the message.
        String raw = error instanceof ModelExtractor.ReplyRejected rejected ? rejected.rawOutput() : null;
        String message = error.getMessage() + (raw != null || error.details().isEmpty() ? ""
                : "\n" + String.join("\n", error.details()));
        // Codes and AWS metadata only: the email and the model's reply stay out of the log.
        log.info("Batch test email {} failed: {}", claim.id(), error.code());
        return repository.fail(claim, error.code(), message, raw, request, elapsedMs, clock.instant());
    }

    // Checked at upload; a run from before they were kept leaves both to the model.
    private static Reasoning reasoning(BatchTestRepository.Claim claim) {
        return new Reasoning(claim.thinking(), claim.effort());
    }

    private static String subject(BatchTestRepository.Claim claim) {
        return claim.subject() == null ? "" : claim.subject();
    }

    private BedrockRuntimeAsyncClient client(String region) {
        return clients.computeIfAbsent(region,
                key -> BedrockOrderExtractor.newAsyncClient(key, Math.max(1, settings.concurrency())));
    }

    @PreDestroy
    void close() {
        completions.shutdown();
        clients.values().forEach(BedrockRuntimeAsyncClient::close);
    }
}
