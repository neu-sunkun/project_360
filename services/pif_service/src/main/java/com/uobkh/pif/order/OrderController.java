package com.uobkh.pif.order;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.order.OrderDtos.EditFieldsRequest;
import com.uobkh.pif.order.OrderDtos.OrderDetail;
import com.uobkh.pif.order.OrderDtos.OrderPage;
import com.uobkh.pif.order.OrderDtos.PreviewRequest;
import com.uobkh.pif.order.OrderDtos.SubmitRequest;
import com.uobkh.pif.order.PifOrder.Status;
import com.uobkh.pif.sending.EmailPreviewer;
import com.uobkh.pif.workflow.CaseStarter;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * The review screen's API. {@link GatewayAuthentication} admits only the Workbench gateway and resolves the actor
 * from the user identity it sends. Only the order's own TR may edit or submit it ({@link OrderAccess}); there is no
 * Return, because the TR verifies their own order.
 */
@RestController
@RequestMapping("/api/v1")
@Validated
class OrderController {
    private final OrderService service;
    private final CaseStarter caseStarter;
    private final InboundEmailRepository emails;
    private final OrderAccess access;

    OrderController(OrderService service, CaseStarter caseStarter, InboundEmailRepository emails, OrderAccess access) {
        this.service = service;
        this.caseStarter = caseStarter;
        this.emails = emails;
        this.access = access;
    }

    /** {@code status} may repeat or be comma-separated; none means every status. */
    @GetMapping("/orders")
    OrderPage list(@RequestParam(required = false) List<String> status,
                   @RequestParam(defaultValue = "0") @Min(0) int page,
                   @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return service.list(statuses(status), page, size);
    }

    @GetMapping("/orders/{id}")
    OrderDetail get(@PathVariable UUID id) {
        return service.detail(id);
    }

    @PutMapping("/orders/{id}/fields")
    OrderDetail edit(HttpServletRequest http, @PathVariable UUID id, @Valid @RequestBody EditFieldsRequest request,
                     @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        access.requireOrderTr(actor, service.owner(id));
        return service.edit(id, request.version(), request.changes(), actor,
                GatewayAuthentication.workflowActorIfPresent(http), GatewayAuthentication.forwardedUserProof(http));
    }

    /** Renders the order's emails with the given unsaved changes. Saves nothing, sends nothing. */
    @PostMapping("/orders/{id}/preview")
    EmailPreviewer.Preview preview(@PathVariable UUID id, @RequestBody(required = false) PreviewRequest request) {
        PreviewRequest changes = request == null ? new PreviewRequest(null, null, null, null) : request;
        return service.preview(id, changes.changes());
    }

    @PostMapping("/orders/{id}/submit")
    OrderDetail submit(HttpServletRequest http, @PathVariable UUID id, @Valid @RequestBody SubmitRequest request,
                       @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        access.requireOrderTr(actor, service.owner(id));
        return service.submitAs(id, request.version(), request.templateVersions(), actor,
                GatewayAuthentication.workflowActorIfPresent(http), GatewayAuthentication.forwardedUserProof(http));
    }


    /** Retries creating the workflow case for an order whose case could not be created at intake. */
    @PostMapping("/orders/{id}/case")
    OrderDetail startCase(@PathVariable UUID id) {
        caseStarter.start(id);
        return service.detail(id);
    }

    @GetMapping("/intake/rejections")
    List<InboundEmailRepository.Rejection> rejections(@RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return emails.rejections(limit);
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
