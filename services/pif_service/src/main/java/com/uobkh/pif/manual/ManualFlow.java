package com.uobkh.pif.manual;

import com.samskivert.mustache.Mustache;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.extraction.Amounts;
import com.uobkh.pif.extraction.BedrockOrderExtractor;
import com.uobkh.pif.extraction.BedrockProperties;
import com.uobkh.pif.extraction.FieldCatalog;
import com.uobkh.pif.extraction.KeyValueQuoteExtractor;
import com.uobkh.pif.extraction.OrderExtractor;
import com.uobkh.pif.order.OrderDtos.FieldView;
import com.uobkh.pif.order.OrderEditor;
import com.uobkh.pif.order.OrderValidation;
import com.uobkh.pif.order.PifOrder;
import com.uobkh.pif.register.Register;
import com.uobkh.pif.sending.EmailPlanner;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Stateless capture-only test flow. Draft/history/captured messages are held by the browser tab, not a live store. */
public final class ManualFlow {
    private final Register register;
    private final OrderEditor editor;
    private final OrderValidation validation;
    private final EmailPlanner planner;
    private final JsonMapper json;
    private final Clock clock;
    private final String region;
    private final String model;
    private final BedrockProperties bedrock;
    private final List<String> mandatory;
    private final Map<String, Template> templates;
    private final Fixture fixture;
    private final String sample;

    public ManualFlow(Register register, OrderEditor editor, OrderValidation validation, EmailPlanner planner,
                      ResourceLoader resources, JsonMapper json, Clock clock, BedrockProperties bedrock,
                      String registerFile, List<String> mandatory) throws IOException {
        this.register = register; this.editor = editor; this.validation = validation; this.planner = planner;
        this.json = json; this.clock = clock; this.bedrock = bedrock;
        this.region = bedrock.region(); this.model = bedrock.model();
        this.mandatory = List.copyOf(mandatory);
        try (var in = resources.getResource("classpath:manual-ui/templates.json").getInputStream()) {
            var tree = json.readTree(in);
            templates = new LinkedHashMap<>();
            for (String key : List.of("pif.client-confirmation", "pif.order-desk", "pif.order-returned")) {
                templates.put(key, json.treeToValue(tree.path(key), Template.class));
            }
        }
        try (var in = resources.getResource(registerFile).getInputStream()) {
            fixture = json.readValue(in, Fixture.class);
        }
        try (var in = resources.getResource("classpath:manual-ui/sample-email.txt").getInputStream()) {
            sample = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public Object config() {
        return Map.of("trs", fixture.trs(), "clients", fixture.clients(), "fields", FieldCatalog.FIELDS,
                "sample", sample, "region", region, "model", model, "bedrockEnabled", bedrock.enabled(), "delivery", "CAPTURE_ONLY");
    }

    public View extract(ExtractRequest request) {
        Register.TradingRepresentative tr = register.trByEmail(request.sender())
                .orElseThrow(() -> bad("SENDER_UNKNOWN", "Choose a sender from the test register."));
        long start = System.nanoTime();
        OrderExtractor.Extraction extraction;
        Map<String, String> evidence = Map.of();
        List<String> warnings = List.of();
        List<BedrockOrderExtractor.Allocation> allocations = List.of();
        int inputTokens = 0, outputTokens = 0;
        if ("BEDROCK".equals(request.provider())) {
            var result = new BedrockOrderExtractor(json, bedrock).extract(request.subject(), request.body());
            extraction = result.extraction(); evidence = result.evidence(); warnings = result.warnings();
            allocations = result.allocations(); inputTokens = result.inputTokens(); outputTokens = result.outputTokens();
        } else if ("RULE_BASED".equals(request.provider())) {
            extraction = new KeyValueQuoteExtractor().extract(request.subject(), request.body());
        } else throw bad("PROVIDER_UNKNOWN", "Choose Bedrock or the offline rule-based extractor.");

        Map<String, PifOrder.Field> fields = new LinkedHashMap<>();
        extraction.fields().forEach((key, value) -> fields.put(key, new PifOrder.Field(value.value(), value.source())));
        List<PifOrder.Client> clients = clients(extraction, allocations, tr.code(), fields);
        var underlyings = extraction.underlyings().stream()
                .map(u -> new PifOrder.Underlying(u.ticker(), u.name(), u.spot(), u.source())).toList();
        Instant now = clock.instant();
        PifOrder order = new PifOrder(UUID.randomUUID(), 0, tr.code(), tr.name(), tr.email(),
                PifOrder.Status.AWAITING_VERIFICATION, 1, fields, underlyings, clients, extraction.feeRemarks(),
                null, null, null, null, null, null, null, Map.of(), null, null, now, now);
        var report = new Report(request.provider(), "BEDROCK".equals(request.provider()) ? model : "KeyValueQuoteExtractor",
                evidence, warnings, inputTokens, outputTokens, (System.nanoTime() - start) / 1_000_000);
        return view(new Draft(order, request.subject(), request.body(), report, "REVIEW",
                List.of(new Event(now, "EXTRACTED", "Draft created using " + report.model())), List.of()));
    }

    public View review(ReviewRequest request) { return view(apply(request)); }

    public Preview preview(ReviewRequest request) {
        Draft draft = apply(request);
        List<Email> emails = render(draft.order());
        return new Preview(view(draft), emails, fingerprint(draft.order(), emails));
    }

    public Preview capture(CaptureRequest request) {
        Draft draft = canonical(request.draft());
        if ("CAPTURED".equals(draft.stage())) {
            return new Preview(view(draft), draft.captured(), fingerprint(draft.order(), draft.captured()));
        }
        if (!"REVIEW".equals(draft.stage())) throw bad("ORDER_CLOSED", "Start a new test for another instruction.");
        if (OrderValidation.blocks(validation.check(draft.order()))) {
            throw bad("VALIDATION_BLOCKED", "Complete the blocking checks before capturing emails.");
        }
        if (!draft.report().warnings().isEmpty() && !request.warningsReviewed()) {
            throw bad("WARNINGS_NOT_REVIEWED", "Review and acknowledge the extraction warnings first.");
        }
        List<Email> emails = render(draft.order());
        String hash = fingerprint(draft.order(), emails);
        if (!Objects.equals(hash, request.previewHash())) {
            throw new ApiException(HttpStatus.CONFLICT, "PREVIEW_OUTDATED", "Preview the current draft before capturing it.");
        }
        Draft captured = new Draft(draft.order(), draft.subject(), draft.body(), draft.report(), "CAPTURED",
                events(draft, "CAPTURED", emails.size() + " emails captured locally; no delivery performed"), emails);
        return new Preview(view(captured), emails, hash);
    }

    public Preview returnOrder(ReturnRequest request) {
        Draft draft = canonical(request.draft());
        if (!"REVIEW".equals(draft.stage())) throw bad("ORDER_CLOSED", "This test draft is already closed.");
        Email email = render(planner.returnEmail(draft.order(), request.note().strip()));
        Draft returned = new Draft(draft.order(), draft.subject(), draft.body(), draft.report(), "RETURNED",
                events(draft, "RETURNED", request.note().strip()), List.of(email));
        return new Preview(view(returned), List.of(email), fingerprint(draft.order(), List.of(email)));
    }

    private Draft apply(ReviewRequest request) {
        Draft draft = canonical(request.draft());
        if (!"REVIEW".equals(draft.stage())) throw bad("ORDER_CLOSED", "This test draft is already closed.");
        if (request.changes() == null || request.changes().isEmpty()) return draft;
        OrderEditor.Result result = editor.apply(draft.order(), request.changes());
        if (result.changes().isEmpty()) return draft;
        PifOrder o = result.order();
        PifOrder updated = new PifOrder(o.id(), 0, o.trCode(), o.trName(), o.trEmail(), o.status(), o.version() + 1,
                o.fields(), o.underlyings(), o.clients(), o.feeRemarks(), null, null, null, null,
                null, null, null, Map.of(), null, null, o.createdAt(), clock.instant());
        return new Draft(updated, draft.subject(), draft.body(), draft.report(), draft.stage(),
                events(draft, "EDITED", result.changes().size() + " changes saved in this tab"), List.of());
    }

    private View view(Draft draft) {
        List<OrderValidation.Flag> flags = validation.check(draft.order());
        List<FieldView> fields = FieldCatalog.FIELDS.stream().map(field -> {
            var value = draft.order().fields().get(field.key());
            return new FieldView(field.key(), field.label(), value == null ? null : value.value(),
                    value == null ? null : value.source(), mandatory.contains(field.key()), field.internal());
        }).toList();
        return new View(draft, fields, flags, "REVIEW".equals(draft.stage()) && !OrderValidation.blocks(flags));
    }

    private List<PifOrder.Client> clients(OrderExtractor.Extraction extraction,
                                        List<BedrockOrderExtractor.Allocation> allocations, String trCode,
                                        Map<String, PifOrder.Field> fields) {
        LinkedHashSet<String> accounts = new LinkedHashSet<>(extraction.accountNumbers());
        for (String name : extraction.clientNames()) {
            var matches = register.clientsOfTr(trCode).stream().filter(c -> c.name().equalsIgnoreCase(name)).toList();
            if (matches.size() == 1) accounts.add(matches.getFirst().accountNumber());
            else if (allocations.stream().noneMatch(a -> a.accountNumber() != null && name.equalsIgnoreCase(a.name()))) {
                accounts.add("Unresolved reference: " + name);
            }
        }
        List<PifOrder.Client> clients = new ArrayList<>();
        for (String account : accounts) {
            Register.Client found = register.clientByAccount(account).orElse(null);
            var amounts = allocations.stream().filter(a -> account.equals(a.accountNumber())
                    || (a.accountNumber() == null && found != null && found.name().equalsIgnoreCase(a.name()))).toList();
            String currency = amounts.size() == 1 ? amounts.getFirst().currency() : null;
            java.math.BigDecimal amount = amounts.size() == 1 ? Amounts.parse(amounts.getFirst().amount()) : null;
            if (accounts.size() == 1 && allocations.isEmpty()) {
                currency = fields.containsKey("currency") ? fields.get("currency").value() : null;
                amount = Amounts.parse(fields.containsKey("size") ? fields.get("size").value() : null);
            }
            clients.add(new PifOrder.Client(account, found == null ? null : found.name(), found == null ? null : found.email(),
                    found == null ? null : found.trCode(), found != null && trCode.equals(found.trCode()), currency, amount));
        }
        return clients;
    }

    private List<Email> render(PifOrder order) { return planner.orderEmails(order).stream().map(this::render).toList(); }

    private Email render(EmailPlanner.EmailPlan plan) {
        Template template = templates.get(plan.templateKey());
        if (template == null) throw bad("TEMPLATE_MISSING", "The local capture template is unavailable.");
        var to = plan.groups().isEmpty() ? plan.to() : List.of(new EmailPlanner.Address("products-desk@example.com", "Products Desk"));
        var compiler = Mustache.compiler().escapeHTML(false);
        String subject = compiler.compile(template.subject()).execute(plan.data()).replaceAll("[\\r\\n]+", " ").strip();
        return new Email(plan.kind().name(), plan.accountNumber(), plan.templateKey(), 1, to, plan.cc(), subject,
                compiler.compile(template.textBody()).execute(plan.data()));
    }

    private String fingerprint(PifOrder order, List<Email> emails) {
        try {
            byte[] bytes = json.writeValueAsBytes(Map.of("id", order.id(), "version", order.version(), "emails", emails));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }

    private List<Event> events(Draft draft, String type, String detail) {
        var history = new ArrayList<>(draft.history());
        history.add(new Event(clock.instant(), type, detail));
        return List.copyOf(history);
    }

    private static void requireDraft(Draft draft) {
        if (draft == null || draft.order() == null || draft.report() == null || draft.history() == null
                || draft.report().warnings() == null || draft.order().fields() == null
                || draft.order().clients() == null || draft.order().underlyings() == null || draft.captured() == null) {
            throw bad("DRAFT_REQUIRED", "Extract an email first.");
        }
    }

    private Draft canonical(Draft draft) {
        requireDraft(draft);
        var order = draft.order();
        var tr = register.trByEmail(order.trEmail()).orElseThrow(() -> bad("SENDER_UNKNOWN", "Choose a registered test TR."));
        if (!tr.code().equals(order.trCode())) throw bad("SENDER_UNKNOWN", "The draft TR does not match the test register.");
        // The browser holds the draft, so always resolve addresses and ownership again at the API boundary.
        var clients = order.clients().stream().map(c -> register.clientByAccount(c.accountNumber())
                .map(found -> new PifOrder.Client(found.accountNumber(), found.name(), found.email(), found.trCode(),
                        tr.code().equals(found.trCode()), c.currency(), c.amount()))
                .orElseGet(() -> new PifOrder.Client(c.accountNumber(), null, null, null, false, c.currency(), c.amount()))).toList();
        var resolved = order.withContent(order.fields(), order.underlyings(), clients, order.feeRemarks());
        PifOrder safe = new PifOrder(resolved.id(), 0, tr.code(), tr.name(), tr.email(), resolved.status(), resolved.version(),
                resolved.fields(), resolved.underlyings(), resolved.clients(), resolved.feeRemarks(), null, null, null, null,
                null, null, null, Map.of(), null, null, resolved.createdAt(), resolved.updatedAt());
        return new Draft(safe, draft.subject(), draft.body(), draft.report(), draft.stage(), draft.history(), draft.captured());
    }
    private static ApiException bad(String code, String message) { return new ApiException(HttpStatus.BAD_REQUEST, code, message); }

    public record ExtractRequest(@NotBlank @Size(max = 320) String sender, @NotNull @Size(max = 1000) String subject,
                                 @NotBlank @Size(max = 100000) String body, @NotBlank String provider) { }
    public record ReviewRequest(@NotNull @Valid Draft draft, OrderEditor.Changes changes) { }
    public record CaptureRequest(@NotNull @Valid Draft draft, @NotBlank String previewHash, boolean warningsReviewed) { }
    public record ReturnRequest(@NotNull @Valid Draft draft, @NotBlank @Size(max = 2000) String note) { }
    public record Draft(PifOrder order, String subject, String body, Report report, String stage,
                        List<Event> history, List<Email> captured) { }
    public record Report(String provider, String model, Map<String, String> evidence, List<String> warnings,
                         int inputTokens, int outputTokens, long elapsedMs) { }
    public record View(Draft draft, List<FieldView> fields, List<OrderValidation.Flag> flags, boolean canCapture) { }
    public record Preview(View view, List<Email> emails, String previewHash) { }
    public record Event(Instant at, String type, String detail) { }
    public record Email(String kind, String accountNumber, String templateKey, int templateVersion,
                        List<EmailPlanner.Address> to, List<EmailPlanner.Address> cc, String subject, String textBody) { }
    public record Template(String description, String subject, String textBody) { }
    private record Fixture(List<Register.TradingRepresentative> trs, List<Register.Client> clients) { }
}
