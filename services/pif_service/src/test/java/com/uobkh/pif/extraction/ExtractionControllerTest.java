package com.uobkh.pif.extraction;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ExtractionControllerTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private MockMvc mvc;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new ExtractionController(json,
                new BedrockProperties("ap-southeast-1", "global.openai.gpt-5.6-sol", true)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void bodyOnlyRequestCallsBedrockAndReturnsStructuredExtraction() throws Exception {
        try (var constructed = mockConstruction(BedrockOrderExtractor.class,
                (extractor, context) -> when(extractor.extract("", "Coupon: 12%" )).thenReturn(result()))) {
            mvc.perform(post("/api/v1/extractions").contentType("application/json").content("{\"body\":\"Coupon: 12%\"}"))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.provider").value("BEDROCK"))
                    .andExpect(jsonPath("$.model").value("global.openai.gpt-5.6-sol"))
                    .andExpect(jsonPath("$.region").value("ap-southeast-1"))
                    .andExpect(jsonPath("$.extraction.fields.coupon.value").value("12%"))
                    .andExpect(jsonPath("$.evidence.coupon").value("Coupon: 12%"))
                    .andExpect(jsonPath("$.usage.inputTokens").value(100));
            assertThat(constructed.constructed()).hasSize(1);
            verify(constructed.constructed().getFirst()).extract("", "Coupon: 12%");
        }
    }

    @Test void optionalSubjectUsesServerCredentialsAndIgnoresLegacyApiKeyHeaders() throws Exception {
        try (var constructed = mockConstruction(BedrockOrderExtractor.class, (extractor, context) -> {
            assertThat(context.arguments()).hasSize(2);
            when(extractor.extract("Test order", "Coupon: 12%")).thenReturn(result());
        })) {
            String response = mvc.perform(post("/api/v1/extractions").contentType("application/json")
                            .header("X-Bedrock-Api-Key", "synthetic-request-token")
                            .content("{\"subject\":\"Test order\",\"body\":\"Coupon: 12%\"}"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            verify(constructed.constructed().getFirst()).extract("Test order", "Coupon: 12%");
            assertThat(response).doesNotContain("synthetic-request-token");
        }
    }

    @Test void invalidRequestsNeverCallBedrock() throws Exception {
        try (var constructed = mockConstruction(BedrockOrderExtractor.class)) {
            for (String body : List.of("{}", "{\"body\":\" \"}", "{", json.writeValueAsString(Map.of("body", "x".repeat(100001))),
                    json.writeValueAsString(Map.of("subject", "x".repeat(1001), "body", "Synthetic")))) {
                mvc.perform(post("/api/v1/extractions").contentType("application/json").content(body)).andExpect(status().isBadRequest());
            }
            assertThat(constructed.constructed()).isEmpty();
        }
    }

    @Test void bedrockFailureIsReturnedAs502WithoutOfflineFallback() throws Exception {
        try (var constructed = mockConstruction(BedrockOrderExtractor.class, (extractor, context) ->
                when(extractor.extract("", "Synthetic")).thenThrow(new ApiException(HttpStatus.BAD_GATEWAY,
                        "BEDROCK_ACCESS_DENIED", "AWS denied access.", List.of("awsErrorCode=AccessDeniedException", "awsStatus=403"))))) {
            mvc.perform(post("/api/v1/extractions").contentType("application/json").content("{\"body\":\"Synthetic\"}"))
                    .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("BEDROCK_ACCESS_DENIED"))
                    .andExpect(jsonPath("$.details[0]").value("awsErrorCode=AccessDeniedException"));
            verify(constructed.constructed().getFirst()).extract("", "Synthetic");
        }
    }

    private BedrockOrderExtractor.Result result() {
        var extraction = new OrderExtractor.Extraction(Map.of("coupon", new OrderExtractor.ExtractedField("12%",
                OrderExtractor.Source.PASTED_QUOTE)), List.of(), List.of(), List.of(), null);
        return new BedrockOrderExtractor.Result(extraction, List.of(), Map.of("coupon", "Coupon: 12%"), List.of(), 100, 30);
    }
}
