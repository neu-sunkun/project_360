package com.uobkh.pif.order;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.directory.Directory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * Who may act on an order, checked before anything is stored.
 * <ul>
 *   <li>Only the order's own TR may edit or submit it: the caller's username must belong to an active TR dealer in
 *   the {@link Directory} whose code is the order's {@code trCode}. No role substitutes for that. A directory that
 *   cannot answer now is a 503 to retry, never "not the TR".</li>
 *   <li>EKS dev testing only ({@code pif.test.uploader-acts-as-tr}, refused under the uat and prod profiles): the
 *   tester who uploaded a sample email through the test intake may also act as the TR of the order it made, and only
 *   of that order. This includes an unresolved-owner draft so the tester can correct it; the blocking ownership check
 *   still prevents Submit until a real TR/EAM dealer mapping is resolved.</li>
 *   <li>PIF ops (the people overseeing the PIF workflow, who decide an order whose send or return notice timed out)
 *   are the callers holding one of the Workbench RBAC roles in {@code pif.ops.roles}, as the gateway resolved them;
 *   empty means no one.</li>
 * </ul>
 */
@Component
public class OrderAccess {
    private final Directory directory;
    private final List<String> opsRoles;
    private final boolean uploaderActsAsTr;

    /** The order's TR, and the tester who uploaded its email through the test intake (null for mailbox mail). */
    public record Owner(String trCode, String uploadedBy) { }

    public OrderAccess(Directory directory, @Value("${pif.ops.roles:}") String opsRoles,
                       @Value("${pif.test.uploader-acts-as-tr:false}") boolean uploaderActsAsTr) {
        this.directory = directory;
        this.opsRoles = Arrays.stream(opsRoles.split(",")).map(String::strip).filter(value -> !value.isEmpty())
                .distinct().toList();
        this.uploaderActsAsTr = uploaderActsAsTr;
    }

    public boolean isOrderTr(String actor, Owner owner) {
        if (actor == null || actor.isBlank() || owner == null) return false;
        String trCode = owner.trCode();
        // The dev uploader override is scoped to this uploaded order only. It also keeps an unresolved draft
        // editable; OrderValidation still blocks Submit until ownership is resolved.
        if (uploaderActsAsTr && owner.uploadedBy() != null
                && owner.uploadedBy().equalsIgnoreCase(actor.strip())) {
            return true;
        }
        if (trCode == null || trCode.isBlank()) return false;
        try {
            return directory.dealersByEmail(actor.strip()).stream().anyMatch(dealer -> dealer.active()
                    && dealer.kind() == Directory.Kind.TR && trCode.equalsIgnoreCase(dealer.code()));
        } catch (Directory.Unavailable unavailable) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_UNAVAILABLE",
                    "Could not check who the order's TR is just now; try again");
        }
    }

    public void requireOrderTr(String actor, Owner owner) {
        if (!isOrderTr(actor, owner)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_TR", "Only the order's TR may change or submit it");
        }
    }

    public boolean isOps(List<String> roles) {
        return roles.stream().anyMatch(opsRoles::contains);
    }

    public void requireOps(List<String> roles) {
        if (!isOps(roles)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPS_NOT_ALLOWED",
                    "Only PIF ops may decide a timed-out PIF order");
        }
    }
}
