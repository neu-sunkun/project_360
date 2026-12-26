package com.uobkh.pif.order;

import com.uobkh.pif.bedrocktest.BedrockTestProperties;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.order.OrderDtos.EditFieldsRequest;
import com.uobkh.pif.order.OrderDtos.OrderDetail;
import com.uobkh.pif.order.OrderDtos.OrderPage;
import com.uobkh.pif.order.OrderDtos.PreviewRequest;
import com.uobkh.pif.order.OrderDtos.OpsDecisionRequest;
import com.uobkh.pif.order.OrderDtos.OrderSummary;
import com.uobkh.pif.order.OrderDtos.SubmitRequest;
import com.uobkh.pif.order.PifOrder.Status;
import com.uobkh.pif.sending.EmailPreviewer;
import com.uobkh.pif.workflow.CaseStarter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * TEMPORARY: the review API for the Workbench's "PIF Review (test)" module (registry key pif-review), under
 * /api/pif-test so the gateway's existing pif-test route serves it. Same gate as the Bedrock test (pif.bedrock-test:
 * enabled and an allowed role); edits and Submit also need the order's own TR, ops decisions an ops role
 * ({@link OrderAccess}). There is no Return: the TR verifies their own order. It delegates to {@link OrderService},
 * the same code as /api/v1/orders. Delete with package bedrocktest once the real review screen is routed.
 */
@RestController
@RequestMapping("/api/pif-test/reviews")
@Validated
class ReviewTestController {
    private final OrderService service;
    private final CaseStarter caseStarter;
    private final OrderAccess access;
    private final BedrockTestProperties settings;

    ReviewTestController(OrderService service, CaseStarter caseStarter, OrderAccess access,
                         BedrockTestProperties settings) {
        this.service = service;
        this.caseStarter = caseStarter;
        this.access = access;
        this.settings = settings;
    }

    /**
     * {@code products}: every product's fields in its order and labels, so the page redraws a client's fields the
     * moment its product changes, before saving.
     */
    record Config(String actor, boolean canOpsDecide, List<ModelFieldView> modelFields, List<ProductView> products) {
        Config(String actor, boolean canOpsDecide) {
            this(actor, canOpsDecide, views(ModelFields.FIELDS),
                    com.uobkh.pif.extraction.ProductCatalog.products().stream()
                            .map(product -> new ProductView(product.code(), product.name(), views(product.fields())))
                            .toList());
        }

        private static List<ModelFieldView> views(List<ModelFields.Field> fields) {
            return fields.stream()
                    .map(field -> new ModelFieldView(field.key(), field.label(), field.description(), field.allowed()))
                    .toList();
        }
    }

    record ModelFieldView(String key, String label, String description, List<String> allowed) { }

    record ProductView(String code, String name, List<ModelFieldView> fields) { }

    /** Whether the caller may edit and submit this order: only its own TR may. */
    record Access(boolean canDecide) { }

    @GetMapping("/config")
    Config config(HttpServletRequest http, @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        return new Config(actor, access.isOps(GatewayAuthentication.roles(http)));
    }

    @GetMapping("/orders/{id}/access")
    Access access(HttpServletRequest http, @PathVariable UUID id,
                  @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        return new Access(access.isOrderTr(actor, service.owner(id)));
    }

    @GetMapping("/orders")
    OrderPage list(HttpServletRequest http, @RequestParam(required = false) List<String> status,
                   @RequestParam(defaultValue = "0") @Min(0) int page,
                   @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        allow(http);
        return service.list(statuses(status), page, size);
    }

    @GetMapping("/orders/{id}")
    OrderDetail get(HttpServletRequest http, @PathVariable UUID id) {
        allow(http);
        return service.detail(id);
    }

    @PutMapping("/orders/{id}/fields")
    OrderDetail edit(HttpServletRequest http, @PathVariable UUID id, @Valid @RequestBody EditFieldsRequest request,
                     @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        access.requireOrderTr(actor, service.owner(id));
        return service.edit(id, request.version(), request.changes(), actor,
                GatewayAuthentication.workflowActorIfPresent(http), GatewayAuthentication.forwardedUserProof(http));
    }

    @PostMapping("/orders/{id}/preview")
    EmailPreviewer.Preview preview(HttpServletRequest http, @PathVariable UUID id,
                                   @RequestBody(required = false) PreviewRequest request) {
        allow(http);
        PreviewRequest changes = request == null ? new PreviewRequest(null, null, null, null) : request;
        return service.previewReviewed(id, changes.changes());
    }

    @PostMapping("/orders/{id}/submit")
    OrderDetail submit(HttpServletRequest http, @PathVariable UUID id, @Valid @RequestBody SubmitRequest request,
                       @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        access.requireOrderTr(actor, service.owner(id));
        return service.submitReviewed(id, request.version(), request.approvalToken(), actor,
                GatewayAuthentication.workflowActor(http), GatewayAuthentication.forwardedUserProof(http));
    }

    /** PIF ops (an ops RBAC role) decide an order whose send or return notice timed out. */
    @PostMapping("/orders/{id}/ops-decision")
    OrderDetail opsDecision(HttpServletRequest http, @PathVariable UUID id, @Valid @RequestBody OpsDecisionRequest request,
                            @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        access.requireOps(GatewayAuthentication.roles(http));
        return service.opsDecision(id, request.outcome(), request.note(), actor,
                GatewayAuthentication.workflowActor(http), GatewayAuthentication.forwardedUserProof(http));
    }

    @GetMapping("/ops-orders")
    List<OrderSummary> opsOrders(HttpServletRequest http) {
        allow(http);
        return service.waitingOnOps();
    }

    /** Retries opening the case (service intake route) for an order that has none yet. */
    @PostMapping("/orders/{id}/case")
    OrderDetail startCase(HttpServletRequest http, @PathVariable UUID id) {
        allow(http);
        caseStarter.startFromMailbox(id);
        return service.detail(id);
    }

    private void allow(HttpServletRequest http) {
        if (!settings.enabled()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REVIEW_TEST_DISABLED", "The PIF review test is off");
        }
        if (GatewayAuthentication.roles(http).stream().noneMatch(settings.allowedRoles()::contains)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "REVIEW_TEST_FORBIDDEN",
                    "The PIF review test needs one of the roles " + settings.allowedRoles());
        }
    }

    private static Set<Status> statuses(List<String> values) {
        Set<Status> statuses = EnumSet.noneOf(Status.class);
        if (values == null) return statuses;
        for (String value : values) {
            for (String part : value.split(",")) {
                if (part.isBlank()) continue;
                try {
                    statuses.add(Status.valueOf(part.strip().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException exception) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Unknown order status: " + part);
                }
            }
        }
        return statuses;
    }
}
