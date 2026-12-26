package com.uobkh.workflowplatform.common.api;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebConfigurationTest {
    private static final String FIRST = "https://first.example.test";
    private static final String SECOND = "https://[2001:db8::1]:8443";
    private static final String LOCAL = "http://localhost:5173";
    private static final String API = "/api/cors-test";

    @Test
    void allowsOnlyTheConfiguredOrigin() {
        context(Map.of("CORS_ORIGIN", FIRST)).run(application -> {
            var mvc = MockMvcBuilders.webAppContextSetup(application).build();
            preflight(mvc, FIRST).andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FIRST))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET,POST,PUT,DELETE,OPTIONS"))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "X-Test-Header"));
            mvc.perform(get(API).header(HttpHeaders.ORIGIN, FIRST))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FIRST));
            expectRejected(mvc, SECOND);
            mvc.perform(get(API).header(HttpHeaders.ORIGIN, SECOND))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/outside").header(HttpHeaders.ORIGIN, FIRST))
                    .andExpect(status().isOk())
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        });
    }

    @Test
    void trimsOriginsAndIgnoresEmptyEntries() {
        context(Map.of("CORS_ORIGIN", "  " + FIRST + " , , " + SECOND + " , ")).run(application -> {
            var mvc = MockMvcBuilders.webAppContextSetup(application).build();
            for (String origin : new String[]{FIRST, SECOND}) {
                preflight(mvc, origin).andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin));
            }
            expectRejected(mvc, LOCAL);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "https://*.example.com", "null", "example.com", "https://example.com/path",
            "https://example.com/", "ftp://example.com", "https://user@example.com", "https://example.com?query",
            "https://example.com#fragment", "https://example.com:", "https://example.com:65536",
            "https://<uat-workbench-host>"})
    void invalidOriginPreventsStartup(String origin) {
        context(Map.of("CORS_ORIGIN", FIRST + ", " + origin)).run(application ->
                assertThat(application.getStartupFailure())
                        .hasRootCauseInstanceOf(IllegalArgumentException.class)
                        .hasStackTraceContaining("CORS_ORIGIN entries must use http://host[:port] or https://host[:port]"));
    }

    @Test
    void rejectsCrossOriginRequestsWhenUnsetOutsideLocal() {
        context(Map.of()).run(application -> {
            var mvc = MockMvcBuilders.webAppContextSetup(application).build();
            expectRejected(mvc, LOCAL);
            mvc.perform(get(API).header(HttpHeaders.ORIGIN, FIRST))
                    .andExpect(status().isForbidden());
            mvc.perform(get(API)).andExpect(status().isOk());
        });
    }

    @Test
    void allowsLocalhostByDefaultInLocalProfile() {
        context(Map.of("SPRING_PROFILES_ACTIVE", "local")).run(application -> {
            var mvc = MockMvcBuilders.webAppContextSetup(application).build();
            preflight(mvc, LOCAL).andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, LOCAL));
            expectRejected(mvc, FIRST);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", " , , "})
    void emptyOriginListDisablesTheLocalDefault(String origins) {
        context(Map.of("SPRING_PROFILES_ACTIVE", "local", "CORS_ORIGIN", origins)).run(application ->
                expectRejected(MockMvcBuilders.webAppContextSetup(application).build(), LOCAL));
    }

    @Test
    void configuredOriginReplacesTheLocalDefault() {
        context(Map.of("SPRING_PROFILES_ACTIVE", "local", "CORS_ORIGIN", FIRST)).run(application -> {
            var mvc = MockMvcBuilders.webAppContextSetup(application).build();
            preflight(mvc, FIRST).andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FIRST));
            expectRejected(mvc, LOCAL);
        });
    }

    private static WebApplicationContextRunner context(Map<String, Object> environment) {
        return new WebApplicationContextRunner()
                .withInitializer(application -> {
                    String sourceName = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
                    application.getEnvironment().getPropertySources().replace(sourceName,
                            new SystemEnvironmentPropertySource(sourceName, environment));
                })
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(MvcConfiguration.class, WebConfiguration.class, TestController.class);
    }

    private static ResultActions preflight(MockMvc mvc, String origin) throws Exception {
        return mvc.perform(options(API)
                .header(HttpHeaders.ORIGIN, origin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "X-Test-Header"));
    }

    private static void expectRejected(MockMvc mvc, String origin) throws Exception {
        preflight(mvc, origin).andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    static class MvcConfiguration {
    }

    @RestController
    @TestComponent
    static class TestController {
        @GetMapping({API, "/outside"})
        String getEndpoint() {
            return "ok";
        }
    }
}
