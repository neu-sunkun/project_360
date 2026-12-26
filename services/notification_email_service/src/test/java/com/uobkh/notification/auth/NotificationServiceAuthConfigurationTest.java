package com.uobkh.notification.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationServiceAuthConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withUserConfiguration(NotificationServiceJwt.class, NotificationServiceAuthFilter.class);

    @Test
    void offIsTheDefaultAndPassesTheRequestThrough() {
        context.run(started -> {
            var filter = started.getBean(NotificationServiceAuthFilter.class);
            var request = new MockHttpServletRequest("GET", "/api/v1/templates");
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertThat(chain.getRequest()).isSameAs(request);
            assertThat(response.getStatus()).isEqualTo(200);
        });
    }

    @Test
    void jwtStartsWithValidTlsConfiguration() {
        tlsContext().run(started -> assertThat(started.getBean(NotificationServiceJwt.class).enabled()).isTrue());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "notification.service-auth.mode=invalid",
            "notification.service-auth.issuer=",
            "notification.service-auth.issuer=invalid issuer",
            "notification.service-auth.jwks-url=",
            "notification.service-auth.jwks-url=https://gateway.example.test",
            "notification.service-auth.jwks-url=http://gateway.example.test/api/service-auth/jwks.json",
            "notification.service-auth.transport=",
            "notification.service-auth.transport=invalid"
    })
    void failsStartupWithMissingOrInvalidSettings(String setting) {
        tlsContext().withPropertyValues(setting).run(started -> assertThat(started).hasFailed());
    }

    @Test
    void devHttpRequiresTheConfiguredDevNamespaceAndExactOrigin() {
        var http = context.withPropertyValues(
                "notification.service-auth.mode=jwt",
                "notification.service-auth.issuer=notification-test-issuer",
                "notification.service-auth.transport=insecure-http-test",
                "notification.service-auth.jwks-url=http://gateway.example.test:4000/api/service-auth/jwks.json",
                "SERVICE_AUTH_HTTP_TEST_NAMESPACE=dev",
                "SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS=http://gateway.example.test:4000");
        http.run(started -> assertThat(started.getBean(NotificationServiceJwt.class).enabled()).isTrue());
        http.withPropertyValues("SERVICE_AUTH_HTTP_TEST_NAMESPACE=prod")
                .run(started -> assertThat(started).hasFailed());
        http.withPropertyValues("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS=http://gateway.example.test:4001")
                .run(started -> assertThat(started).hasFailed());
    }

    private ApplicationContextRunner tlsContext() {
        return context.withPropertyValues(
                "notification.service-auth.mode=jwt",
                "notification.service-auth.issuer=notification-test-issuer",
                "notification.service-auth.jwks-url=https://gateway.example.test/api/service-auth/jwks.json",
                "notification.service-auth.transport=tls");
    }
}
