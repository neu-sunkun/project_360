package com.uobkh.pif.sending;

import com.uobkh.pif.order.OrderTestData;
import com.uobkh.pif.order.PifOrder;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A client's PIF carries only its own product's extracted fields: Client Price reaches the client for ELN and options
 * (user decision, 2 December 2026), never for a product whose fields do not include it, even if a value was extracted.
 */
class EmailPlannerProductFieldsTest {
    private final EmailPlanner planner = new EmailPlanner(OrderTestData.properties());

    @Test
    void aClientPifCarriesOnlyItsProductsFields() {
        Map<String, String> fcn = new LinkedHashMap<>(OrderTestData.completeBatchValues());
        fcn.put("clientPrice", "99.5%");
        fcn.put("leverageFactor", "2");

        Map<String, Object> data = clientPif(fcn);

        assertThat(data).containsEntry("couponFrequency", "Monthly").containsEntry("koType", "Daily Close Memory")
                .doesNotContainKey("clientPrice").doesNotContainKey("leverageFactor");
    }

    @Test
    void anElnClientPifShowsItsClientPrice() {
        Map<String, String> eln = new LinkedHashMap<>();
        eln.put("structureType", "ELN");
        eln.put("sharesOrNotional", "SGD 100,000");
        eln.put("currency", "SGD");
        eln.put("initialSpotReferencePrice", "0.665");
        eln.put("issuer", "DBS");
        eln.put("underlyingAssets", "SPOST SP");
        eln.put("tenor", "35D");
        eln.put("strikeLevel", "90%");
        eln.put("clientPrice", "100.05%");
        eln.put("clientYield", "-0.52%");
        eln.put("clientId", "1000123");

        assertThat(clientPif(eln)).containsEntry("clientPrice", "100.05%").containsEntry("clientYield", "-0.52%");
    }

    @Test
    @SuppressWarnings("unchecked")
    void oneTemplateShowsTheRowsPifServiceChoseForTheProduct() {
        Map<String, Object> fcn = clientPif(OrderTestData.completeBatchValues());
        assertThat(fcn).containsEntry("productName", "Fixed Coupon Note");
        // PWM's FCN fields in PWM's order, under its labels; the product is its own line and the account is internal.
        assertThat((List<Map<String, String>>) fcn.get("details")).containsExactly(
                Map.of("label", "Notional", "value", "USD 150,000"),
                Map.of("label", "Currency", "value", "USD"),
                Map.of("label", "Spot Ref", "value", "142.30"),
                Map.of("label", "Issuer", "value", "OCBC"),
                Map.of("label", "Underlying", "value", "FUTU US"),
                Map.of("label", "Tenor (m)", "value", "6"),
                Map.of("label", "Strike %", "value", "80.00%"),
                Map.of("label", "Coupon % p.a.", "value", "16.57% p.a."),
                Map.of("label", "Coupon Frequency", "value", "Monthly"),
                Map.of("label", "KO Barrier %", "value", "100%"),
                Map.of("label", "KO Type", "value", "Daily Close Memory"));

        Map<String, Object> accumulator = clientPif(OrderTestData.completeAccumulatorValues());
        assertThat(accumulator).containsEntry("productName", "Accumulator");
        assertThat((List<Map<String, String>>) accumulator.get("details")).first()
                .isEqualTo(Map.of("label", "No. of shares per day before leverage", "value", "2"));
    }

    private Map<String, Object> clientPif(Map<String, String> values) {
        PifOrder order = OrderTestData.batchOrder(values);
        List<EmailPlanner.EmailPlan> plans = planner.orderEmails(order);
        return plans.stream().filter(plan -> plan.kind() == EmailPlanner.Kind.CLIENT_PIF).findFirst().orElseThrow()
                .data();
    }
}
