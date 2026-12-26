package com.uobkh.pif.order;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.extraction.FieldCatalog;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.order.OrderDtos.EmailView;
import com.uobkh.pif.order.OrderDtos.FieldView;
import com.uobkh.pif.order.OrderDtos.OrderDetail;
import com.uobkh.pif.order.OrderDtos.OrderPage;
import com.uobkh.pif.order.OrderDtos.OrderSummary;
import com.uobkh.pif.order.OrderDtos.ModelClientView;
import com.uobkh.pif.order.PifOrder.Status;
import com.uobkh.pif.order.WorkflowDecisionRepository.ApprovedEmails;
import com.uobkh.pif.sending.EmailPreviewer;
import com.uobkh.pif.sending.NotificationClient;
import com.uobkh.pif.workflow.WorkflowClients;
import com.uobkh.pif.workflow.WorkflowRefusals;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The review-screen actions. Edits and decisions are recorded here first; only then is the workflow told, so the
 * workflow never acts on a decision this service has not stored. A failed workflow call leaves the decision stored
 * and the same request retries it.
 */
@Service
public class OrderService {
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final String WORKFLOW_LOOKUP_UNAVAILABLE = "Workflow Service could not read the task. Please try again.";
    private static final String SAVED_DECISION_DELIVERY_FAILED =
            "The decision is saved but the workflow could not be updated; send the same request again";
    private static final TypeReference<List<ModelExtractor.Client>> MODEL_CLIENTS = new TypeReference<>() { };
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final OrderRepository orders;
    private final WorkflowDecisionRepository decisions;
    private final OrderAuditRepository audit;
    private final InboundEmailRepository emails;
    private final OrderValidation validation;
    private final OrderEditor editor;
    private final EmailPreviewer previewer;
    private final NotificationClient notifications;
    private final WorkflowClients workflow;
    private final TransactionTemplate transactions;
    private final PifProperties.Sending sending;
    private final PifProperties.Workflow tasks;
    private final List<String> mandatory;
    private final Clock clock;

    public OrderService(OrderRepository orders, WorkflowDecisionRepository decisions, OrderAuditRepository audit, InboundEmailRepository emails,
                        OrderValidation validation, OrderEditor editor, EmailPreviewer previewer,
                        NotificationClient notifications, WorkflowClients workflow,
                        TransactionTemplate transactions, PifProperties properties, Clock clock) {
        this.orders = orders;
        this.decisions = decisions;
        this.audit = audit;
        this.emails = emails;
        this.validation = validation;
        this.editor = editor;
        this.previewer = previewer;
        this.notifications = notifications;
        this.workflow = workflow;
        this.transactions = transactions;
        this.sending = properties.sending();
        this.tasks = properties.workflow();
        this.mandatory = properties.validation().mandatoryFields();
        this.clock = clock;
    }

    public OrderPage list(Collection<Status> statuses, int page, int size) {
        List<OrderSummary> items = orders.list(statuses, size, Math.multiplyExact(page, size)).stream()
                .map(this::summary).toList();
        return new OrderPage(items, page, size, orders.count(statuses));
    }

    /** The workflow's send and return-notice steps give up after an hour (pif-order.bpmn). */
    private static final Duration OPS_TIMEOUT = Duration.ofHours(1);

    /**
     * Orders PIF ops must decide: submitted or returned more than an hour ago, and the workflow really waiting at the
     * matching timeout task (the send or notice may have been answered late, or the step not have timed out yet).
     */
    public List<OrderSummary> waitingOnOps() {
        return orders.unchangedSince(List.of(Status.SUBMITTED, Status.RETURNED), clock.instant().minus(OPS_TIMEOUT), 100)
                .stream().filter(order -> order.processInstanceId() != null && order.caseId() != null && workflow.waiting(
                        order.status() == Status.SUBMITTED ? tasks.sendTimeoutTaskKey() : tasks.returnTimeoutTaskKey(),
                        order.processInstanceId(), order.caseId()))
                .map(this::summary).toList();
    }

    private OrderSummary summary(PifOrder order) {
        InboundEmailRepository.StoredEmail email = emails.find(order.inboundEmailId()).orElseThrow();
        return new OrderSummary(order.id(), order.status(), order.version(), order.caseNumber(), order.trName(),
                order.trEmail(), email.subject(), order.value("product"), email.receivedAt(),
                order.clients().stream().map(client -> client.name() == null ? client.accountNumber()
                        : client.name()).toList(),
                validation.check(order).stream().filter(OrderValidation.Flag::blocking).count());
    }

    public OrderDetail detail(UUID id) {
        PifOrder order = hydrateModelClients(find(id));
        InboundEmailRepository.StoredEmail email = emails.find(order.inboundEmailId()).orElseThrow();
        // A batch-extraction order is reviewed on the batch test's fields alone; the catalog stays for older paths.
        boolean batch = OrderValidation.batchExtraction(order);
        List<FieldView> fields = new ArrayList<>();
        for (FieldCatalog.Field field : batch ? List.<FieldCatalog.Field>of() : FieldCatalog.FIELDS) {
            PifOrder.Field value = order.fields().get(field.key());
            fields.add(new FieldView(field.key(), field.label(), value == null ? null : value.value(),
                    value == null ? null : value.source(), mandatory.contains(field.key()), field.internal()));
        }
        List<ModelExtractor.Client> originalClients = originalModelClients(email.extractionClients());
        List<ModelClientView> modelClients = new ArrayList<>();
        for (int index = 0; index < order.clients().size(); index++) {
            PifOrder.Client client = order.clients().get(index);
            Map<String, String> extracted = index < originalClients.size()
                    && sameExtractedClient(order.clients().get(index), originalClients.get(index))
                    ? originalClients.get(index).values() : Map.of();
            Map<String, String> values = modelValues(client.modelValues().isEmpty() ? extracted : client.modelValues());
            Map<String, String> original = modelValues(client.originalModelValues().isEmpty() ? extracted
                    : client.originalModelValues());
            Map<String, String> sources = new LinkedHashMap<>();
            for (ModelFields.Field field : ModelFields.FIELDS) {
                String key = field.key();
                sources.put(key, Objects.equals(values.get(key), original.get(key)) ? "MODEL" : "EDITED");
            }
            List<ModelFields.Field> productFields = productFields(values.get("structureType"));
            List<String> missing = productFields.stream().filter(field -> values.get(field.key()) == null)
                    .map(ModelFields.Field::key).toList();
            modelClients.add(new ModelClientView("client-" + index, values, original, missing, sources,
                    productFields));
        }
        List<OrderValidation.Flag> flags = validation.check(order);
        return new OrderDetail(order.id(), order.status(), order.version(), order.caseId(), order.caseNumber(),
                order.processInstanceId(), order.caseError(), order.trCode(), order.trName(), order.trEmail(),
                new EmailView(email.from(), email.subject(), email.receivedAt(), email.textBody(), email.htmlBody()), fields,
                order.underlyings(), order.clients(), order.feeRemarks(), flags,
                order.status() == Status.AWAITING_VERIFICATION && !OrderValidation.blocks(flags),
                order.submittedVersion(), order.submittedBy(), order.submittedAt(), order.templateVersions(),
                order.returnNote(), order.sentAt(), audit.list(id), modelClients,
                batch ? pageFields(modelClients) : List.of());
    }

    /** A client's product's fields; for an unrecognised product, only the product and the account number. */
    private static List<ModelFields.Field> productFields(String code) {
        return com.uobkh.pif.extraction.ProductCatalog.of(code).map(com.uobkh.pif.extraction.ProductCatalog.Product::fields)
                .orElse(List.of(ModelFields.field("structureType"), ModelFields.field("clientId")));
    }

    /**
     * The fields the review page shows for the whole order: with one product, that product's under its labels;
     * with several, every field any of them asks for, in screen order under the general labels.
     */
    private static List<ModelFields.Field> pageFields(List<ModelClientView> clients) {
        List<List<ModelFields.Field>> distinct = clients.stream().map(ModelClientView::fields).distinct().toList();
        if (distinct.size() == 1) return distinct.getFirst();
        java.util.Set<String> keys = new java.util.HashSet<>();
        distinct.forEach(fields -> fields.forEach(field -> keys.add(field.key())));
        return ModelFields.FIELDS.stream().filter(field -> keys.contains(field.key())).toList();
    }

    private static Map<String, String> modelValues(Map<String, String> values) {
        Map<String, String> result = new LinkedHashMap<>();
        for (ModelFields.Field field : ModelFields.FIELDS) {
            result.put(field.key(), values == null ? null : values.get(field.key()));
        }
        return result;
    }

    private static List<ModelExtractor.Client> originalModelClients(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return JSON.readValue(json, MODEL_CLIENTS);
        } catch (RuntimeException invalid) {
            return List.of();
        }
    }

    /**
     * Saves the reviewer's changes. The first saved edit of a returned order moves it back to awaiting verification and
     * completes the workflow's correctOrder step with the new version: stored with the edit, then delivered.
     */
    public OrderDetail edit(UUID id, int version, OrderEditor.Changes changes, String actor, String workflowActor,
                            String userProof) {
        return edit(id, version, changes, actor, workflowActor, userProof, () -> {}, () -> {});
    }

    public OrderDetail edit(UUID id, int version, OrderEditor.Changes changes, String actor, String workflowActor,
                            String userProof, Runnable checkCorrectionEnabled, Runnable recheckAccess) {
        PifOrder current = find(id);
        WorkflowClients.WorkflowDecision correction = prepareCorrection(current, version, changes, workflowActor,
                userProof, checkCorrectionEnabled);
        boolean corrected = Boolean.TRUE.equals(transactions.execute(status -> {
            recheckAccess.run();
            PifOrder order = lockEditable(id, version);
            OrderEditor.Result result = editor.apply(order, changes);
            if (result.changes().isEmpty()) return false;
            boolean resubmission = order.status() == Status.RETURNED;
            if (resubmission && correction == null) throw versionConflict();
            Instant now = clock.instant();
            if (!orders.updateContent(result.order(), version, now)) throw versionConflict();
            audit.record(id, "EDITED", actor, Map.of("version", version + 1, "changes", result.changes(),
                    "resubmission", resubmission), now);
            if (!resubmission) return false;
            decisions.insert(id, correction, "CORRECT", version + 1, null, now);
            return true;
        }));
        if (corrected) decisions.findFor(id, "CORRECT").ifPresent(this::tellWorkflow);
        return detail(id);
    }

    private WorkflowClients.WorkflowDecision prepareCorrection(PifOrder order, int version, OrderEditor.Changes changes,
                                                                String workflowActor, String userProof,
                                                                Runnable checkCorrectionEnabled) {
        if (order.status() != Status.RETURNED || order.version() != version || changes.isEmpty()) return null;
        // A client-list edit refreshes contact data, so its result is only known after authorization.
        if ((changes.clients() == null || changes.clients().isEmpty())
                && editor.apply(hydrateModelClients(order), changes).changes().isEmpty()) return null;
        checkCorrectionEnabled.run();
        return authorizeDecision(tasks.correctTaskKey(), order, Map.of("pifOrderVersion", version + 1),
                workflowActor, userProof);
    }

    /** The order's emails with the reviewer's unsaved changes applied. Saves nothing and sends nothing. */
    public EmailPreviewer.Preview preview(UUID id, OrderEditor.Changes changes) {
        return previewer.preview(orderForPreview(id, changes));
    }

    public EmailPreviewer.Preview previewReviewed(UUID id, OrderEditor.Changes changes) {
        return previewer.prepare(orderForPreview(id, changes)).preview();
    }

    private PifOrder orderForPreview(UUID id, OrderEditor.Changes changes) {
        PifOrder order = find(id);
        return changes.isEmpty() ? order : editor.apply(order, changes).order();
    }

    /** The order's TR (and test uploader), whom {@link OrderAccess} checks the caller against. */
    public OrderAccess.Owner owner(UUID id) {
        return orders.owner(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
    }

    /** Keep PIF audit identity separate from the canonical Workflow task identity. */
    public OrderDetail submitAs(UUID id, int version, Map<String, Integer> previewed, String actor, String workflowActor,
                                String userProof) {
        return submitAs(id, version, previewed, actor, workflowActor, userProof, () -> {});
    }

    public OrderDetail submitAs(UUID id, int version, Map<String, Integer> previewed, String actor, String workflowActor,
                                String userProof, Runnable recheckAccess) {
        return submitAs(id, version, previewed, actor, workflowActor, userProof, recheckAccess, null);
    }

    public OrderDetail submitReviewed(UUID id, int version, String approvalToken, String actor, String workflowActor,
                                      String userProof) {
        return submitAs(id, version, null, actor, workflowActor, userProof, () -> {},
                Objects.requireNonNullElse(approvalToken, ""));
    }

    private OrderDetail submitAs(UUID id, int version, Map<String, Integer> previewed, String actor, String workflowActor,
                                 String userProof, Runnable recheckAccess, String approvalToken) {
        deliverPendingCorrection(id);
        PifOrder current = find(id);
        boolean retry = current.status() == Status.SUBMITTED && Objects.equals(current.submittedVersion(), version);
        if (retry) {
            requireSameApproval(id, version, approvalToken);
            decisions.findFor(id, "SUBMIT").ifPresent(saved -> tellWorkflow(saved));
            return detail(id);
        }
        boolean blocked = OrderValidation.blocks(validation.check(current));
        if (blocked && (current.trCode() == null || current.trCode().isBlank())) throw blockingChecks();
        requireAwaitingVerification(current);
        if (current.version() != version) throw versionConflict();
        if (blocked) throw blockingChecks();
        EmailPreviewer.Prepared approved = approvalToken == null ? null : approvedPreview(current, version, approvalToken);
        Map<String, Integer> templates = approved == null ? templateVersions(previewed) : approved.preview().templateVersions();
        WorkflowClients.WorkflowDecision prepared = authorizeDecision(tasks.verifyTaskKey(), current,
                Map.of("pifDecision", "SUBMIT", "pifOrderVersion", version), workflowActor, userProof);
        transactions.executeWithoutResult(status -> {
            recheckAccess.run();
            PifOrder locked = lock(id);
            if (locked.status() == Status.SUBMITTED && Objects.equals(locked.submittedVersion(), version)) {
                requireSameApproval(id, version, approvalToken);
                return; // Retrying: the decision is stored, the workflow may not have been told.
            }
            requireAwaitingVerification(locked);
            if (locked.version() != version) throw versionConflict();
            if (OrderValidation.blocks(validation.check(locked))) throw blockingChecks();
            Instant now = clock.instant();
            orders.markSubmitted(id, version, actor, templates, now);
            decisions.insert(id, prepared, "SUBMIT", version, null, now,
                    approved == null ? null : new ApprovedEmails(approvalToken, approved.plans()));
            audit.record(id, "SUBMITTED", actor, Map.of("version", version, "templateVersions", templates), now);
        });
        decisions.findFor(id, "SUBMIT").ifPresent(this::tellWorkflow);
        return detail(id);
    }

    private static ApiException blockingChecks() {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "ORDER_HAS_BLOCKING_CHECKS",
                "Resolve the flagged fields before submitting");
    }

    private void requireSameApproval(UUID id, int version, String approvalToken) {
        if (approvalToken != null && decisions.approvedEmails(id, version)
                .filter(approved -> !approvalToken.equals(approved.approvalToken())).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "PREVIEW_OUTDATED",
                    "This order has already been submitted with a different email preview");
        }
    }

    private EmailPreviewer.Prepared approvedPreview(PifOrder order, int version, String approvalToken) {
        if (approvalToken.isBlank()) {
            throw new ApiException(HttpStatus.CONFLICT, "PREVIEW_REQUIRED", "Preview all emails before submitting");
        }
        if (order.version() != version) throw versionConflict();
        EmailPreviewer.Prepared prepared = previewer.prepare(order);
        if (!approvalToken.equals(prepared.preview().approvalToken())) {
            throw new ApiException(HttpStatus.CONFLICT, "PREVIEW_OUTDATED",
                    "The email preview no longer matches the saved order or recipients. Preview the emails again.");
        }
        return prepared;
    }

    /**
     * Not offered at the API: the TR verifies their own order, so nobody returns it at Verify. Kept, with RETURNED and
     * correctOrder, for a later stage that sends an order back (EAM or client acceptance).
     */
    public OrderDetail returnOrder(UUID id, int version, String note, String actor, String workflowActor, String userProof) {
        deliverPendingCorrection(id);
        PifOrder current = find(id);
        if (current.status() == Status.RETURNED) {
            decisions.findFor(id, "RETURN").ifPresent(this::tellWorkflow);
            return detail(id);
        }
        WorkflowClients.WorkflowDecision prepared = authorizeDecision(tasks.verifyTaskKey(), current,
                Map.of("pifDecision", "RETURN", "pifOrderVersion", version, "pifReturnNote", note), workflowActor, userProof);
        transactions.executeWithoutResult(status -> {
            PifOrder locked = lock(id);
            requireAwaitingVerification(locked);
            if (locked.version() != version) throw versionConflict();
            Instant now = clock.instant();
            orders.markReturned(id, note, now);
            decisions.insert(id, prepared, "RETURN", version, note, now);
            audit.record(id, "RETURNED", actor, Map.of("version", version, "note", note), now);
        });
        decisions.findFor(id, "RETURN").ifPresent(this::tellWorkflow);
        return detail(id);
    }

    /**
     * The current versions of the PIF and desk templates, which the send will use. When the reviewer's preview
     * used older ones, Submit is refused so they approve what will actually be sent.
     */
    private Map<String, Integer> templateVersions(Map<String, Integer> previewed) {
        Map<String, Integer> current = new LinkedHashMap<>();
        try {
            for (String key : List.of(sending.clientTemplate(), sending.deskTemplate())) {
                current.put(key, notifications.latestVersion(key));
            }
        } catch (RestClientException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "NOTIFICATION_SERVICE_UNAVAILABLE",
                    "The email templates could not be checked; try again");
        }
        if (current.containsValue(0)) {
            throw new ApiException(HttpStatus.CONFLICT, "TEMPLATE_MISSING",
                    "An email template for this order does not exist in the Notification Service");
        }
        if (previewed != null) {
            for (Map.Entry<String, Integer> entry : current.entrySet()) {
                Integer seen = previewed.get(entry.getKey());
                if (seen != null && !seen.equals(entry.getValue())) {
                    throw new ApiException(HttpStatus.CONFLICT, "PREVIEW_OUTDATED",
                            "Template " + entry.getKey() + " changed since the preview; preview the emails again");
                }
            }
        }
        return current;
    }

    /** What PIF ops may decide when the workflow gave up waiting for the send or the return notice. */
    public enum OpsOutcome { RETRY, MARK_HANDLED, CANCEL }

    /**
     * PIF ops decide an order whose send (SUBMITTED) or return notice (RETURNED) timed out in the workflow. The effect on
     * the order and its audit is stored first, then the workflow's timeout task is completed.
     */
    /** The caller's ops role is checked at the API ({@link OrderAccess#requireOps}). */
    public OrderDetail opsDecision(UUID id, String outcome, String note, String actor, String workflowActor,
                                   String userProof) {
        if (note == null || note.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OPS_NOTE_REQUIRED", "Say why, in a note");
        }
        OpsOutcome decided;
        try {
            decided = OpsOutcome.valueOf(outcome == null ? "" : outcome);
        } catch (IllegalArgumentException unknown) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OPS_OUTCOME_INVALID", "The outcome must be one of RETRY, MARK_HANDLED, CANCEL");
        }
        // Repeating a decision whose delivery failed delivers it; its effect on the order is already stored.
        var undelivered = decisions.findFor(id, "OPS_" + decided.name())
                .filter(saved -> saved.deliveredAt() == null && note.strip().equals(saved.note()));
        if (undelivered.isPresent()) {
            tellWorkflow(undelivered.get());
            return detail(id);
        }
        PifOrder current = find(id);
        Status waitingAt = current.status();
        String taskKey = switch (waitingAt) {
            case SUBMITTED -> tasks.sendTimeoutTaskKey();
            case RETURNED -> tasks.returnTimeoutTaskKey();
            default -> throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_WAITING_ON_OPS",
                    "The order is " + waitingAt + "; only a submitted or returned order can time out");
        };
        WorkflowClients.WorkflowDecision prepared = authorizeDecision(taskKey, current,
                Map.of("pifOpsOutcome", decided.name(), "pifOpsNote", note.strip()), workflowActor, userProof);
        transactions.executeWithoutResult(status -> {
            PifOrder locked = lock(id);
            if (locked.status() != waitingAt) throw versionConflict();
            Instant now = clock.instant();
            Map<String, Object> details = Map.of("version", locked.version(), "note", note.strip());
            switch (decided) {
                case MARK_HANDLED -> {
                    if (waitingAt == Status.SUBMITTED) {
                        orders.markSent(id, now);
                        audit.record(id, "SENT_MANUALLY", actor, details, now);
                    } else {
                        audit.record(id, "RETURN_NOTICE_MANUAL", actor, details, now); // Still RETURNED: the TR corrects it.
                    }
                }
                case CANCEL -> {
                    orders.markCancelled(id, now);
                    audit.record(id, "CANCELLED", actor, details, now);
                }
                case RETRY -> audit.record(id, "OPS_RETRY", actor, details, now);
            }
            decisions.insert(id, prepared, "OPS_" + decided.name(), locked.version(), note.strip(), now);
        });
        decisions.findFor(id, "OPS_" + decided.name()).ifPresent(this::tellWorkflow);
        return detail(id);
    }

    private WorkflowClients.WorkflowDecision authorizeDecision(String taskKey, PifOrder order,
                                                                Map<String, Object> variables, String workflowActor,
                                                                String userProof) {
        GatewayAuthentication.requireUserProof(userProof);
        String actor = GatewayAuthentication.requireWorkflowActor(workflowActor);
        WorkflowClients.WorkflowDecision decision;
        try {
            decision = workflow.prepareDecision(taskKey, order.processInstanceId(), order.caseId(), variables, actor);
        } catch (HttpClientErrorException refused) {
            ApiException unauthorized = WorkflowRefusals.unauthorized(refused, WORKFLOW_LOOKUP_UNAVAILABLE);
            if (unauthorized != null) throw unauthorized;
            HttpStatus status = HttpStatus.resolve(refused.getStatusCode().value());
            String code = WorkflowRefusals.code(refused);
            if (status != null && code != null) {
                throw new ApiException(status, code, WorkflowRefusals.message(code));
            }
            if (status == HttpStatus.NOT_FOUND || status == HttpStatus.CONFLICT) {
                throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_PENDING", "This case changed. Refresh and try again.");
            }
            throw workflowLookupUnavailable();
        } catch (RestClientException | ServiceTokens.ServiceUnavailable | IllegalStateException unavailable) {
            throw workflowLookupUnavailable();
        }
        workflow.authorize(decision, userProof);
        return decision;
    }

    private static ApiException workflowLookupUnavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "WORKFLOW_UNAVAILABLE", WORKFLOW_LOOKUP_UNAVAILABLE);
    }

    /**
     * A correction whose delivery failed cannot be retried by repeating the edit: the order has left RETURNED. Until it
     * is delivered the workflow still waits at correctOrder, so the next decision delivers it first.
     */
    private void deliverPendingCorrection(UUID id) {
        decisions.findFor(id, "CORRECT").filter(saved -> saved.deliveredAt() == null).ifPresent(this::tellWorkflow);
    }

    private void tellWorkflow(WorkflowDecisionRepository.SavedDecision saved) {
        try {
            if (workflow.deliverDecision(saved.workflowDecision())
                    == WorkflowClients.Recorded.ALREADY_COMPLETED) {
                log.info("Order {}: the workflow already had this decision", saved.orderId());
            }
            decisions.markDelivered(saved.commandId(), clock.instant());
        } catch (HttpClientErrorException refused) {
            int status = refused.getStatusCode().value();
            log.warn("Workflow Service refused the decision for order {}: HTTP {}", saved.orderId(), status);
            ApiException unauthorized = WorkflowRefusals.unauthorized(refused, SAVED_DECISION_DELIVERY_FAILED,
                    "The decision is saved.");
            if (unauthorized != null) throw unauthorized;
            if (status == 403) {
                throw new ApiException(HttpStatus.FORBIDDEN, "REVIEWER_NOT_ALLOWED",
                        "The decision is saved but the workflow does not accept this reviewer");
            }
            throw new ApiException(HttpStatus.CONFLICT, "WORKFLOW_REFUSED_DECISION",
                    "The decision is saved but the workflow is not waiting for it (HTTP " + status + "); check the case");
        } catch (RestClientException | ServiceTokens.ServiceUnavailable exception) {
            log.warn("Could not record the decision for order {} in the workflow: {}", saved.orderId(),
                    exception.getClass().getSimpleName());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "WORKFLOW_NOT_UPDATED", SAVED_DECISION_DELIVERY_FAILED);
        }
    }

    private PifOrder lockEditable(UUID id, int version) {
        PifOrder order = hydrateModelClients(lock(id));
        if (order.status() != Status.AWAITING_VERIFICATION && order.status() != Status.RECEIVED
                && order.status() != Status.RETURNED) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_EDITABLE",
                    "Only an order awaiting verification can be edited");
        }
        if (order.version() != version) throw versionConflict();
        return order;
    }

    private static void requireAwaitingVerification(PifOrder order) {
        if (order.status() != Status.AWAITING_VERIFICATION) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_AWAITING_VERIFICATION",
                    "The order is " + order.status() + ", not awaiting verification");
        }
    }

    private PifOrder find(UUID id) {
        return orders.find(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
    }

    /** Older orders predate model values on the order JSON; recover their immutable extraction baseline when present. */
    private PifOrder hydrateModelClients(PifOrder order) {
        if (order.inboundEmailId() <= 0 || order.clients().stream()
                .allMatch(client -> !client.modelValues().isEmpty() && !client.originalModelValues().isEmpty())) {
            return order;
        }
        var email = emails.find(order.inboundEmailId()).orElse(null);
        if (email == null) return order;
        List<ModelExtractor.Client> extracted = originalModelClients(email.extractionClients());
        if (extracted.isEmpty()) return order;
        List<PifOrder.Client> clients = new ArrayList<>();
        for (int index = 0; index < order.clients().size(); index++) {
            PifOrder.Client client = order.clients().get(index);
            if (!client.modelValues().isEmpty() && !client.originalModelValues().isEmpty()) {
                clients.add(client);
                continue;
            }
            Map<String, String> values = index < extracted.size()
                    && sameExtractedClient(client, extracted.get(index)) ? extracted.get(index).values() : Map.of();
            clients.add(new PifOrder.Client(client.accountNumber(), client.name(), client.email(), client.trCode(),
                    client.registered(), client.currency(), client.amount(), client.ownership(), values,
                    client.originalModelValues().isEmpty() ? values : client.originalModelValues()));
        }
        return order.withContent(order.fields(), order.underlyings(), clients, order.feeRemarks());
    }

    private static boolean sameExtractedClient(PifOrder.Client client, ModelExtractor.Client extracted) {
        String account = extracted.values().get("clientId");
        return account != null && account.equals(client.accountNumber());
    }

    private PifOrder lock(UUID id) {
        return orders.lock(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
    }

    private static ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT",
                "The order changed since it was loaded; reload it and try again");
    }
}
