package com.uobkh.pif.extraction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every field the model extracts for a client, across all {@link ProductCatalog products}, in screen order. The JSON
 * schema sent to the model, the local validation of its reply and the Workbench boxes all come from this list; which
 * of them a product asks for, and under which label, is {@link ProductCatalog}'s. Values are copied as written.
 */
public final class ModelFields {
    public record Field(String key, String label, String description, List<String> allowed) {
        public Field(String key, String label, String description) {
            this(key, label, description, List.of());
        }

        /** The same field under a product's own label. */
        public Field labelled(String productLabel) {
            return new Field(key, productLabel, description, allowed);
        }
    }

    public static final List<Field> FIELDS = List.of(
            new Field("structureType", "Product",
                    "The product, one of the codes listed in the prompt; classify by the quote table's columns as well "
                            + "as its product label.",
                    ProductCatalog.codes()),
            new Field("sharesOrNotional", "Notional",
                    "This client's notional amount as written; for an accumulator or decumulator the number of shares "
                            + "per day before leverage; for an option the notional or number of contracts."),
            new Field("currency", "Currency",
                    "The currency of the notional (the order's denomination currency), e.g. USD."),
            new Field("initialSpotReferencePrice", "Spot Ref",
                    "The spot reference price stated in the email. For several underlyings, joined with \", \" in the "
                            + "same order as underlyingAssets. Never taken from a quote table or inferred."),
            new Field("issuer", "Issuer", "The issuer of the note or option, as written."),
            new Field("side", "Side", "For an option: Buy or Sell, as written."),
            new Field("underlyingAssets", "Underlying",
                    "The underlying asset(s), e.g. ticker and name. Several are joined with \", \" in the email's order."),
            new Field("tenor", "Tenor", "The tenor as written, with its unit (e.g. 12M, 35D)."),
            new Field("numberOfDays", "No. of days", "For an accumulator or decumulator: the number of days (# of days)."),
            new Field("expiryDate", "Expiry Date", "For an option: the expiry or final valuation date, as written."),
            new Field("strikeLevel", "Strike %", "The strike level, as written (e.g. 80.00%); the put strike for a BEN."),
            new Field("couponRate", "Coupon % p.a.",
                    "The coupon, as written: p.a. coupon, conditional coupon (SDAC), flat coupon (BEN) or bonus coupon "
                            + "(Digital Note). Not frequency, UF, reoffer or margin."),
            new Field("couponFrequency", "Coupon Frequency", "How often the coupon is paid, as written (e.g. Monthly)."),
            new Field("couponBarrier", "Coupon Barrier %", "The coupon barrier level, as written."),
            new Field("couponType", "Coupon Type", "The coupon type, as written (e.g. Memory)."),
            new Field("upsideParticipation", "Upside Participation %", "The upside participation rate, as written."),
            new Field("autocallFrequency", "Autocall Frequency", "How often autocall is observed, as written."),
            new Field("koBarrier", "KO Barrier %", "The knock-out (autocall) barrier level, as written."),
            new Field("koType", "KO Type", "The knock-out type, as written (e.g. Daily Close, Period End Memory)."),
            new Field("koStepdown", "KO Stepdown %", "The knock-out (autocall) step-down per period, as written."),
            new Field("koSettlement", "KO Settlement", "When an accumulator settles after knock-out, as written."),
            new Field("firstCallable", "First Callable (end of period)", "The first callable period, as written."),
            new Field("kiBarrier", "KI %", "The knock-in barrier level, as written."),
            new Field("kiType", "KI Type", "The knock-in type, as written (e.g. At Maturity)."),
            new Field("settlementFrequency", "Settlement Frequency", "How often an accumulator settles (e.g. Bi-weekly)."),
            new Field("guaranteePeriod", "Guarantee Period", "The guaranteed period, as written (e.g. 4W)."),
            new Field("leverageFactor", "Leverage Factor", "The leverage factor, as written (e.g. 2)."),
            new Field("settlementType", "Settlement Type", "For an option: Physical or Cash, as written."),
            new Field("clientPrice", "Client Price %", "The client price, as written (ELN and options)."),
            new Field("clientYield", "Client Yield %", "The client yield, as written (ELN)."),
            // No client name: the account number identifies the client, and the name comes from Client 360.
            new Field("clientId", "Client ID", "This client's identifier as written, e.g. account number."));

    private ModelFields() { }

    public static Field field(String key) {
        return FIELDS.stream().filter(field -> field.key().equals(key)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown model field " + key));
    }

    /**
     * The reply: one object per client, whose shape depends on its product ({@code oneOf}); an empty array when the
     * email is no order.
     */
    public static Map<String, Object> schema() {
        List<Map<String, Object>> shapes = new java.util.ArrayList<>();
        ProductCatalog.products().forEach(product -> shapes.add(productSchema(product)));
        shapes.add(unrecognisedSchema());
        Map<String, Object> items = new LinkedHashMap<>();
        items.put("oneOf", shapes);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "array");
        schema.put("items", items);
        return schema;
    }

    /**
     * One product's client object: {@code structureType} fixed to its code and exactly that product's fields (PWM's
     * list), every one required, each a string or null, nothing else allowed. Descriptions name PWM's label.
     */
    static Map<String, Object> productSchema(ProductCatalog.Product product) {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (Field field : product.fields()) {
            Map<String, Object> property = new LinkedHashMap<>();
            if (field.key().equals("structureType")) {
                property.put("const", product.code());
                property.put("description", "PWM: " + product.name() + ".");
            } else {
                property.put("type", List.of("string", "null"));
                property.put("description", "PWM: " + field.label() + ". " + field.description());
            }
            properties.put(field.key(), property);
        }
        return closed(properties);
    }

    /** An order that is none of the products: no product, only the client's account number, nothing guessed. */
    static Map<String, Object> unrecognisedSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("structureType", Map.of("type", "null",
                "description", "The order is none of the listed products."));
        properties.put("clientId", Map.of("type", List.of("string", "null"), "description", field("clientId").description()));
        return closed(properties);
    }

    private static Map<String, Object> closed(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.copyOf(properties.keySet()));
        schema.put("additionalProperties", false);
        return schema;
    }
}
