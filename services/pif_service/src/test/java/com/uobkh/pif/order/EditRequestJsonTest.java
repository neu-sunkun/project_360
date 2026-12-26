package com.uobkh.pif.order;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** The edit body distinguishes an omitted feeRemarks (unchanged) from an explicit null (cleared). */
class EditRequestJsonTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void omittedPartsLeaveTheOrderUnchanged() {
        OrderEditor.Changes changes = json.readValue("{\"version\":3}", OrderDtos.EditFieldsRequest.class).changes();

        assertThat(changes.isEmpty()).isTrue();
    }

    @Test
    void anExplicitNullClearsFeeRemarks() {
        OrderEditor.Changes changes =
                json.readValue("{\"version\":3,\"feeRemarks\":null}", OrderDtos.EditFieldsRequest.class).changes();

        assertThat(changes.feeRemarksChanged()).isTrue();
        assertThat(changes.feeRemarks()).isNull();
    }

    @Test
    void readsUnderlyingsAndClients() {
        OrderEditor.Changes changes = json.readValue("""
                {"version":3,"feeRemarks":"40bps",
                 "underlyings":[{"ticker":"FUTU US","name":"Futu","spot":"142.3"}],
                 "clients":[{"accountNumber":"1000123","currency":"USD","amount":75000}]}
                """, OrderDtos.EditFieldsRequest.class).changes();

        assertThat(changes.feeRemarks()).isEqualTo("40bps");
        assertThat(changes.underlyings()).containsExactly(new OrderEditor.UnderlyingChange("FUTU US", "Futu", "142.3"));
        assertThat(changes.clients()).singleElement()
                .satisfies(client -> assertThat(client.amount()).isEqualByComparingTo(new BigDecimal("75000")));
    }

    @Test
    void readsLiteralPerClientModelValuesWithoutNumericCoercion() {
        OrderEditor.Changes changes = json.readValue("""
                {"version":3,"modelClients":[{"clientKey":"client-0","values":{
                  "structureType":"FCN","underlyingAssets":"AAPL US, MSFT US",
                  "sharesOrNotional":"USD 150,000","initialSpotReferencePrice":"Market Close",
                  "strikeLevel":"80.00%","tenor":"12","couponRate":"16.57% p.a.","clientId":"00123"}}]}
                """, OrderDtos.EditFieldsRequest.class).changes();

        assertThat(changes.modelClients()).singleElement().satisfies(client -> {
            assertThat(client.clientKey()).isEqualTo("client-0");
            assertThat(client.values().get("sharesOrNotional")).isEqualTo("USD 150,000");
            assertThat(client.values().get("clientId")).isEqualTo("00123");
        });
    }
}
