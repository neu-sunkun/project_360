package com.uobkh.caseapi.configuration;

import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.common.GlobalExceptionHandler;
import com.uobkh.caseapi.configuration.ConfigurationAuthoringAccess.Actor;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConfigurationAuthoringAccessTest {
    private static final String ORIGIN = "https://gateway.example";
    private static final String ACTOR = "entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222";

    @Test
    void forwardsOnlyOriginalUserAndSessionAndRequiresMatchingDomainAndSession() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var access = new ConfigurationAuthoringAccess(ORIGIN, null, builder.build());
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer fixture-user");
        request.addHeader("X-Session-Id", "active-session");
        request.addHeader("X-Actor", "spoofed-actor");
        request.addHeader("X-User-Roles", "case-configuration-publisher,superadmin");
        server.expect(requestTo(ORIGIN + "/api/rbac/authoring-access"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer fixture-user"))
                .andExpect(header("X-Session-Id", "active-session"))
                .andExpect(headerDoesNotExist("X-Actor"))
                .andExpect(headerDoesNotExist("X-User-Roles"))
                .andExpect(content().json("{\"domain\":\"CASE_CONFIGURATION\"}"))
                .andRespond(withSuccess(response("CASE_CONFIGURATION", "active-session"), MediaType.APPLICATION_JSON));
        assertThat(access.current(request)).isEqualTo(new Actor(ACTOR, true, false));
        server.verify();
        for (String response : new String[] {
                response("EMAIL_TEMPLATE", "active-session"), response("CASE_CONFIGURATION", "other-session")
        }) {
            server.reset();
            server.expect(requestTo(ORIGIN + "/api/rbac/authoring-access"))
                    .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
            assertThatThrownBy(() -> access.current(request)).isInstanceOf(ApiException.class)
                    .hasMessageContaining("permission is required");
            server.verify();
        }
    }

    @Test
    void legacyMutationRoutesRejectEvenAnAuthenticatedEditor() throws Exception {
        var configuration = mock(ConfigurationService.class);
        var access = mock(ConfigurationAuthoringAccess.class);
        when(access.current(any())).thenReturn(new Actor(ACTOR, true, true));
        var mvc = MockMvcBuilders.standaloneSetup(new ConfigurationController(configuration, mock(WorkflowServiceClient.class), access))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(post("/api/v1/request-types").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"CASE","name":"Case","workflowDefinitionKey":"main","prefix":"CA","effectiveFrom":"2099-01-01"}
                        """))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFIGURATION_PUBLICATION_SELECTION_REQUIRED"));
        mvc.perform(post("/api/v1/request-types/1/numbering-schemes").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"prefix":"CA","effectiveFrom":"2099-01-01"}
                        """))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/v1/request-types/1/workflow-route").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"workflowDefinitionKey":"main","changeReason":"Test"}
                        """))
                .andExpect(status().isConflict());
        verifyNoInteractions(configuration);
    }

    private static String response(String domain, String session) {
        return """
                {"domain":"%s","actor":"%s","editor":true,"publisher":false,"sessionId":"%s"}
                """.formatted(domain, ACTOR, session);
    }
}
