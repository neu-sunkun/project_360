package com.uobkh.pif.order;

import com.uobkh.pif.common.ApiException;
import org.springframework.http.HttpStatus;

import java.util.Locale;

/**
 * The parties the tester can represent when approving an order. The shared EAM approval stage accepts either party.
 */
public enum ApprovalKind {
    EAM("EAM_APPROVE", "EAM_APPROVED"),
    CLIENT("CLIENT_APPROVE", "CLIENT_APPROVED");

    private final String decision;
    private final String auditEvent;

    ApprovalKind(String decision, String auditEvent) {
        this.decision = decision;
        this.auditEvent = auditEvent;
    }

    /** The {@code pif_workflow_decision.decision} of this approval. */
    public String decision() { return decision; }

    /** The {@code order_audit_event.event_type} of this approval. */
    public String auditEvent() { return auditEvent; }

    ApprovalKind other() { return this == EAM ? CLIENT : EAM; }

    /** The lower-case name used in the API path ({@code eam}, {@code client}). */
    public String path() { return name().toLowerCase(Locale.ROOT); }

    /** Reads the API path segment; anything but {@code eam} or {@code client} is a 400. */
    public static ApprovalKind fromPath(String value) {
        for (ApprovalKind kind : values()) {
            if (kind.path().equals(value)) return kind;
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_APPROVAL_KIND",
                "The approval kind must be eam or client");
    }
}
