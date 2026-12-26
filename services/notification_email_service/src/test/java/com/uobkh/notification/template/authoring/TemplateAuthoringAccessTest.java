package com.uobkh.notification.template.authoring;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.notification.common.ApiException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.uobkh.notification.common.GlobalExceptionHandler;
import com.uobkh.notification.template.TemplateController;
import com.uobkh.notification.template.TemplateDraftService;
import com.uobkh.notification.template.TemplateService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TemplateAuthoringAccessTest {
    private static final String ACTOR = "entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222";
    private static final String SESSION = "33333333-3333-3333-3333-333333333333";

    @Test
    void sendsOriginalCredentialsAndRejectsWrongDomainSessionAndMissingRoles() throws Exception {
        HttpServer gateway = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> received = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>(response("EMAIL_TEMPLATE", SESSION, true));
        gateway.createContext("/api/rbac/authoring-access", exchange -> {
            try (exchange) {
                received.set(exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("Authorization") + " "
                        + exchange.getRequestHeaders().getFirst("X-Session-Id") + " "
                        + exchange.getRequestHeaders().getFirst("X-Actor") + " "
                        + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] payload = body.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, payload.length);
                exchange.getResponseBody().write(payload);
            }
        });
        gateway.start();
        try {
            String origin = "http://127.0.0.1:" + gateway.getAddress().getPort();
            var access = new TemplateAuthoringAccess(origin, development(origin, "dev"));
            var request = new MockHttpServletRequest();
            request.addHeader("Authorization", "Bearer synthetic-user-token");
            request.addHeader("X-Session-Id", SESSION);
            request.addHeader("X-Actor", "spoofed-publisher");
            request.addHeader("X-User-Roles", "email-template-publisher");
            assertThat(access.current(request)).isEqualTo(new TemplateAuthoringAccess.Actor(ACTOR, true, false));
            assertThat(received.get()).isEqualTo("POST Bearer synthetic-user-token " + SESSION + " null {\"domain\":\"EMAIL_TEMPLATE\"}");

            body.set(response("CASE_CONFIGURATION", SESSION, true));
            denied(() -> access.current(request));
            body.set(response("EMAIL_TEMPLATE", "wrong-session", true));
            denied(() -> access.current(request));
            body.set(response("EMAIL_TEMPLATE", SESSION, false));
            denied(() -> access.current(request));
        } finally { gateway.stop(0); }
    }

    @Test
    void acceptsHttpsAndOnlyExplicitDevelopmentHttpOrigins() {
        var defaults = new MockEnvironment();
        assertThat(new TemplateAuthoringAccess("https://gateway.example/", defaults).target().toString())
                .isEqualTo("https://gateway.example/api/rbac/authoring-access");
        String http = "http://gateway.example:4000";
        assertThat(new TemplateAuthoringAccess(http, development(http, "dev")).target().toString())
                .isEqualTo(http + "/api/rbac/authoring-access");
        assertUnavailable(http, defaults);
        assertUnavailable(http, development(http, "prod"));
        assertUnavailable(http, development("http://another.example:4000", "dev"));
        assertUnavailable(http, development(http + ",", "dev"));
        for (String unsafe : new String[]{"", "https://user@gateway.example", "https://gateway.example?x=1",
                "https://gateway.example#fragment", "https://gateway.example/base"}) assertUnavailable(unsafe, defaults);
    }

    @Test
    void authenticatedLegacyCommandsCannotBypassSubmission() throws Exception {
        var access = mock(TemplateAuthoringAccess.class);
        when(access.current(any())).thenReturn(new TemplateAuthoringAccess.Actor(ACTOR, true, true));
        var published = mock(TemplateService.class);
        var shared = mock(TemplateDraftService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new TemplateController(published, shared, access))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(put("/api/v1/templates/test.example/draft").contentType("application/json")
                .content("{\"lockVersion\":0,\"subject\":\"Subject\",\"textBody\":\"Body\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TEMPLATE_AUTHORING_REQUIRED"));
        mvc.perform(post("/api/v1/templates/test.example/draft/publish").contentType("application/json")
                .content("{\"lockVersion\":1}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/templates/test.example/versions").contentType("application/json")
                .content("{\"subject\":\"Subject\",\"textBody\":\"Body\"}"))
                .andExpect(status().isConflict());
        verifyNoInteractions(published, shared);
    }

    private static MockEnvironment development(String origin, String namespace) {
        return new MockEnvironment().withProperty("SERVICE_AUTH_TRANSPORT", "insecure-http-test")
                .withProperty("SERVICE_AUTH_HTTP_TEST_NAMESPACE", namespace)
                .withProperty("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS", origin);
    }

    private static String response(String domain, String session, boolean editor) {
        return "{\"domain\":\"" + domain + "\",\"sessionId\":\"" + session + "\",\"actor\":\"" + ACTOR
                + "\",\"editor\":" + editor + ",\"publisher\":false}";
    }

    private static void assertUnavailable(String origin, MockEnvironment environment) {
        assertThatThrownBy(() -> new TemplateAuthoringAccess(origin, environment).target())
                .isInstanceOfSatisfying(ApiException.class, failure -> assertThat(failure.status().value()).isEqualTo(503));
    }

    private static void denied(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ApiException.class,
                failure -> assertThat(failure.status().value()).isEqualTo(403));
    }
}
