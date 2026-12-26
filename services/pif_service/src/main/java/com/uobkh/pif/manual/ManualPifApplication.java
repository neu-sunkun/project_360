package com.uobkh.pif.manual;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.directory.LocalClientContacts;
import com.uobkh.pif.directory.LocalDirectory;
import com.uobkh.pif.common.GlobalExceptionHandler;
import com.uobkh.pif.extraction.BedrockProperties;
import com.uobkh.pif.extraction.ExtractionController;
import com.uobkh.pif.order.OrderEditor;
import com.uobkh.pif.order.OrderValidation;
import com.uobkh.pif.register.LocalRegister;
import com.uobkh.pif.register.Register;
import com.uobkh.pif.sending.EmailPlanner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ResourceLoader;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;

/** Separate, stateless local test entry point. The production application never enables it by default. */
public final class ManualPifApplication {
    private ManualPifApplication() { }

    public static void main(String[] args) {
        // Native Java launch also needs the Windows socket fix previously supplied by the PowerShell launcher.
        Path buildDirectory = Path.of("target").toAbsolutePath();
        if (System.getProperty("os.name", "").startsWith("Windows")
                && System.getProperty("jdk.net.unixdomain.tmpdir") == null && Files.isDirectory(buildDirectory)) {
            System.setProperty("jdk.net.unixdomain.tmpdir", buildDirectory.toString());
        }
        SpringApplication app = new SpringApplication(ManualConfiguration.class);
        app.setDefaultProperties(Map.of("spring.config.name", "manual-pif", "pif.manual.enabled", "true", "server.address", "127.0.0.1",
                "server.port", "8086", "springdoc.api-docs.enabled", "false",
                "springdoc.swagger-ui.enabled", "false", "spring.main.banner-mode", "off"));
        app.run(args);
    }

    // Imported only by this entry point; deliberately not a component-scanned configuration.
    @ConditionalOnProperty(name = "pif.manual.enabled", havingValue = "true")
    @EnableAutoConfiguration(excludeName = {
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
            "org.springframework.boot.amqp.autoconfigure.RabbitAutoConfiguration"})
    @EnableConfigurationProperties({PifProperties.class, BedrockProperties.class})
    @Import({ManualController.class, ExtractionController.class, GlobalExceptionHandler.class})
    public static class ManualConfiguration {
        @Bean
        ManualRequestFilter manualRequestFilter() { return new ManualRequestFilter(); }

        @Bean
        ManualFlow manualFlow(PifProperties properties, ResourceLoader resources, JsonMapper json,
                              Environment environment, BedrockProperties bedrock) throws IOException {
            String address = environment.getProperty("server.address", "");
            if (!address.equals("127.0.0.1") && !address.equals("::1")) {
                throw new IllegalStateException("The manual test runner must bind to a loopback address");
            }
            Register register = new LocalRegister(properties, resources, json);
            OrderEditor editor = new OrderEditor(register, new LocalDirectory(register), new LocalClientContacts(register));
            return new ManualFlow(register, editor, new OrderValidation(properties),
                    new EmailPlanner(properties), resources, json, Clock.systemUTC(), bedrock,
                    properties.register().localFile(), properties.validation().mandatoryFields());
        }
    }
}
