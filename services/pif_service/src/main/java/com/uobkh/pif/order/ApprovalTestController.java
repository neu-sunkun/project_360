package com.uobkh.pif.order;

import com.uobkh.pif.bedrocktest.BedrockTestProperties;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * EKS dev testing only: lets a superadmin tester play the EAM or the client after the send, by approving the order
 * the workflow waits on at Pending EAM or Client Approval ({@link ApprovalService}). Off (404) unless
 * {@code pif.test.approvals-enabled}, which uat and prod refuse at startup ({@link DevOnlyTestFlags}); the role gate
 * is the review test's ({@code pif.bedrock-test.allowed-roles}). Delete with package bedrocktest.
 */
@RestController
@RequestMapping("/api/pif-test/approvals")
class ApprovalTestController {
    private final ApprovalService service;
    private final BedrockTestProperties settings;
    private final boolean enabled;

    ApprovalTestController(ApprovalService service, BedrockTestProperties settings,
                           @Value("${pif.test.approvals-enabled:false}") boolean enabled) {
        this.service = service;
        this.settings = settings;
        this.enabled = enabled;
    }

    /** {@code pending} is null when no order waits at that approval. */
    record PendingResponse(String kind, ApprovalService.PendingOrder pending) { }

    @GetMapping("/{kind}/pending")
    PendingResponse pending(HttpServletRequest http, @PathVariable String kind) {
        allow(http);
        ApprovalKind approval = ApprovalKind.fromPath(kind);
        return new PendingResponse(approval.path(), service.pending(approval).orElse(null));
    }

    @PostMapping("/{kind}/{orderId}/approve")
    ApprovalService.Approval approve(HttpServletRequest http, @PathVariable String kind, @PathVariable UUID orderId,
                                     @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        ApprovalKind approval = ApprovalKind.fromPath(kind);
        return service.approve(approval, orderId, actor,
                GatewayAuthentication.workflowActor(http), GatewayAuthentication.forwardedUserProof(http));
    }

    private void allow(HttpServletRequest http) {
        if (!enabled) {
            throw new ApiException(HttpStatus.NOT_FOUND, "APPROVAL_TEST_DISABLED", "The PIF approval test is off");
        }
        if (GatewayAuthentication.roles(http).stream().noneMatch(settings.allowedRoles()::contains)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_TEST_FORBIDDEN",
                    "The PIF approval test needs one of the roles " + settings.allowedRoles());
        }
    }
}
