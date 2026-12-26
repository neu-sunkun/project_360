package com.uobkh.workflowplatform.access;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkbenchRbacStartupTest {
    private static final String INVALID_URL = "WORKBENCH_RBAC_URL must be an absolute HTTP or HTTPS URL with a host and no user info";
    @ParameterizedTest
    @ValueSource(strings = {"default", "local"})
    void rejectsMissingGatewayUrl(String profile) {
        startup(profile, Map.of()).run(context -> assertThat(context.getStartupFailure())
                .hasRootCauseMessage(INVALID_URL));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "local"})
    void rejectsWhitespaceGatewayUrl(String profile) {
        startup(profile, Map.of("WORKBENCH_RBAC_URL", "   ", "WORKBENCH_RBAC_ENABLED", "false"))
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage(INVALID_URL));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "local"})
    void createsRbacWithoutLegacyFlag(String profile) {
        startup(profile, Map.of("WORKBENCH_RBAC_URL", "http://localhost:4000"))
                .run(context -> assertThat(context).hasSingleBean(WorkbenchRbac.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "local"})
    void callsGatewayWithLegacyFlagOff(String profile, @TempDir Path directory) throws Exception {
        var keyFile = Files.writeString(directory.resolve("gateway.key"), "fixture-only-gateway-service-key-000");
        var gateway = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        gateway.createContext("/api/rbac/internal/workflow", exchange -> {
            byte[] body = """
                    {"actor":"fixture-actor","roles":["reviewer"],"groups":[]}
                    """.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        gateway.start();
        try {
            startup(profile, Map.of("WORKBENCH_RBAC_URL", "http://127.0.0.1:" + gateway.getAddress().getPort(),
                            "WORKBENCH_RBAC_ENABLED", "false"))
                    .withPropertyValues("workbench-rbac.enabled=false", "execution-recovery.gateway-key-file=" + keyFile)
                    .run(context -> assertThat(context.getBean(WorkbenchRbac.class).context("fixture-actor").roles())
                            .containsExactly("reviewer"));
        } finally {
            gateway.stop(0);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"gateway.example.test", "ftp://gateway.example.test", "https:///missing-host",
            "https://fixture-user:fixture-password@gateway.example.test", "https://invalid host"})
    void rejectsInvalidGatewayUrlWithoutLoggingItsValue(String url) {
        startup("local", Map.of("WORKBENCH_RBAC_URL", url))
                .run(context -> {
                    var failure = context.getStartupFailure();
                    assertThat(failure).hasRootCauseMessage(INVALID_URL);
                    for (var cause = failure; cause != null; cause = cause.getCause()) {
                        assertThat(cause.getMessage()).doesNotContain(url);
                    }
                });
    }

    @Test
    void scannedRbacFailsStartupEvenWhenLazyInitializationIsEnabled() {
        var environment = new StandardEnvironment();
        replaceSystemEnvironment(environment, Map.of());
        var app = new SpringApplication(ScanConfiguration.class);
        app.setEnvironment(environment);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setInitializers(List.of());
        assertThatThrownBy(() -> {
            try (var context = app.run("--spring.main.lazy-initialization=true", "--spring.profiles.active=local")) {
                assertThat(context.isActive()).isTrue();
            }
        }).hasRootCauseMessage(INVALID_URL);
    }

    @Configuration(proxyBeanMethods = false)
    @ComponentScan(basePackageClasses = WorkbenchRbac.class,
            excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = ".*\\.(?!WorkbenchRbac$)[^.]+$"))
    static class ScanConfiguration {}

    private static void replaceSystemEnvironment(org.springframework.core.env.ConfigurableEnvironment environment,
            Map<String, Object> variables) {
        String source = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        environment.getPropertySources().replace(source, new SystemEnvironmentPropertySource(source, variables));
    }

    private ApplicationContextRunner startup(String profile, Map<String, Object> variables) {
        return new ApplicationContextRunner()
                .withInitializer(context -> {
                    var environment = context.getEnvironment();
                    replaceSystemEnvironment(environment, variables);
                    environment.setActiveProfiles(profile);
                    new ConfigDataApplicationContextInitializer().initialize(context);
                })
                .withUserConfiguration(WorkbenchRbac.class);
    }
}
