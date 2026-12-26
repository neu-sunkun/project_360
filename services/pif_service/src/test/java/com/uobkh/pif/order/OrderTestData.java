package com.uobkh.pif.order;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.extraction.OrderExtractor.Source;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A complete, synthetic order awaiting verification, for unit tests. */
public final class OrderTestData {
    private OrderTestData() { }

    public static PifOrder order() {
        Map<String, PifOrder.Field> fields = new LinkedHashMap<>();
        fields.put("issuer", new PifOrder.Field("SocGen", Source.PASTED_QUOTE));
        fields.put("product", new PifOrder.Field("FCN", Source.PASTED_QUOTE));
        fields.put("currency", new PifOrder.Field("USD", Source.PASTED_QUOTE));
        fields.put("tenor", new PifOrder.Field("6M", Source.PASTED_QUOTE));
        fields.put("size", new PifOrder.Field("USD 150,000", Source.PASTED_QUOTE));
        fields.put("strike", new PifOrder.Field("80%", Source.PASTED_QUOTE));
        fields.put("coupon", new PifOrder.Field("16.57%", Source.PASTED_QUOTE));
        fields.put("reofferPrice", new PifOrder.Field("99.5%", Source.PASTED_QUOTE));
        fields.put("side", new PifOrder.Field("Buy", Source.PASTED_QUOTE));
        return new PifOrder(UUID.fromString("11111111-1111-1111-1111-111111111111"), 1, "TR101", "Marcus Tan",
                "marcus.tan@example.com", PifOrder.Status.AWAITING_VERIFICATION, 1, fields,
                List.of(new PifOrder.Underlying("FUTU US", "Futu Holdings", "142.30", Source.FREE_TEXT)),
                List.of(new PifOrder.Client("1000123", "Lim Wei Jie", "lim.weijie@example.com", "TR101", true, "USD",
                        new BigDecimal("150000"))),
                "50bps upfront", 42L, "PIF-202610-0000001", "proc-1", null, null, null, null, null, null, null,
                Instant.EPOCH, Instant.EPOCH);
    }

    /** A mailbox order as the batch-test extraction makes it: the 8 model fields per client, no issuer or currency. */
    public static PifOrder batchOrder(Map<String, String> clientValues) {
        Map<String, PifOrder.Field> fields = new LinkedHashMap<>();
        fields.put("product", new PifOrder.Field("FCN", Source.MODEL));
        fields.put("tenor", new PifOrder.Field("6", Source.MODEL));
        fields.put("strike", new PifOrder.Field("80.00%", Source.MODEL));
        fields.put("coupon", new PifOrder.Field("16.57% p.a.", Source.MODEL));
        return new PifOrder(UUID.fromString("22222222-2222-2222-2222-222222222222"), 2, "TR101", "Marcus Tan",
                "marcus.tan@example.com", PifOrder.Status.AWAITING_VERIFICATION, 1, fields,
                List.of(new PifOrder.Underlying("FUTU US", null, "142.30", Source.MODEL)),
                List.of(new PifOrder.Client("1000123", "Lim Wei Jie", "lim.weijie@example.com", "TR101", true, null,
                        new BigDecimal("150000"), PifOrder.Ownership.OWN_TR, clientValues, clientValues)),
                null, 43L, "PIF-202611-0000002", "proc-2", null, null, null, null, null, null, null,
                Instant.EPOCH, Instant.EPOCH);
    }

    public static Map<String, String> completeBatchValues() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("structureType", "FCN");
        values.put("underlyingAssets", "FUTU US");
        values.put("sharesOrNotional", "USD 150,000");
        values.put("initialSpotReferencePrice", "142.30");
        values.put("strikeLevel", "80.00%");
        values.put("tenor", "6");
        values.put("couponRate", "16.57% p.a.");
        values.put("currency", "USD");
        values.put("issuer", "OCBC");
        values.put("couponFrequency", "Monthly");
        values.put("koBarrier", "100%");
        values.put("koType", "Daily Close Memory");
        values.put("clientId", "1000123");
        return values;
    }

    /** A complete accumulator client, as PWM's mandatory fields list it. */
    public static Map<String, String> completeAccumulatorValues() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("structureType", "ACCU");
        values.put("sharesOrNotional", "2");
        values.put("initialSpotReferencePrice", "172.30");
        values.put("issuer", "GS");
        values.put("underlyingAssets", "GOOG UW");
        values.put("currency", "USD");
        values.put("tenor", "12M");
        values.put("numberOfDays", "250");
        values.put("settlementFrequency", "Bi-weekly");
        values.put("strikeLevel", "80%");
        values.put("koBarrier", "103%");
        values.put("koType", "Daily Close");
        values.put("koSettlement", "After KO");
        values.put("guaranteePeriod", "4W");
        values.put("leverageFactor", "2");
        values.put("clientId", "1000123");
        return values;
    }

    public static PifProperties properties() {
        return new PifProperties(null, null,
                new PifProperties.Validation(List.of("issuer", "product", "currency", "tenor", "strike", "coupon")),
                null,
                new PifProperties.Sending("pif.client-confirmation", "pif.order-desk", "pif.order-returned",
                        "pif.products-desk"),
                null, null, null);
    }
}
