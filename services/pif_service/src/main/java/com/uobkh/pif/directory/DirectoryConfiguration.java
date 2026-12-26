package com.uobkh.pif.directory;

import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.register.Register;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

/** Chooses the {@link Directory}: the local register fixture, or mastersearch_service with a service JWT. */
@Configuration
@EnableConfigurationProperties({DirectoryConfiguration.Settings.class, ServiceTokens.Settings.class})
class DirectoryConfiguration {
    enum Provider { LOCAL, MASTERSEARCH }

    @ConfigurationProperties("pif.directory")
    record Settings(
            @DefaultValue("LOCAL") Provider provider,
            @DefaultValue("http://localhost:8090") String mastersearchUrl,
            @DefaultValue("mastersearch") String audience,
            @DefaultValue("pif.directory.service") String scope,
            @DefaultValue("3s") Duration connectTimeout,
            @DefaultValue("10s") Duration readTimeout
    ) { }

    @Bean
    Directory directory(Settings settings, Register register, ServiceTokens tokens, JsonMapper json) {
        return settings.provider() == Provider.MASTERSEARCH
                ? new MastersearchDirectory(settings, tokens, json)
                : new LocalDirectory(register);
    }
}
