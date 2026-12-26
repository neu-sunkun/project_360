package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.extraction.Instructions;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.Reasoning;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.extraction.BedrockProperties;
import com.uobkh.pif.intake.EmailParser;
import com.uobkh.pif.intake.InboundEmail;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Temporary Bedrock test: a pasted email body is packaged as the MIME Microsoft Graph returns for a received
 * message, read by the same {@link EmailParser} live intake uses, and extracted by the chosen Bedrock model with the
 * saved prompt and contract ({@link Instructions}), or edited ones for one request, into the fixed {@link ModelFields}.
 * Nothing about the email is stored, no case is opened and nothing is sent; the prompt and contract can be saved. The
 * browser reaches it through the gateway at the same paths (the Workbench's pif-test module); off unless
 * {@code pif.bedrock-test.enabled}, and only for the allowed RBAC roles.
 */
@RestController
@RequestMapping("/api/pif-test")
class BedrockTestController {
    private static final Logger log = LoggerFactory.getLogger(BedrockTestController.class);

    private final BedrockTestProperties settings;
    private final EmailParser parser;
    private final String mailbox;
    private final BedrockProperties bedrock;
    private final Clock clock;
    private final ModelExtractor extractor;
    private final Instructions instructions;

    @Autowired
    BedrockTestController(BedrockTestProperties settings, EmailParser parser, PifProperties properties,
                          BedrockProperties bedrock, JsonMapper json, Clock clock, Instructions instructions) {
        this(settings, parser, properties, bedrock, clock, new ModelExtractor(json), instructions);
    }

    BedrockTestController(BedrockTestProperties settings, EmailParser parser, PifProperties properties,
                          BedrockProperties bedrock, Clock clock, ModelExtractor extractor, Instructions instructions) {
        this.settings = settings;
        this.parser = parser;
        this.mailbox = properties.intake().mailboxAddress();
        this.bedrock = bedrock;
        this.clock = clock;
        this.extractor = extractor;
        this.instructions = instructions;
    }

    /**
     * What the screen offers: the models, the fields to show, and the saved prompt and contract (defaultPrompt is the
     * saved prompt, kept for older pages).
     */
    @GetMapping(path = "/config", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Config> config(HttpServletRequest http) {
        allow(http);
        Instructions.View saved = instructions.view();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Config(settings.models(),
                settings.models().getFirst().id(), bedrock.region(), saved.prompt().value(),
                ModelFields.FIELDS.stream().map(field -> new FieldView(field.key(), field.label(), field.description(),
                        field.allowed())).toList(), saved, Reasoning.OPTIONS));
    }

    /**
     * Saves the prompt or the contract as the new default for both test pages. basedOn names the version the editor
     * loaded (null for the built-in text); a newer save since then is a 409 INSTRUCTION_CHANGED.
     */
    @PutMapping(path = "/instructions/{kind}", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Instructions.Text> save(@PathVariable String kind, @RequestBody SaveInstruction request,
                                           HttpServletRequest http,
                                           @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(saveInstruction(instructions, kind, request, actor, log));
    }

    /** Shared with the batch test's identical endpoint: the two pages save the same prompt and contract. */
    static Instructions.Text saveInstruction(Instructions instructions, String kind, SaveInstruction request,
                                             String actor, Logger log) {
        Instructions.Kind which = Instructions.Kind.of(kind);
        Instructions.Text saved = instructions.save(which, request == null ? null : request.text(),
                request == null ? null : request.basedOn(), actor);
        log.info("Bedrock test {} saved by {} as version {}", which, actor, saved.version());
        return saved;
    }

    @PostMapping(path = "/extractions", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<TestResponse> extract(@Valid @RequestBody TestRequest request, HttpServletRequest http,
                                         @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        if (!bedrock.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BEDROCK_EXTRACTION_DISABLED",
                    "Live Bedrock extraction is disabled (PIF_BEDROCK_ENABLED).");
        }
        BedrockTestProperties.Model model = model(request.model());
        String savedPrompt = instructions.prompt().value();
        String savedContract = instructions.contract().value();
        String prompt = blank(request.prompt()) ? savedPrompt : request.prompt();
        String contract = blank(request.contract()) ? savedContract : request.contract();
        Reasoning reasoning = Reasoning.of(request.thinking(), request.effort());
        String subject = blank(request.subject()) ? "Structured product order" : request.subject().strip();
        String from = blank(request.from()) ? settings.defaultSender() : request.from().strip();
        GraphMimeMessage.Format format = request.format() == null ? GraphMimeMessage.Format.TEXT : request.format();

        byte[] mime;
        try {
            mime = GraphMimeMessage.build(from, mailbox, subject, request.body(), format, clock.instant());
        } catch (IllegalArgumentException invalid) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TEST_EMAIL", "The sender address is not valid");
        }
        InboundEmail email = parser.parse(mime);
        // Content stays out of the log: test emails may be real orders pasted for comparison.
        log.info("Bedrock test extraction for {} with {} ({} {} characters, prompt {} saved, contract {} saved, {})",
                actor, model.id(), request.body().length(), format, prompt.equals(savedPrompt) ? "is" : "is not",
                contract.equals(savedContract) ? "is" : "is not", reasoning);

        String emailSubject = email.subject() == null ? "" : email.subject();
        ModelExtractor.SentRequest sent = extractor.sentRequest(model.id(), prompt, contract, reasoning, emailSubject,
                email.textBody());
        long start = System.nanoTime();
        ModelExtractor.Result result;
        try {
            result = extractor.extract(bedrock.region(), model.id(), prompt, contract, reasoning, emailSubject,
                    email.textBody());
        } catch (ApiException failure) {
            throw new FailedExtraction(failure, sent);
        }
        Extraction extraction = new Extraction(model.id(), model.label(), bedrock.region(),
                !prompt.equals(savedPrompt), !contract.equals(savedContract), result.clients(), result.warnings(),
                result.rawOutput(), new Usage(result.tokens().input(), result.tokens().output(), result.tokens().cacheRead(),
                result.tokens().cacheWrite()),
                (System.nanoTime() - start) / 1_000_000, reasoning, sent);
        PackagedEmail packaged = new PackagedEmail(email.messageId(), email.from(), email.to(), email.subject(),
                format, mime.length, new String(mime, StandardCharsets.UTF_8), email.textBody(),
                format == GraphMimeMessage.Format.HTML ? parser.htmlBody(mime) : null);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new TestResponse(packaged, extraction));
    }

    /** A failed call is answered like any API error, plus the request that was sent, so the reviewer can see it. */
    @ExceptionHandler(FailedExtraction.class)
    ResponseEntity<FailedResponse> failed(FailedExtraction failed) {
        ApiException error = failed.error;
        return ResponseEntity.status(error.status()).cacheControl(CacheControl.noStore())
                .body(new FailedResponse(clock.instant(), error.status().value(), error.code(), error.getMessage(),
                        error.details(), failed.request));
    }

    static final class FailedExtraction extends RuntimeException {
        final ApiException error;
        final ModelExtractor.SentRequest request;

        FailedExtraction(ApiException error, ModelExtractor.SentRequest request) {
            super(error.getMessage(), error, false, false);
            this.error = error;
            this.request = request;
        }
    }

    private void allow(HttpServletRequest http) {
        if (!settings.enabled()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BEDROCK_TEST_DISABLED", "The Bedrock test endpoint is off");
        }
        if (GatewayAuthentication.roles(http).stream().noneMatch(settings.allowedRoles()::contains)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "BEDROCK_TEST_FORBIDDEN",
                    "The Bedrock test needs one of the roles " + settings.allowedRoles());
        }
    }

    /** Only a configured model may be called; none chosen means the first. */
    private BedrockTestProperties.Model model(String id) {
        if (blank(id)) return settings.models().getFirst();
        return settings.models().stream().filter(model -> model.id().equals(id)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "MODEL_NOT_ALLOWED",
                        "That model is not offered by this test"));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    record TestRequest(@Size(max = 1000) String subject, @Size(max = 320) String from,
                       @NotBlank @Size(max = 100000) String body, GraphMimeMessage.Format format,
                       @Size(max = 200) String model, @Size(max = ModelExtractor.MAX_PROMPT) String prompt,
                       @Size(max = ModelExtractor.MAX_PROMPT) String contract, @Size(max = 20) String thinking,
                       @Size(max = 20) String effort) { }

    record FieldView(String key, String label, String description, List<String> allowed) { }

    record Config(List<BedrockTestProperties.Model> models, String defaultModel, String region, String defaultPrompt,
                  List<FieldView> fields, Instructions.View instructions, Reasoning.Options reasoning) { }

    /** text is the new prompt or contract; basedOn is the version the editor loaded, null for the built-in text. */
    record SaveInstruction(String text, java.util.UUID basedOn) { }

    /** inputTokens is the uncached part; the cache counts are the system prompt read from or written to the cache. */
    record Usage(int inputTokens, int outputTokens, int cacheReadTokens, int cacheWriteTokens) { }

    /**
     * clients is the reply's array in order: each has every field key, and lists the unfilled ones in missing. An
     * empty array is the model's answer that the email is not an order (notAnOrder). customPrompt and
     * customContract mean an edited text, not the saved one, was used; reasoning is the thinking and effort sent
     * (null values: the model's default).
     */
    record Extraction(String model, String modelLabel, String region, boolean customPrompt, boolean customContract,
                      List<ModelExtractor.Client> clients, List<String> warnings, String rawOutput, Usage usage,
                      long elapsedMs, boolean notAnOrder, Reasoning reasoning, ModelExtractor.SentRequest request) {
        Extraction(String model, String modelLabel, String region, boolean customPrompt, boolean customContract,
                   List<ModelExtractor.Client> clients, List<String> warnings, String rawOutput, Usage usage,
                   long elapsedMs, Reasoning reasoning, ModelExtractor.SentRequest request) {
            this(model, modelLabel, region, customPrompt, customContract, clients, warnings, rawOutput, usage,
                    elapsedMs, clients.isEmpty(), reasoning, request);
        }
    }

    /** The email as live intake would see it: the packaged MIME and the text the model received. */
    record PackagedEmail(String messageId, String from, List<String> to, String subject, GraphMimeMessage.Format format,
                         int mimeBytes, String mime, String textBody, String htmlBody) { }

    record TestResponse(PackagedEmail email, Extraction extraction) { }

    /** The service's usual error fields, plus request: exactly what was sent to Bedrock. */
    record FailedResponse(Instant timestamp, int status, String code, String message, List<String> details,
                          ModelExtractor.SentRequest request) { }
}
