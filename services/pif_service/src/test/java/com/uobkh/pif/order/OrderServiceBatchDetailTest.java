package com.uobkh.pif.order;

import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.sending.EmailPreviewer;
import com.uobkh.pif.sending.NotificationClient;
import com.uobkh.pif.workflow.WorkflowClients;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The review shows a batch-extraction order with the batch test's fields only, never the catalog fields. */
class OrderServiceBatchDetailTest {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final InboundEmailRepository emails = mock(InboundEmailRepository.class);
    private final OrderService service = new OrderService(orders, mock(WorkflowDecisionRepository.class),
            mock(OrderAuditRepository.class), emails, new OrderValidation(OrderTestData.properties()),
            mock(OrderEditor.class), mock(EmailPreviewer.class), mock(NotificationClient.class),
            mock(WorkflowClients.class), mock(TransactionTemplate.class), OrderTestData.properties(),
            Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

    @Test
    void aBatchExtractionOrderShowsOnlyItsBatchFieldsAndCanBeSubmittedWhenComplete() {
        PifOrder order = OrderTestData.batchOrder(OrderTestData.completeBatchValues());
        when(orders.find(order.id())).thenReturn(Optional.of(order));
        when(emails.find(order.inboundEmailId())).thenReturn(Optional.of(
                new InboundEmailRepository.StoredEmail(order.inboundEmailId(), "marcus.tan@example.com", "FCN order",
                        Instant.EPOCH, "body")));

        OrderDtos.OrderDetail detail = service.detail(order.id());

        assertThat(detail.fields()).isEmpty();
        assertThat(detail.modelClients()).singleElement().satisfies(client -> {
            assertThat(client.fields()).extracting(ModelFields.Field::label).containsExactly("Product", "Notional",
                    "Currency", "Spot Ref", "Issuer", "Underlying", "Tenor (m)", "Strike %", "Coupon % p.a.",
                    "Coupon Frequency", "KO Barrier %", "KO Type", "Client ID");
            assertThat(client.missing()).isEmpty();
        });
        // One product on the order: the page's fields are that product's, under its labels.
        assertThat(detail.modelFields()).extracting(ModelFields.Field::label).startsWith("Product", "Notional")
                .contains("Coupon Frequency").doesNotContain("Leverage Factor");
        assertThat(detail.flags()).isEmpty();
        assertThat(detail.canSubmit()).isTrue();
    }

    @Test
    void aCatalogOrderStillShowsTheCatalogFields() {
        PifOrder order = OrderTestData.order();
        when(orders.find(order.id())).thenReturn(Optional.of(order));
        when(emails.find(order.inboundEmailId())).thenReturn(Optional.of(
                new InboundEmailRepository.StoredEmail(order.inboundEmailId(), "marcus.tan@example.com", "Order",
                        Instant.EPOCH, "body")));

        OrderDtos.OrderDetail detail = service.detail(order.id());

        assertThat(detail.fields()).extracting(OrderDtos.FieldView::key).contains("issuer", "currency", "product");
        assertThat(detail.modelFields()).isEmpty();
    }

    @Test
    void eachClientCarriesItsOwnProductsFieldsAndMissingFields() {
        PifOrder fcn = OrderTestData.batchOrder(OrderTestData.completeBatchValues());
        var accumulator = new java.util.LinkedHashMap<>(OrderTestData.completeAccumulatorValues());
        accumulator.put("leverageFactor", null);
        PifOrder.Client second = new PifOrder.Client("1000456", "Tan Mei Ling", "tan.meiling@example.com", "TR101",
                true, null, new java.math.BigDecimal("2"), PifOrder.Ownership.OWN_TR, accumulator, accumulator);
        PifOrder order = fcn.withContent(fcn.fields(), fcn.underlyings(),
                java.util.List.of(fcn.clients().getFirst(), second), fcn.feeRemarks());
        when(orders.find(order.id())).thenReturn(Optional.of(order));
        when(emails.find(order.inboundEmailId())).thenReturn(Optional.of(
                new InboundEmailRepository.StoredEmail(order.inboundEmailId(), "marcus.tan@example.com", "Orders",
                        Instant.EPOCH, "body")));

        OrderDtos.OrderDetail detail = service.detail(order.id());

        assertThat(detail.modelClients().get(0).fields()).extracting(ModelFields.Field::label)
                .contains("Coupon % p.a.").doesNotContain("Leverage Factor");
        assertThat(detail.modelClients().get(1).fields()).extracting(ModelFields.Field::label)
                .startsWith("Product", "No. of shares per day before leverage").contains("Leverage Factor")
                .doesNotContain("Coupon % p.a.");
        assertThat(detail.modelClients().get(0).missing()).isEmpty();
        assertThat(detail.modelClients().get(1).missing()).containsExactly("leverageFactor");
        // Two products: the page's fields are both products' together, in screen order.
        assertThat(detail.modelFields()).extracting(ModelFields.Field::key).contains("couponRate", "leverageFactor")
                .doesNotContain("clientYield", "side");
        assertThat(detail.canSubmit()).isFalse();
    }
}
