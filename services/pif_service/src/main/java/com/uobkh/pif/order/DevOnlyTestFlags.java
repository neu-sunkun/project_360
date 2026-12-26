package com.uobkh.pif.order;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Fails startup under the uat and prod profiles when dev-only order access, recipient redirection or opening cases
 * without a sender owner is on, every case is assigned to a test approver, or the approval test API is on.
 */
@Component
class DevOnlyTestFlags {
    DevOnlyTestFlags(Environment environment, @Value("${pif.test.uploader-acts-as-tr:false}") boolean uploaderActsAsTr,
                     @Value("${pif.test.recipient-override:}") String recipientOverride,
                     @Value("${pif.bedrock-test.enabled:false}") boolean reviewTestEnabled,
                     @Value("${pif.test.allow-unresolved-owner-case:false}") boolean allowUnresolvedOwnerCase,
                     @Value("${pif.test.ownership-checks-warn-only:false}") boolean ownershipWarnOnly,
                     @Value("${pif.test.verifier-override:}") String verifierOverride,
                     @Value("${pif.test.approvals-enabled:false}") boolean approvalsEnabled) {
        if (approvalsEnabled && environment.acceptsProfiles(Profiles.of("uat | prod"))) {
            throw new IllegalStateException("pif.test.approvals-enabled is for EKS dev only; "
                    + "turn it off under the uat and prod profiles");
        }
        if (verifierOverride != null && !verifierOverride.isBlank()
                && environment.acceptsProfiles(Profiles.of("uat | prod"))) {
            throw new IllegalStateException("pif.test.verifier-override is for EKS dev only; "
                    + "turn it off under the uat and prod profiles");
        }
        if (ownershipWarnOnly && environment.acceptsProfiles(Profiles.of("uat | prod"))) {
            throw new IllegalStateException("pif.test.ownership-checks-warn-only is for EKS dev only; "
                    + "turn it off under the uat and prod profiles");
        }
        if (uploaderActsAsTr && environment.acceptsProfiles(Profiles.of("uat | prod"))) {
            throw new IllegalStateException("pif.test.uploader-acts-as-tr is for EKS dev only; "
                    + "turn it off under the uat and prod profiles");
        }
        if (allowUnresolvedOwnerCase && environment.acceptsProfiles(Profiles.of("uat | prod"))) {
            throw new IllegalStateException("pif.test.allow-unresolved-owner-case is for EKS dev only; "
                    + "turn it off under the uat and prod profiles");
        }
        if (!recipientOverride.isBlank()) {
            if (environment.acceptsProfiles(Profiles.of("uat | prod"))) {
                throw new IllegalStateException("pif.test.recipient-override is for EKS dev only; "
                        + "turn it off under the uat and prod profiles");
            }
            if (!reviewTestEnabled) {
                throw new IllegalStateException("pif.test.recipient-override requires the PIF Review test feature");
            }
        }
    }
}
