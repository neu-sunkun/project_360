package com.uobkh.workflowplatform.common.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {
    @Test void unwrapsOnlyControlledApplicationErrorsAndKeepsTheTrace() {
        var request = new MockHttpServletRequest();
        request.setAttribute("traceId", "trace-1");
        var response = new GlobalExceptionHandler().handleUnexpected(
                new RuntimeException("secret engine text", new ApiException(HttpStatus.BAD_REQUEST,
                        "DECISION_NO_MATCH", "No decision rule matched. Check input mappings.")), request);
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().code()).isEqualTo("DECISION_NO_MATCH");
        assertThat(response.getBody().message()).contains("Check input mappings").doesNotContain("secret");
        assertThat(response.getBody().traceId()).isEqualTo("trace-1");
    }

    @Test void keepsUnknownExceptionDetailsOutOfTheApiResponse() {
        var response = new GlobalExceptionHandler().handleUnexpected(
                new IllegalStateException("secret-value private payload"), new MockHttpServletRequest());
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().code()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.getBody().message()).isEqualTo("An unexpected error occurred");
        assertThat(response.getBody().details()).isEmpty();
    }
}
