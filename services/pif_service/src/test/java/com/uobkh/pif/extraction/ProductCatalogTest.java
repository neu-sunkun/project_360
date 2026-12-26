package com.uobkh.pif.extraction;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The 13 launch payoffs and their mandatory fields, as PWM listed them ("Mandatory Fields (13 Payoffs)", December
 * 2026). PWM's "Denom" and "CCY" are both the notional's currency (user decision, 3 December 2026), and Spot Ref is
 * read from the TR's email.
 */
class ProductCatalogTest {

    @Test
    void theLaunchProductsAreThe13PwmPayoffs() {
        assertThat(ProductCatalog.codes()).containsExactly("FCN", "SDFCN", "SDAC", "ACCU", "DECU", "BEN", "ELN",
                "PUT", "CALL", "TWINWIN", "PHOENIX", "DIGITAL", "DRAN");
    }

    @Test
    void eachProductAsksForPwmsMandatoryFieldsInPwmsOrder() {
        assertThat(labels("FCN")).containsExactly("Product", "Notional", "Currency", "Spot Ref", "Issuer", "Underlying",
                "Tenor (m)", "Strike %", "Coupon % p.a.", "Coupon Frequency", "KO Barrier %", "KO Type", "Client ID");
        assertThat(labels("SDFCN")).containsExactly("Product", "Notional", "Currency", "Spot Ref", "Issuer",
                "Underlying", "Tenor (m)", "Strike %", "Coupon % p.a.", "Coupon Frequency", "KO Barrier %", "KO Type",
                "KO Stepdown %", "Client ID");
        assertThat(labels("SDAC")).containsExactly("Product", "Notional", "Currency", "Spot Ref", "Issuer",
                "Underlying", "Tenor (m)", "Strike %", "Conditional Coupon % p.a.", "KO Barrier %", "KO Type",
                "Client ID");
        assertThat(labels("ACCU")).containsExactly("Product", "No. of shares per day before leverage", "Spot Ref",
                "Issuer", "Underlying", "Currency", "Tenor", "No. of days", "Settlement Frequency", "Strike %", "KO %",
                "KO Type", "KO Settlement", "Guarantee Period", "Leverage Factor", "Client ID");
        assertThat(labels("DECU")).isEqualTo(labels("ACCU"));
        assertThat(labels("BEN")).containsExactly("Product", "Notional", "Currency", "Spot Ref", "Issuer",
                "Underlying", "Tenor", "Put Strike %", "Coupon Flat %", "Coupon Barrier %", "Upside Participation %",
                "Client ID");
        assertThat(labels("ELN")).containsExactly("Product", "Notional", "Currency", "Spot Ref", "Issuer",
                "Underlying", "Tenor", "Strike %", "Client Price %", "Client Yield %", "Client ID");
        assertThat(labels("PUT")).containsExactly("Product", "Notional / no. of contracts", "Spot Ref", "Issuer",
                "Side", "Underlying", "Currency", "Expiry Date", "Strike %", "Settlement Type", "Client Price %",
                "Client ID");
        assertThat(labels("CALL")).isEqualTo(labels("PUT"));
        assertThat(labels("TWINWIN")).containsExactly("Product", "Notional", "Currency", "Spot Ref", "Issuer",
                "Underlying", "Tenor", "Strike %", "Coupon % p.a.", "Autocall Frequency", "KO %", "KO Type",
                "First Callable (end of period)", "KI %", "KI Type", "Upside Participation %", "Client ID");
        assertThat(labels("PHOENIX")).containsExactly("Product", "Notional", "Currency", "Spot Ref", "Issuer",
                "Underlying", "Tenor (m)", "Strike %", "Coupon % p.a.", "Coupon Frequency", "KO Barrier %", "KO Type",
                "Coupon Type", "Client ID");
        assertThat(labels("DIGITAL")).containsExactly("Product", "Notional", "Currency", "Spot Ref", "Issuer",
                "Underlying", "Tenor (m)", "Strike %", "Bonus Coupon", "Client ID");
        assertThat(labels("DRAN")).isEqualTo(labels("PHOENIX"));
    }

    @Test
    void productLabelsRenameSharedKeysWithoutChangingThem() {
        // The amount, strike and coupon keep one key each, so stored orders and email data still line up.
        assertThat(keyOf("ACCU", "No. of shares per day before leverage")).isEqualTo("sharesOrNotional");
        assertThat(keyOf("PUT", "Notional / no. of contracts")).isEqualTo("sharesOrNotional");
        assertThat(keyOf("BEN", "Put Strike %")).isEqualTo("strikeLevel");
        assertThat(keyOf("SDAC", "Conditional Coupon % p.a.")).isEqualTo("couponRate");
        assertThat(keyOf("DIGITAL", "Bonus Coupon")).isEqualTo("couponRate");
        assertThat(keyOf("FCN", "Spot Ref")).isEqualTo("initialSpotReferencePrice");
    }

    @Test
    void aStoredDqOrderReadsAsADecumulatorAndUnknownCodesAreNotProducts() {
        assertThat(ProductCatalog.of("dq")).map(ProductCatalog.Product::code).hasValue("DECU");
        assertThat(ProductCatalog.of(" fcn ")).map(ProductCatalog.Product::code).hasValue("FCN");
        assertThat(ProductCatalog.of("CLN")).isEmpty();
        assertThat(ProductCatalog.of(null)).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void theModelContractGivesEachProductItsOwnClosedObject() {
        Map<String, Object> items = (Map<String, Object>) ModelFields.schema().get("items");
        List<Map<String, Object>> shapes = (List<Map<String, Object>>) items.get("oneOf");
        // One shape per product, then one for an order that is none of them.
        assertThat(shapes).hasSize(14);

        Map<String, Object> accumulator = shape(shapes, "ACCU");
        assertThat(accumulator).containsEntry("additionalProperties", false);
        assertThat((List<Object>) accumulator.get("required")).containsExactly("structureType", "sharesOrNotional",
                "initialSpotReferencePrice", "issuer", "underlyingAssets", "currency", "tenor", "numberOfDays",
                "settlementFrequency", "strikeLevel", "koBarrier", "koType", "koSettlement", "guaranteePeriod",
                "leverageFactor", "clientId");
        Map<String, Object> properties = (Map<String, Object>) accumulator.get("properties");
        assertThat(properties.keySet()).containsExactlyElementsOf((List<String>) (List<?>) accumulator.get("required"));
        assertThat((Map<String, Object>) properties.get("sharesOrNotional")).extractingByKey("description").asString()
                .startsWith("PWM: No. of shares per day before leverage.");
        assertThat((Map<String, Object>) properties.get("structureType")).containsEntry("const", "ACCU");

        // An option has no tenor or coupon; a put carries its side and client price.
        assertThat((List<Object>) shape(shapes, "PUT").get("required")).contains("side", "clientPrice")
                .doesNotContain("tenor", "couponRate");
        for (String code : ProductCatalog.codes()) {
            assertThat((List<Object>) shape(shapes, code).get("required")).as(code).containsExactlyElementsOf(
                    ProductCatalog.of(code).orElseThrow().fields().stream().map(ModelFields.Field::key).toList());
        }

        Map<String, Object> unknown = shapes.getLast();
        assertThat((Map<String, Object>) ((Map<String, Object>) unknown.get("properties")).get("structureType"))
                .containsEntry("type", "null");
        assertThat((List<Object>) unknown.get("required")).containsExactly("structureType", "clientId");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> shape(List<Map<String, Object>> shapes, String code) {
        return shapes.stream().filter(shape -> code.equals(((Map<String, Object>) ((Map<String, Object>)
                shape.get("properties")).get("structureType")).get("const"))).findFirst().orElseThrow();
    }

    private static List<String> labels(String code) {
        return ProductCatalog.of(code).orElseThrow().fields().stream().map(ModelFields.Field::label).toList();
    }

    private static String keyOf(String code, String label) {
        return ProductCatalog.of(code).orElseThrow().fields().stream().filter(field -> field.label().equals(label))
                .findFirst().orElseThrow().key();
    }
}
