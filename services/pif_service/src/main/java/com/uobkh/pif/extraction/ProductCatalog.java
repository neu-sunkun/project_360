package com.uobkh.pif.extraction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The PIF launch products (PWM's 13 Flow payoffs, December 2026) and, for each, the fields its review and client email
 * need, in PWM's order and under PWM's labels. Keys are {@link ModelFields}' keys, so a product only chooses and labels
 * fields; values are always copied from the TR's email as written.
 *
 * <p>PWM's "Denom" and "CCY" are both {@code currency}, the notional's currency (user decision, 3 December 2026). Spot
 * Ref is read from the TR's email, never a quote table. Every product starts with the product itself and ends with the
 * client's account number.
 */
public final class ProductCatalog {
    public record Product(String code, String name, List<ModelFields.Field> fields) { }

    // Plain constants, not built from ModelFields: ModelFields' product enum reads them while it initialises.
    private static final List<String> CODES = List.of("FCN", "SDFCN", "SDAC", "ACCU", "DECU", "BEN", "ELN", "PUT",
            "CALL", "TWINWIN", "PHOENIX", "DIGITAL", "DRAN");
    // Codes stored by earlier versions.
    private static final Map<String, String> ALIASES = Map.of("DQ", "DECU");

    private ProductCatalog() { }

    /** The product codes the model may answer, in PWM's order. */
    public static List<String> codes() {
        return CODES;
    }

    public static List<Product> products() {
        return Products.ALL;
    }

    /** The product for a code as stored or extracted (any case, spaces ignored, earlier aliases accepted). */
    public static Optional<Product> of(String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        String upper = code.strip().toUpperCase(Locale.ROOT);
        String canonical = ALIASES.getOrDefault(upper, upper);
        return Products.ALL.stream().filter(product -> product.code().equals(canonical)).findFirst();
    }

    /** The code a stored or extracted value stands for, or the value itself when it is no known product. */
    public static String canonical(String code) {
        return of(code).map(Product::code).orElse(code);
    }

    private static final class Products {
        static final List<Product> ALL = build();

        private static List<Product> build() {
            List<String> fcn = List.of("sharesOrNotional", "currency", "initialSpotReferencePrice", "issuer",
                    "underlyingAssets", "tenor:Tenor (m)", "strikeLevel", "couponRate", "couponFrequency",
                    "koBarrier", "koType");
            List<String> accumulator = List.of("sharesOrNotional:No. of shares per day before leverage",
                    "initialSpotReferencePrice", "issuer", "underlyingAssets", "currency", "tenor", "numberOfDays",
                    "settlementFrequency", "strikeLevel", "koBarrier:KO %", "koType", "koSettlement",
                    "guaranteePeriod", "leverageFactor");
            List<String> option = List.of("sharesOrNotional:Notional / no. of contracts", "initialSpotReferencePrice",
                    "issuer", "side", "underlyingAssets", "currency", "expiryDate", "strikeLevel", "settlementType",
                    "clientPrice");
            List<String> note = List.of("sharesOrNotional", "currency", "initialSpotReferencePrice", "issuer",
                    "underlyingAssets", "tenor");
            return List.of(
                    product("FCN", "Fixed Coupon Note", fcn),
                    product("SDFCN", "Step-Down Fixed Coupon Note", plus(fcn, "koStepdown")),
                    product("SDAC", "Stepdown Autocallable Note", List.of("sharesOrNotional", "currency",
                            "initialSpotReferencePrice", "issuer", "underlyingAssets", "tenor:Tenor (m)", "strikeLevel",
                            "couponRate:Conditional Coupon % p.a.", "koBarrier", "koType")),
                    product("ACCU", "Accumulator", accumulator),
                    product("DECU", "Decumulator", accumulator),
                    product("BEN", "Bonus Enhanced Note", plus(note, "strikeLevel:Put Strike %",
                            "couponRate:Coupon Flat %", "couponBarrier", "upsideParticipation")),
                    product("ELN", "Equity-Linked Note", plus(note, "strikeLevel", "clientPrice", "clientYield")),
                    product("PUT", "Put Option", option),
                    product("CALL", "Call Option", option),
                    product("TWINWIN", "TwinWin", plus(note, "strikeLevel", "couponRate", "autocallFrequency",
                            "koBarrier:KO %", "koType", "firstCallable", "kiBarrier", "kiType", "upsideParticipation")),
                    product("PHOENIX", "Phoenix", plus(fcn, "couponType")),
                    product("DIGITAL", "Digital Note", List.of("sharesOrNotional", "currency",
                            "initialSpotReferencePrice", "issuer", "underlyingAssets", "tenor:Tenor (m)", "strikeLevel",
                            "couponRate:Bonus Coupon")),
                    product("DRAN", "DRAN", plus(fcn, "couponType")));
        }

        private static List<String> plus(List<String> base, String... more) {
            List<String> all = new ArrayList<>(base);
            all.addAll(List.of(more));
            return all;
        }

        /** {@code key} or {@code key:Product label}, framed by the product and the client's account number. */
        private static Product product(String code, String name, List<String> specs) {
            List<ModelFields.Field> fields = new ArrayList<>();
            fields.add(ModelFields.field("structureType"));
            for (String spec : specs) {
                int colon = spec.indexOf(':');
                ModelFields.Field field = ModelFields.field(colon < 0 ? spec : spec.substring(0, colon));
                fields.add(colon < 0 ? field : field.labelled(spec.substring(colon + 1)));
            }
            fields.add(ModelFields.field("clientId"));
            return new Product(code, name, List.copyOf(fields));
        }
    }
}
