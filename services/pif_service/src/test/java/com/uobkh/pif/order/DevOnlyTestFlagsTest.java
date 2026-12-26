package com.uobkh.pif.order;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** Letting a tester act as a sample order's TR is for EKS dev only: UAT and production refuse to start with it. */
class DevOnlyTestFlagsTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(DevOnlyTestFlags.class);

    @ParameterizedTest
    @ValueSource(strings = {"uat", "prod", "prod,metrics"})
    void uatAndProductionRefuseToStartWhenTheUploaderMayActAsTr(String profiles) {
        context.withPropertyValues("spring.profiles.active=" + profiles, "pif.test.uploader-acts-as-tr=true")
                .run(started -> assertThat(started).hasFailed().getFailure()
                        .hasRootCauseMessage("pif.test.uploader-acts-as-tr is for EKS dev only; "
                                + "turn it off under the uat and prod profiles"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"uat", "prod", "prod,metrics"})
    void uatAndProductionRefuseRecipientRedirection(String profiles) {
        context.withPropertyValues("spring.profiles.active=" + profiles,
                        "pif.bedrock-test.enabled=true", "pif.test.recipient-override=reviewer@example.com")
                .run(started -> assertThat(started).hasFailed());
    }

    @org.junit.jupiter.api.Test
    void recipientRedirectionRequiresTheReviewTestFeature() {
        context.withPropertyValues("pif.test.recipient-override=reviewer@example.com")
                .run(started -> assertThat(started).hasFailed());
    }

    @org.junit.jupiter.api.Test
    void devReviewTestCanRedirectRecipients() {
        context.withPropertyValues("spring.profiles.active=dev", "pif.bedrock-test.enabled=true",
                        "pif.test.recipient-override=reviewer@example.com")
                .run(started -> assertThat(started).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"uat", "prod", "prod,metrics"})
    void uatAndProductionRefuseToOpenCasesWithoutASenderOwner(String profiles) {
        context.withPropertyValues("spring.profiles.active=" + profiles, "pif.test.allow-unresolved-owner-case=true")
                .run(started -> assertThat(started).hasFailed().getFailure()
                        .hasRootCauseMessage("pif.test.allow-unresolved-owner-case is for EKS dev only; "
                                + "turn it off under the uat and prod profiles"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"uat", "prod", "prod,metrics"})
    void uatAndProductionRefuseOwnershipChecksAsWarnings(String profiles) {
        context.withPropertyValues("spring.profiles.active=" + profiles, "pif.test.ownership-checks-warn-only=true")
                .run(started -> assertThat(started).hasFailed().getFailure()
                        .hasRootCauseMessage("pif.test.ownership-checks-warn-only is for EKS dev only; "
                                + "turn it off under the uat and prod profiles"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"uat", "prod", "prod,metrics"})
    void uatAndProductionRefuseToAssignCasesToATestApprover(String profiles) {
        context.withPropertyValues("spring.profiles.active=" + profiles,
                        "pif.test.verifier-override=tester@example.com")
                .run(started -> assertThat(started).hasFailed().getFailure()
                        .hasRootCauseMessage("pif.test.verifier-override is for EKS dev only; "
                                + "turn it off under the uat and prod profiles"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"uat", "prod", "prod,metrics"})
    void uatAndProductionRefuseTheApprovalTestApi(String profiles) {
        context.withPropertyValues("spring.profiles.active=" + profiles, "pif.test.approvals-enabled=true")
                .run(started -> assertThat(started).hasFailed().getFailure()
                        .hasRootCauseMessage("pif.test.approvals-enabled is for EKS dev only; "
                                + "turn it off under the uat and prod profiles"));
    }

    @org.junit.jupiter.api.Test
    void devMayUseTheApprovalTestApi() {
        context.withPropertyValues("spring.profiles.active=dev", "pif.test.approvals-enabled=true")
                .run(started -> assertThat(started).hasNotFailed());
    }

    @org.junit.jupiter.api.Test
    void devMayAssignCasesToATestApprover() {
        context.withPropertyValues("spring.profiles.active=dev", "pif.test.verifier-override=tester@example.com")
                .run(started -> assertThat(started).hasNotFailed());
    }

    @org.junit.jupiter.api.Test
    void devMayOpenCasesWithoutASenderOwner() {
        context.withPropertyValues("spring.profiles.active=dev", "pif.test.allow-unresolved-owner-case=true")
                .run(started -> assertThat(started).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"uat", "prod"})
    void uatAndProductionStartWithTheFlagOff(String profile) {
        context.withPropertyValues("spring.profiles.active=" + profile)
                .run(started -> assertThat(started).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "default"})
    void devStartsWithTheFlagOn(String profile) {
        context.withPropertyValues("spring.profiles.active=" + profile, "pif.test.uploader-acts-as-tr=true")
                .run(started -> assertThat(started).hasNotFailed());
    }
}
