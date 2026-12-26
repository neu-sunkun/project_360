package com.uobkh.pif.manual;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class ManualHttpTest {
    @Test void standaloneServerNeedsNoDatabaseOrBrokerAndRejectsInvalidInputs() throws Exception {
        var app = new SpringApplication(ManualPifApplication.ManualConfiguration.class);
        app.setDefaultProperties(Map.of("spring.config.name", "manual-pif", "pif.manual.enabled", "true",
                "server.address", "127.0.0.1", "server.port", "0", "spring.main.banner-mode", "off"));
        try (var context = app.run(); var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            assertThat(context.getBeanNamesForType(javax.sql.DataSource.class)).isEmpty();
            assertThat(context.getBeanNamesForType(org.springframework.amqp.rabbit.core.RabbitTemplate.class)).isEmpty();
            String base = "http://127.0.0.1:" + context.getEnvironment().getProperty("local.server.port");
            var page = http.send(HttpRequest.newBuilder(URI.create(base + "/")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(page.statusCode()).isEqualTo(200);
            assertThat(page.body()).contains("Test workbench", "CAPTURE ONLY");
            assertThat(page.headers().firstValue("Cache-Control")).contains("no-store");
            var json = context.getBean(JsonMapper.class);
            var disabled = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/extractions"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"body\":\"Synthetic email\"}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(disabled.statusCode()).isEqualTo(503);
            assertThat(json.readTree(disabled.body()).path("code").asString()).isEqualTo("BEDROCK_EXTRACTION_DISABLED");
            var config = json.readTree(http.send(HttpRequest.newBuilder(URI.create(base + "/manual/api/config")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            var payload = Map.of("sender", "marcus.tan@example.com", "subject", "Synthetic order",
                    "body", config.path("sample").asString(), "provider", "RULE_BASED");
            var extracted = post(http, base, "extract", json.writeValueAsString(payload));
            var blockedManual = post(http, base, "extract", json.writeValueAsString(Map.of("sender", "marcus.tan@example.com",
                    "subject", "Synthetic", "body", "Synthetic email", "provider", "BEDROCK")));
            assertThat(blockedManual.statusCode()).isEqualTo(503);
            assertThat(json.readTree(blockedManual.body()).path("code").asString()).isEqualTo("BEDROCK_EXTRACTION_DISABLED");
            assertThat(extracted.statusCode()).isEqualTo(200);
            var view = json.readTree(extracted.body());
            var preview = post(http, base, "preview", json.writeValueAsString(Map.of("draft", view.path("draft"))));
            assertThat(preview.statusCode()).isEqualTo(200);
            var data = json.readTree(preview.body());
            var captured = post(http, base, "capture", json.writeValueAsString(Map.of("draft", data.path("view").path("draft"),
                    "previewHash", data.path("previewHash").asString(), "warningsReviewed", true)));
            assertThat(captured.statusCode()).isEqualTo(200);
            assertThat(json.readTree(captured.body()).path("view").path("draft").path("stage").asString()).isEqualTo("CAPTURED");
            assertThat(post(http, base, "extract", "{}").statusCode()).isEqualTo(400);
            assertThat(post(http, base, "return", json.writeValueAsString(Map.of("draft", view.path("draft"), "note", " "))).statusCode()).isEqualTo(400);
            assertThat(post(http, base, "extract", "{" ).statusCode()).isEqualTo(400);
        }
    }

    @Test void manualConfigurationIsDisabledUnlessExplicitlyEnabled() {
        new ApplicationContextRunner().withUserConfiguration(ManualPifApplication.ManualConfiguration.class)
                .run(context -> assertThat(context).doesNotHaveBean(ManualFlow.class).doesNotHaveBean(ManualController.class));
    }

    @Test void refusesToBindBeyondLoopback() {
        new ApplicationContextRunner().withUserConfiguration(ManualPifApplication.ManualConfiguration.class)
                .withPropertyValues("pif.manual.enabled=true", "server.address=0.0.0.0")
                .run(context -> assertThat(context).hasFailed());
    }

    private HttpResponse<String> post(HttpClient http, String base, String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + "/manual/api/" + path)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
