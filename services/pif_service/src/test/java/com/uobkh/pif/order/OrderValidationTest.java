package com.uobkh.pif.order;

import com.uobkh.pif.extraction.OrderExtractor.Source;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OrderValidationTest {
    private final OrderValidation validation = new OrderValidation(OrderTestData.properties());

    @Test
    void aCompleteOrderHasNoChecks() {
        assertThat(validation.check(OrderTestData.order())).isEmpty();
    }

    @Test
    void anOrderWithoutASenderDealerMappingHasAnExplicitBlockingCheck() {
        PifOrder complete = OrderTestData.order();
        PifOrder unresolved = new PifOrder(complete.id(), complete.inboundEmailId(), null, complete.trName(),
                complete.trEmail(), complete.status(), complete.version(), complete.fields(), complete.underlyings(),
                complete.clients(), complete.feeRemarks(), complete.caseId(), complete.caseNumber(),
                complete.processInstanceId(), complete.caseError(), complete.submittedVersion(), complete.submittedBy(),
                complete.submittedAt(), complete.templateVersions(), complete.returnNote(), complete.sentAt(),
                complete.createdAt(), complete.updatedAt());

        assertThat(validation.check(unresolved)).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("SENDER_OWNERSHIP_UNRESOLVED");
            assertThat(flag.blocking()).isTrue();
        });
    }

    @Test
    void anUnderlyingWithoutASpotBlocksSubmit() {
        PifOrder order = OrderTestData.order();
        PifOrder edited = order.withContent(order.fields(),
                List.of(new PifOrder.Underlying("GOOGL US", "Alphabet", null, Source.PASTED_QUOTE)),
                order.clients(), order.feeRemarks());

        assertThat(validation.check(edited)).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("UNDERLYING_WITHOUT_SPOT");
            assertThat(flag.field()).isEqualTo("GOOGL US");
            assertThat(flag.blocking()).isTrue();
        });
    }

    @Test
    void clientAmountsAndCurrenciesAreChecked() {
        PifOrder order = OrderTestData.order();
        PifOrder edited = order.withContent(order.fields(), order.underlyings(), List.of(
                new PifOrder.Client("1000123", "Lim Wei Jie", "a@example.com", "TR101", true, "SGD",
                        new BigDecimal("100000")),
                new PifOrder.Client("1000456", "Rajesh Kumar", "b@example.com", "TR101", true, "USD", null)),
                order.feeRemarks());

        assertThat(validation.check(edited))
                .extracting(OrderValidation.Flag::code, OrderValidation.Flag::blocking)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("CLIENT_CURRENCY_MISMATCH", true),
                        org.assertj.core.groups.Tuple.tuple("CLIENT_AMOUNT_MISSING", true));
    }

    @Test
    void aCompleteBatchExtractionOrderIsNotCheckedAgainstCatalogFields() {
        // No issuer, no currency, no client currency, model-sourced fields: none of these are batch-test fields.
        assertThat(validation.check(OrderTestData.batchOrder(OrderTestData.completeBatchValues()))).isEmpty();
    }

    @Test
    void aMissingBatchFieldBlocksSubmitForThatClient() {
        var values = new java.util.LinkedHashMap<>(OrderTestData.completeBatchValues());
        values.put("couponRate", null);

        assertThat(validation.check(OrderTestData.batchOrder(values))).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("MISSING_FIELD");
            assertThat(flag.field()).isEqualTo("couponRate");
            assertThat(flag.message()).isEqualTo("Lim Wei Jie: Coupon % p.a. is required");
            assertThat(flag.blocking()).isTrue();
        });
    }

    @Test
    void anAccumulatorIsCheckedOnItsOwnFieldsUnderItsOwnLabels() {
        assertThat(validation.check(OrderTestData.batchOrder(OrderTestData.completeAccumulatorValues()))).isEmpty();

        var values = new java.util.LinkedHashMap<>(OrderTestData.completeAccumulatorValues());
        values.put("leverageFactor", null);
        values.put("sharesOrNotional", null);
        assertThat(validation.check(OrderTestData.batchOrder(values))).extracting(OrderValidation.Flag::message)
                .containsExactly("Lim Wei Jie: No. of shares per day before leverage is required",
                        "Lim Wei Jie: Leverage Factor is required");
    }

    @Test
    void anUnrecognisedProductBlocksSubmitAndNothingElseIsGuessed() {
        var values = new java.util.LinkedHashMap<>(OrderTestData.completeBatchValues());
        values.put("structureType", "CLN");

        assertThat(validation.check(OrderTestData.batchOrder(values))).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("PRODUCT_NOT_RECOGNISED");
            assertThat(flag.field()).isEqualTo("structureType");
            assertThat(flag.message()).isEqualTo("Lim Wei Jie: \"CLN\" is not a supported product");
            assertThat(flag.blocking()).isTrue();
        });
    }

    @Test
    void aClientMastersearchFoundIsNotReportedMissingButStillNeedsAnEmailAddress() {
        // Mastersearch placed the account (an EAM account here); the register file has no entry, so no name or email.
        PifOrder found = withClients(OrderTestData.batchOrder(OrderTestData.completeBatchValues()),
                new PifOrder.Client("1229292", null, null, "E001", true, null, new BigDecimal("150000"),
                        PifOrder.Ownership.EAM, OrderTestData.completeBatchValues(),
                        OrderTestData.completeBatchValues()));

        assertThat(validation.check(found)).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("CLIENT_WITHOUT_EMAIL");
            assertThat(flag.message()).isEqualTo("Account 1229292 has no email address in the client register");
            assertThat(flag.blocking()).isTrue();
        });
    }

    @Test
    void anAccountMastersearchDidNotFindIsReportedAsNotFound() {
        PifOrder missing = withClients(OrderTestData.batchOrder(OrderTestData.completeBatchValues()),
                new PifOrder.Client("1229292", null, null, null, false, null, new BigDecimal("150000"),
                        PifOrder.Ownership.NOT_FOUND, OrderTestData.completeBatchValues(),
                        OrderTestData.completeBatchValues()));

        assertThat(validation.check(missing)).extracting(OrderValidation.Flag::code)
                .containsExactly("ACCOUNT_NOT_FOUND");
    }

    private static PifOrder withClients(PifOrder order, PifOrder.Client... clients) {
        return order.withContent(order.fields(), order.underlyings(), List.of(clients), order.feeRemarks());
    }

    @Test
    void devTestingTurnsSenderAndClientRegisterChecksIntoWarnings() {
        PifOrder batch = OrderTestData.batchOrder(OrderTestData.completeBatchValues());
        PifOrder unowned = new PifOrder(batch.id(), batch.inboundEmailId(), null, batch.trName(), batch.trEmail(),
                batch.status(), batch.version(), batch.fields(), batch.underlyings(),
                List.of(new PifOrder.Client("1227772", null, null, null, true, null, new BigDecimal("150000"),
                        PifOrder.Ownership.OWN_TR, OrderTestData.completeBatchValues(),
                        OrderTestData.completeBatchValues())),
                batch.feeRemarks(), batch.caseId(), batch.caseNumber(), batch.processInstanceId(), batch.caseError(),
                null, null, null, null, null, null, batch.createdAt(), batch.updatedAt());

        var flags = new OrderValidation(OrderTestData.properties(), true).check(unowned);

        assertThat(flags).extracting(OrderValidation.Flag::code)
                .containsExactly("SENDER_OWNERSHIP_UNRESOLVED", "CLIENT_WITHOUT_EMAIL");
        assertThat(OrderValidation.blocks(flags)).isFalse();
        assertThat(OrderValidation.blocks(validation.check(unowned))).isTrue();
    }

    @Test
    void amountsThatDoNotAddUpToTheSizeAreAWarning() {
        PifOrder order = OrderTestData.order();
        PifOrder edited = order.withContent(order.fields(), order.underlyings(), List.of(
                new PifOrder.Client("1000123", "Lim Wei Jie", "a@example.com", "TR101", true, "USD",
                        new BigDecimal("100000"))), order.feeRemarks());

        assertThat(validation.check(edited)).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("CLIENT_AMOUNTS_DIFFER_FROM_SIZE");
            assertThat(flag.blocking()).isFalse();
        });
    }
}
