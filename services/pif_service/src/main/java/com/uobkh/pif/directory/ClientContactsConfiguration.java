package com.uobkh.pif.directory;

import com.uobkh.pif.common.FeatureSigner;
import com.uobkh.pif.register.Register;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

/**
 * Chooses the {@link ClientContacts}: the local register fixture, or client360_service called with a feature protocol v2
 * assertion ({@link FeatureSigner}).
 */
@Configuration
@EnableConfigurationProperties(ClientContactsConfiguration.Settings.class)
class ClientContactsConfiguration {
    enum Provider { LOCAL, CLIENT360 }

    @ConfigurationProperties("pif.client-contacts")
    record Settings(
            @DefaultValue("LOCAL") Provider provider,
            @DefaultValue("http://localhost:8091") String client360Url,
            @DefaultValue("3s") Duration connectTimeout,
            @DefaultValue("10s") Duration readTimeout
    ) { }

    @Bean
    ClientContacts clientContacts(Settings settings, Register register, FeatureSigner signer, JsonMapper json) {
        return settings.provider() == Provider.CLIENT360
                ? new Client360ClientContacts(settings, signer, json)
                : new LocalClientContacts(register);
    }
}
