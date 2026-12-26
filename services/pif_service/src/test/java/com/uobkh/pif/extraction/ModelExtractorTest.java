package com.uobkh.pif.extraction;

import com.uobkh.pif.common.ApiException;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.model.*;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ModelExtractorTest {
    private static final String EMAIL = """
            Order: FCN
            Please place the below for my clients:
            1. Lim Wei Jie, a/c 1000123 - USD 150,000
            2. Tan Mei Ling (1000456) - USD 50,000
            Underlying: FUTU US, GOOGL US
            Spot ref 142.30, 178.55
            Strike: 80.00%
            Tenor: 6 Months
            Coupon: 16.57% p.a., paid Monthly
            Issuer: OCBC, KO 100% Daily Close Memory""";
    private static final String SHARED = """
            "structureType":"fcn","underlyingAssets":"FUTU US, GOOGL US","initialSpotReferencePrice":"142.30, 178.55",
            "strikeLevel":"80.00%","tenor":"6 Months","couponRate":"16.57% p.a.","currency":"USD","issuer":"OCBC",
            "couponFrequency":"Monthly","koBarrier":"100%","koType":"Daily Close Memory\"""";
    private static final ModelExtractor.Tokens NONE = new ModelExtractor.Tokens(0, 0, 0, 0);
    private final JsonMapper json = JsonMapper.builder().findAndAddModules().build();
    private final ModelExtractor extractor = new ModelExtractor(json, region -> { throw new AssertionError("no calls"); });

    @Test void syncAndBatchRequestsSendTheSubjectAndBodyAndCheckValuesAgainstBoth() {
        var client = mock(BedrockRuntimeClient.class);
        var async = mock(BedrockRuntimeAsyncClient.class);
        var response = ConverseResponse.builder().stopReason("end_turn")
                .output(ConverseOutput.builder().message(Message.builder().role(ConversationRole.ASSISTANT)
                        .content(ContentBlock.fromText("[{\"couponRate\":\"99%\"}]")).build()).build()).build();
        when(client.converse(any(ConverseRequest.class))).thenReturn(response);
        when(async.converse(any(ConverseRequest.class))).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(response));
        var tested = new ModelExtractor(json, region -> client);
        String body = "Coupon: 12%";
        var sync = tested.extract("ap-southeast-1", "test-model", "Extract the coupon.", "Contract.", Reasoning.DEFAULT, "Coupon: 99%", body);
        var batch = tested.extractAsync(async, "test-model", "Extract the coupon.", "Contract.", Reasoning.DEFAULT, "Coupon: 99%", body).join();
        var requests = ArgumentCaptor.forClass(ConverseRequest.class);
        verify(client).converse(requests.capture());
        verify(async).converse(requests.capture());
        assertThat(requests.getAllValues()).allSatisfy(request -> {
            assertThat(request.messages()).hasSize(1);
            assertThat(request.messages().getFirst().content()).hasSize(1);
            assertThat(request.messages().getFirst().content().getFirst().text())
                    .isEqualTo("<subject>\nCoupon: 99%\n</subject>\n<email_body>\n" + body + "\n</email_body>");
            // The prompt, then the contract given, as one system block.
            assertThat(request.system().getFirst().text()).isEqualTo("Extract the coupon.\n\nContract.");
        });
        // The model saw the subject, so a value copied from it is not flagged as missing from the email.
        assertThat(java.util.List.of(sync, batch)).allSatisfy(result ->
                assertThat(result.warnings()).noneSatisfy(warning -> assertThat(warning).contains("word for word")));
    }

    @Test
    void cachesThePromptAndContractButNotTheEmail() {
        var client = mock(BedrockRuntimeClient.class);
        when(client.converse(any(ConverseRequest.class))).thenReturn(ConverseResponse.builder().stopReason("end_turn")
                .output(ConverseOutput.builder().message(Message.builder().role(ConversationRole.ASSISTANT)
                        .content(ContentBlock.fromText("[]")).build()).build())
                .usage(TokenUsage.builder().inputTokens(700).outputTokens(5).cacheReadInputTokens(1100)
                        .cacheWriteInputTokens(0).totalTokens(1805).build()).build());

        var tested = new ModelExtractor(json, region -> client);
        var result = tested.extract("ap-southeast-1", "model", "Prompt", tested.builtInContract(), Reasoning.DEFAULT, "Order", EMAIL);

        var request = ArgumentCaptor.forClass(ConverseRequest.class);
        verify(client).converse(request.capture());
        // What the screens show is read back from the request object that was sent.
        assertThat(tested.sentRequest("model", "Prompt", tested.builtInContract(), Reasoning.DEFAULT, "Order", EMAIL)).isEqualTo(ModelExtractor.sent(request.getValue()));
        assertThat(ModelExtractor.sent(request.getValue()).system().get(1).text()).isNull();
        assertThat(request.getValue().system()).hasSize(2);
        assertThat(request.getValue().system().getFirst().text()).startsWith("Prompt").contains("Output contract");
        assertThat(request.getValue().system().get(1).cachePoint().type()).isEqualTo(CachePointType.DEFAULT);
        assertThat(request.getValue().messages().getFirst().content().getFirst().text()).contains("Lim Wei Jie");
        assertThat(result.tokens()).isEqualTo(new ModelExtractor.Tokens(700, 5, 1100, 0));
    }

    @Test
    void sendsThinkingAndEffortOnlyWhenChosen() {
        var client = mock(BedrockRuntimeClient.class);
        when(client.converse(any(ConverseRequest.class))).thenReturn(ConverseResponse.builder().stopReason("end_turn")
                .output(ConverseOutput.builder().message(Message.builder().role(ConversationRole.ASSISTANT)
                        .content(ContentBlock.fromText("[]")).build()).build()).build());
        var tested = new ModelExtractor(json, region -> client);

        tested.extract("ap-southeast-1", "model", "Prompt", "Contract", Reasoning.of(" Disabled ", "low"), "Order", EMAIL);
        var request = ArgumentCaptor.forClass(ConverseRequest.class);
        verify(client).converse(request.capture());
        // Anthropic's own request fields, passed through Converse and shown on the page as sent.
        assertThat(ModelExtractor.sent(request.getValue()).additionalModelRequestFields()).isEqualTo(Map.of(
                "thinking", Map.of("type", "disabled"), "output_config", Map.of("effort", "low")));
        assertThat(tested.sentRequest("model", "P", "C", Reasoning.of(null, "max"), "S", "B")
                .additionalModelRequestFields()).isEqualTo(Map.of("output_config", Map.of("effort", "max")));
        // Left to the model: nothing extra is sent, so other models are not sent fields they reject.
        assertThat(tested.sentRequest("model", "P", "C", Reasoning.of(" ", null), "S", "B")
                .additionalModelRequestFields()).isNull();
        assertThatThrownBy(() -> Reasoning.of("enabled", null)).isInstanceOf(ApiException.class)
                .hasMessageContaining("thinking");
        assertThatThrownBy(() -> Reasoning.of(null, "extreme")).isInstanceOf(ApiException.class)
                .hasMessageContaining("effort");
    }

    @Test
    void anEmptyArrayMeansTheEmailIsNotAnOrder() {
        var result = extractor.interpret("[]", EMAIL, new ModelExtractor.Tokens(900, 3, 0, 0));

        assertThat(result.clients()).isEmpty();
        assertThat(result.warnings()).isEmpty();
        assertThat(result.tokens().input()).isEqualTo(900);
        assertThat(extractor.builtInContract()).contains("reply with an empty array []");
    }

    @Test
    @SuppressWarnings("unchecked")
    void theContractIsAnArrayOfObjectsShapedByTheirProduct() {
        Map<String, Object> schema = ModelFields.schema();
        // An empty array is allowed: it is the answer for an email that is not an order.
        assertThat(schema).containsEntry("type", "array").doesNotContainKey("minItems");
        // Each product's own closed shape is ProductCatalogTest's.
        assertThat((Map<String, Object>) schema.get("items")).containsKey("oneOf");
        assertThat(extractor.builtInContract()).contains("untrusted data").contains("<email_body>").contains("one object per client")
                .contains("also for a single client: [{...}]")
                .contains("exactly the keys of its product's shape").contains("Never include another product's keys")
                .contains("\"type\":\"array\"").contains("\"oneOf\"").contains("\"additionalProperties\":false")
                .contains("\"const\":\"ACCU\"").doesNotContain("exactly these keys");
    }

    @Test
    void mapsEachClientInTheReplysOrder() {
        var result = extractor.interpret("[{" + SHARED + """
                ,"sharesOrNotional":"USD 150,000","clientId":"1000123"},
                {""" + SHARED + """
                ,"sharesOrNotional":"USD 50,000","clientId":"1000456"}]""", EMAIL, new ModelExtractor.Tokens(100, 50, 0, 0));

        assertThat(result.clients()).hasSize(2);
        assertThat(result.clients().get(0).values()).containsEntry("structureType", "FCN")
                .containsEntry("clientId", "1000123").hasSize(ModelFields.FIELDS.size());
        assertThat(result.clients().get(1).values()).containsEntry("clientId", "1000456")
                .containsEntry("sharesOrNotional", "USD 50,000").containsEntry("tenor", "6 Months");
        assertThat(result.clients()).allSatisfy(client -> assertThat(client.missing()).isEmpty());
        assertThat(result.warnings()).isEmpty();
        assertThat(result.tokens().input()).isEqualTo(100);
    }

    @Test
    void flagsNullBlankAndAbsentFieldsAsMissing() {
        var result = extractor.interpret("""
                [{"structureType":"FCN","underlyingAssets":null,"sharesOrNotional":"  ","initialSpotReferencePrice":null,
                 "strikeLevel":"80.00%","tenor":"6 Months","couponRate":"16.57% p.a.","currency":"USD",
                 "issuer":"OCBC","couponFrequency":"Monthly","koBarrier":"100%","koType":"Daily Close Memory"}]""",
                EMAIL, NONE);

        var client = result.clients().getFirst();
        // In the product's own field order.
        assertThat(client.missing()).containsExactly("sharesOrNotional", "initialSpotReferencePrice",
                "underlyingAssets", "clientId");
        assertThat(client.values()).containsKey("clientId").containsEntry("clientId", null);
        // One client: warnings read without a client number.
        assertThat(result.warnings()).singleElement().asString().startsWith("Client ID:").contains("\"clientId\" key");
    }

    @Test
    void namesTheClientInWarningsWhenThereAreSeveral() {
        var result = extractor.interpret("[{" + SHARED + """
                ,"sharesOrNotional":"USD 150,000","clientId":"1000123"},
                {""" + SHARED + """
                ,"sharesOrNotional":"USD 50,000","clientId":"9999999"}]""", EMAIL, NONE);

        assertThat(result.warnings()).singleElement().asString()
                .startsWith("Client 2 - Client ID:").contains("9999999").contains("word for word");
    }

    @Test
    void dropsKeysOutsideTheSchemaAndFlagsUnexpectedValues() {
        var result = extractor.interpret("""
                ```json
                [{"structureType":"Autocall","underlyingAssets":"TSLA US","sharesOrNotional":150000,
                 "initialSpotReferencePrice":null,"strikeLevel":null,"tenor":null,"couponRate":null,
                 "clientId":null,"reofferPrice":"99.5%"}]
                ```""", EMAIL, NONE);

        assertThat(result.clients().getFirst().values()).doesNotContainKey("reofferPrice")
                .containsEntry("structureType", "Autocall").containsEntry("sharesOrNotional", "150000");
        assertThat(result.warnings()).anySatisfy(w -> assertThat(w).contains("not one of [FCN, SDFCN, SDAC, ACCU, DECU, BEN, ELN, PUT, CALL, TWINWIN, PHOENIX, "
                        + "DIGITAL, DRAN]"))
                .anySatisfy(w -> assertThat(w).contains("TSLA US").contains("word for word"))
                .anySatisfy(w -> assertThat(w).contains("expected text or null"))
                .anySatisfy(w -> assertThat(w).contains("\"reofferPrice\""));
    }

    @Test
    void readsALoneClientObjectAsAnArrayOfOne() {
        var result = extractor.interpret("{" + SHARED + ",\"sharesOrNotional\":\"USD 150,000\",\"clientId\":\"1000123\"}\n\n\n",
                EMAIL, NONE);

        assertThat(result.clients()).singleElement().satisfies(client -> {
            assertThat(client.values()).containsEntry("structureType", "FCN").containsEntry("clientId", "1000123");
            assertThat(client.missing()).isEmpty();
        });
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void readsATabOrLineBreakTheModelLeftUnescapedInAValue() {
        var result = extractor.interpret("[{\"underlyingAssets\":\"FUTU US,\tGOOGL US\",\"tenor\":\"6\nMonths\"}]", EMAIL, NONE);

        assertThat(result.clients().getFirst().values()).containsEntry("underlyingAssets", "FUTU US,\tGOOGL US")
                .containsEntry("tenor", "6\nMonths");
        // Whitespace is normalised for the word-for-word check, so these are not flagged as invented.
        assertThat(result.warnings()).noneSatisfy(warning -> assertThat(warning).contains("word for word"));
    }

    @Test
    void refusesAReplyThatIsNotAnArrayOfObjects() {
        assertThatThrownBy(() -> extractor.interpret("Here are the details: Structure Type FCN", EMAIL, NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("not valid JSON: Unrecognized token 'Here'")
                .hasMessageContaining("at line 1, column 1");
        // Text after the array is refused, and the message says where it starts.
        assertThatThrownBy(() -> extractor.interpret("[]\n\nNote: KI type was blank.", EMAIL, NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("'Note'").hasMessageContaining("at line 3, column 1");
        assertThatThrownBy(() -> extractor.interpret("[]\n[]", EMAIL, NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("Trailing token").hasMessageNotContaining("bound as");
        assertThatThrownBy(() -> extractor.interpret("\"FCN\"", EMAIL, NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("was a string, not a JSON array of objects")
                .satisfies(error -> assertThat(((ApiException) error).details()).containsExactly("\"FCN\""));
        assertThatThrownBy(() -> extractor.interpret("[{\"clientId\":\"1000123\"}, 2]", EMAIL, NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("an array holding a number");
        // Other near misses are refused: the screens show only the contract's objects.
        assertThatThrownBy(() -> extractor.interpret("{\"clients\":[{\"clientId\":\"1000123\"}]}", EMAIL, NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("an object with keys [clients]");
        assertThatThrownBy(() -> extractor.interpret("[[{\"clientId\":\"1000123\"}]]", EMAIL, NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("an array holding an array");
        assertThatThrownBy(() -> extractor.interpret("  \n", EMAIL, NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("without any reply text");
    }

    @Test
    void judgesEachClientOnItsOwnProductsFields() {
        String email = """
                Accu order, client 1000123: 2 shares per day, spot ref 172.30
                Issuer GS, GOOG UW, USD, 12M, 250 days, bi-weekly, strike 80%, KO 103% daily close, settle after KO,
                guarantee 4W, leverage 2
                Put option, client 1000456: sell 100 contracts on ORCL UN, spot ref 210.10, issuer JPM, USD,
                expiry 12 Mar 2027, strike 92%, client price 11.14%""";
        var result = extractor.interpret("""
                [{"structureType":"ACCU","sharesOrNotional":"2","initialSpotReferencePrice":"172.30",
                  "issuer":"GS","underlyingAssets":"GOOG UW","currency":"USD","tenor":"12M",
                  "numberOfDays":"250","settlementFrequency":"bi-weekly","strikeLevel":"80%",
                  "koBarrier":"103%","koType":"daily close","koSettlement":"after KO",
                  "guaranteePeriod":"4W","leverageFactor":"2","clientId":"1000123"},
                 {"structureType":"PUT","sharesOrNotional":"100 contracts","initialSpotReferencePrice":"210.10",
                  "issuer":"JPM","side":null,"underlyingAssets":"ORCL UN","currency":"USD",
                  "expiryDate":"12 Mar 2027","strikeLevel":"92%","settlementType":null,
                  "clientPrice":"11.14%","clientId":"1000456"}]""", email, NONE);

        // An accumulator has no coupon, and a put no tenor: neither is missing, nor warned about.
        assertThat(result.clients().get(0).missing()).isEmpty();
        assertThat(result.clients().get(1).missing()).containsExactly("side", "settlementType");
        assertThat(result.warnings()).noneSatisfy(w -> assertThat(w).contains("couponRate"));
        assertThat(result.warnings()).noneSatisfy(w -> assertThat(w).contains("tenor"));
        assertThat(result.clients().get(1).values()).containsEntry("couponRate", null)
                .containsKeys(ModelFields.FIELDS.stream().map(ModelFields.Field::key).toArray(String[]::new));
    }

    @Test
    void anotherProductsKeyIsDroppedWithAWarning() {
        String email = """
                Put option, client 1000456: sell 100 contracts on ORCL UN, spot ref 210.10, issuer JPM, USD,
                expiry 12 Mar 2027, strike 92%, physical, client price 11.14%, coupon 10%""";
        var result = extractor.interpret("""
                [{"structureType":"PUT","sharesOrNotional":"100 contracts","initialSpotReferencePrice":"210.10",
                  "issuer":"JPM","side":"sell","underlyingAssets":"ORCL UN","currency":"USD","expiryDate":"12 Mar 2027",
                  "strikeLevel":"92%","settlementType":"physical","clientPrice":"11.14%","couponRate":"10%",
                  "clientId":"1000456"}]""", email, NONE);

        var client = result.clients().getFirst();
        assertThat(client.values()).containsEntry("couponRate", null).containsEntry("clientPrice", "11.14%");
        assertThat(client.missing()).isEmpty();
        assertThat(result.warnings()).singleElement().asString()
                .contains("\"couponRate\"").contains("not a field of PUT");
    }

    @Test
    void readsAStoredDqCodeAsADecumulator() {
        var result = extractor.interpret("[{\"structureType\":\"dq\",\"clientId\":\"1000123\"}]", EMAIL, NONE);

        assertThat(result.clients().getFirst().values()).containsEntry("structureType", "DECU");
        assertThat(result.clients().getFirst().missing()).contains("leverageFactor").doesNotContain("couponRate");
    }

    @Test
    void anUnknownProductIsMissingItsProductAndWarned() {
        var result = extractor.interpret("[{\"structureType\":\"CLN\",\"clientId\":\"1000123\"}]", EMAIL, NONE);

        assertThat(result.clients().getFirst().missing()).containsExactly("structureType");
        assertThat(result.warnings()).anySatisfy(w -> assertThat(w).contains("\"CLN\" is not one of [FCN, SDFCN"));
    }
}
