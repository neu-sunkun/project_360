package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.extraction.Instructions;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.Reasoning;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.extraction.BedrockProperties;
import com.uobkh.pif.intake.EmailParser;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Temporary PIF batch test, for the Workbench's pif-batch-test module: upload a .zip of sample order emails (.eml or
 * Outlook .msg); every email is run through Bedrock by {@link BatchTestRunner}, in the background, with the saved prompt
 * and contract ({@link Instructions}) or ones the reviewer edited, and the results are kept in PostgreSQL for review.
 * The upload is the raw zip ({@code application/zip}), not multipart, so the gateway's proxy streams it through
 * untouched; an edited prompt and contract are therefore staged first ({@code POST /prompts}) and named by the
 * upload's {@code promptId}. Nothing is sent and no order or case is created. Off unless {@code pif.batch-test.enabled}, and
 * only for the Bedrock test's roles.
 */
@RestController
@RequestMapping("/api/pif-batch-test")
class BatchTestController {
    private static final Logger log = LoggerFactory.getLogger(BatchTestController.class);
    // The built-in prompt, used until one is saved; each run stores the prompt and contract it used.
    static final String PROMPT = ModelExtractor.DEFAULT_PROMPT;
    private static final int RUN_LIST_LIMIT = 50;

    private final BatchTestProperties settings;
    private final BedrockTestProperties access;
    private final BedrockProperties bedrock;
    private final BatchTestRepository repository;
    private final EmailParser parser;
    private final Clock clock;
    private final Instructions instructions;

    BatchTestController(BatchTestProperties settings, BedrockTestProperties access, BedrockProperties bedrock,
                        BatchTestRepository repository, EmailParser parser, Clock clock, Instructions instructions) {
        this.settings = settings;
        this.access = access;
        this.bedrock = bedrock;
        this.repository = repository;
        this.parser = parser;
        this.clock = clock;
        this.instructions = instructions;
    }

    /** The models, the saved prompt (prompt) and contract, the fields and the upload limits. */
    @GetMapping(path = "/config", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Config> config(HttpServletRequest http) {
        allow(http);
        Instructions.View saved = instructions.view();
        return noStore(new Config(access.models(), access.models().getFirst().id(), bedrock.region(), bedrock.enabled(),
                saved.prompt().value(), ModelFields.FIELDS.stream().map(field -> new BedrockTestController.FieldView(
                        field.key(), field.label(), field.description(), field.allowed())).toList(),
                settings.maxArchiveSize().toBytes(), settings.maxEmails(), settings.concurrency(),
                ModelExtractor.MAX_PROMPT, saved, Reasoning.OPTIONS));
    }

    /** Saves the prompt or the contract for both test pages, as the Bedrock test's endpoint of the same path does. */
    @PutMapping(path = "/instructions/{kind}", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Instructions.Text> save(@PathVariable String kind,
                                           @RequestBody BedrockTestController.SaveInstruction request,
                                           HttpServletRequest http,
                                           @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        return noStore(BedrockTestController.saveInstruction(instructions, kind, request, actor, log));
    }

    /**
     * Stages an edited prompt, and an edited contract if any (null: the saved one at upload), for the next upload; the
     * upload names it with {@code promptId}.
     */
    @PostMapping(path = "/prompts", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<StagedPrompt> stagePrompt(@RequestBody PromptRequest request, HttpServletRequest http,
                                             @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        String prompt = request == null ? null : request.prompt();
        if (prompt == null || prompt.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROMPT_REQUIRED", "The prompt is empty");
        }
        if (prompt.length() > ModelExtractor.MAX_PROMPT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROMPT_TOO_LONG",
                    "The prompt is over " + ModelExtractor.MAX_PROMPT + " characters");
        }
        String contract = request.contract() == null || request.contract().isBlank() ? null : request.contract();
        if (contract != null && contract.length() > ModelExtractor.MAX_PROMPT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONTRACT_TOO_LONG",
                    "The contract is over " + ModelExtractor.MAX_PROMPT + " characters");
        }
        UUID id = UUID.randomUUID();
        repository.savePrompt(id, actor, clock.instant(), prompt, contract);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(new StagedPrompt(id));
    }

    /** thinking and effort are the run's {@link Reasoning}; blank leaves them to the model. */
    @PostMapping(path = "/runs", consumes = {"application/zip", "application/x-zip-compressed",
            MediaType.APPLICATION_OCTET_STREAM_VALUE}, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<BatchTestRepository.Run> upload(@RequestParam String fileName,
                                                   @RequestParam(required = false) String model,
                                                   @RequestParam(required = false) UUID promptId,
                                                   @RequestParam(required = false) String thinking,
                                                   @RequestParam(required = false) String effort,
                                                   HttpServletRequest http,
                                                   @RequestAttribute(GatewayAuthentication.ACTOR) String actor)
            throws IOException {
        allow(http);
        if (!bedrock.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BEDROCK_EXTRACTION_DISABLED",
                    "Live Bedrock extraction is disabled (PIF_BEDROCK_ENABLED).");
        }
        String name = fileName.strip();
        if (name.isEmpty() || name.length() > 255 || name.chars().anyMatch(Character::isISOControl)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE_NAME", "The file name is not valid");
        }
        BedrockTestProperties.Model chosen = model == null || model.isBlank() ? access.models().getFirst()
                : access.models().stream().filter(candidate -> candidate.id().equals(model)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "MODEL_NOT_ALLOWED",
                        "That model is not offered by this test"));
        String savedPrompt = instructions.prompt().value();
        String savedContract = instructions.contract().value();
        BatchTestRepository.StagedPrompt staged = promptId == null ? null : repository.prompt(promptId, actor)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "PROMPT_NOT_FOUND",
                        "The edited prompt was not found or has expired; upload again"));
        String prompt = staged == null ? savedPrompt : staged.prompt();
        String contract = staged == null || staged.contract() == null ? savedContract : staged.contract();
        Reasoning reasoning = Reasoning.of(thinking, effort);

        long max = settings.maxArchiveSize().toBytes();
        if (http.getContentLengthLong() > max) throw tooLarge(max);
        byte[] zip = http.getInputStream().readNBytes((int) Math.min(Integer.MAX_VALUE - 8, max + 1));
        if (zip.length > max) throw tooLarge(max);
        if (zip.length == 0) throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_UPLOAD", "The upload is empty");

        List<OrderArchive.Email> emails;
        try {
            emails = OrderArchive.read(new ByteArrayInputStream(zip),
                    new OrderArchive.Limits(settings.maxEmails(), settings.maxEmailSize().toBytes()), parser);
        } catch (OrderArchive.InvalidArchiveException invalid) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ARCHIVE", invalid.getMessage());
        }
        UUID runId = UUID.randomUUID();
        repository.create(runId, name, actor, clock.instant(), chosen.id(), bedrock.region(), prompt, contract,
                reasoning, emails);
        long skipped = emails.stream().filter(email -> email.skipReason() != null).count();
        // Names and counts only: the archive holds client emails.
        log.info("Batch test run {} by {}: {} files ({} skipped), model {}, prompt {} saved, contract {} saved, {}",
                runId, actor, emails.size(), skipped, chosen.id(), prompt.equals(savedPrompt) ? "is" : "is not",
                contract.equals(savedContract) ? "is" : "is not", reasoning);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(repository.run(runId).orElseThrow());
    }

    @GetMapping(path = "/runs", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<List<BatchTestRepository.Run>> runs(HttpServletRequest http) {
        allow(http);
        return noStore(repository.runs(RUN_LIST_LIMIT));
    }

    @GetMapping(path = "/runs/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<RunDetail> run(@PathVariable UUID id, HttpServletRequest http) {
        allow(http);
        BatchTestRepository.Run run = repository.run(id).orElseThrow(BatchTestController::runNotFound);
        return noStore(new RunDetail(run, repository.emails(id)));
    }

    @GetMapping(path = "/emails/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<BatchTestRepository.EmailDetail> email(@PathVariable UUID id, HttpServletRequest http) {
        allow(http);
        return noStore(repository.email(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "EMAIL_NOT_FOUND", "No such batch test email")));
    }

    /** Runs a run's failed emails again, e.g. after Bedrock access was fixed. */
    @PostMapping(path = "/runs/{id}/retry", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Retried> retry(@PathVariable UUID id, HttpServletRequest http) {
        allow(http);
        repository.run(id).orElseThrow(BatchTestController::runNotFound);
        return noStore(new Retried(repository.retryFailed(id)));
    }

    /** Removes a run's stored emails and results. */
    @DeleteMapping("/runs/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id, HttpServletRequest http,
                                @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        if (!repository.delete(id)) throw runNotFound();
        log.info("Batch test run {} deleted by {}", id, actor);
        return ResponseEntity.noContent().build();
    }

    private void allow(HttpServletRequest http) {
        if (!settings.enabled()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BATCH_TEST_DISABLED", "The batch test endpoint is off");
        }
        if (GatewayAuthentication.roles(http).stream().noneMatch(access.allowedRoles()::contains)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "BATCH_TEST_FORBIDDEN",
                    "The batch test needs one of the roles " + access.allowedRoles());
        }
    }

    private static ApiException tooLarge(long max) {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, "ARCHIVE_TOO_LARGE",
                "The archive is over " + max / (1024 * 1024) + " MB");
    }

    private static ApiException runNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND", "No such batch test run");
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    record Config(List<BedrockTestProperties.Model> models, String defaultModel, String region,
                  boolean bedrockEnabled, String prompt, List<BedrockTestController.FieldView> fields,
                  long maxArchiveBytes, int maxEmails, int concurrency, int maxPromptLength,
                  Instructions.View instructions, Reasoning.Options reasoning) { }

    record PromptRequest(String prompt, String contract) { }

    record StagedPrompt(UUID id) { }

    record RunDetail(BatchTestRepository.Run run, List<BatchTestRepository.EmailSummary> emails) { }

    record Retried(int requeued) { }
}
