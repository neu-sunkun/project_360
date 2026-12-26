package com.uobkh.workflowplatform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;

/** Supplies the Gateway origin and case service key fixture for SpringBootTest contexts. */
public class TestCaseKeyInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private static final String PROPERTY = "execution-recovery.case-key-file";
    private static volatile Path keyFile;

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        var env = context.getEnvironment();
        env.getPropertySources().addLast(new MapPropertySource("testGatewayDefaults",
                Map.of("WORKBENCH_RBAC_URL", "http://localhost:1")));
        if ("jwt".equalsIgnoreCase(env.getProperty("SERVICE_AUTH_MODE", "shared-key").trim())) {
            return;
        }
        if (!env.getProperty(PROPERTY, "").isBlank()) {
            return;
        }
        MutablePropertySources sources = env.getPropertySources();
        String anchor = null;
        for (PropertySource<?> source : sources) {
            if (source.getName().contains("application.yml")) {
                anchor = source.getName();
                break;
            }
        }
        var fallback = new MapPropertySource("testCaseKeyDefaults", Map.of(PROPERTY, ensureKeyFile().toString()));
        if (anchor != null) {
            sources.addBefore(anchor, fallback);
        } else {
            sources.addLast(fallback);
        }
    }

    private static synchronized Path ensureKeyFile() {
        if (keyFile != null && Files.isRegularFile(keyFile)) return keyFile;
        try {
            Path created = Files.createTempFile("workflow-test-case-service-", ".key");
            Files.writeString(created, "test-only-synthetic-case-service-key-0001");
            created.toFile().deleteOnExit();
            keyFile = created;
            return created;
        } catch (IOException failure) {
            throw new IllegalStateException("Could not create test case key fixture", failure);
        }
    }
}
