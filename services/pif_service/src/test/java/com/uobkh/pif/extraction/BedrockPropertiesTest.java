package com.uobkh.pif.extraction;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BedrockPropertiesTest {
    @Test
    void defaultsToPifsApplicationInferenceProfileInSingapore() {
        BedrockProperties properties = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("pif.bedrock", Bindable.of(BedrockProperties.class));

        assertThat(properties.model()).isEqualTo(
                "arn:aws:bedrock:ap-southeast-1:542795122026:application-inference-profile/rempxvjv11ck");
        assertThat(properties.region()).isEqualTo("ap-southeast-1");
        assertThat(properties.enabled()).isFalse();
    }

    @Test
    void refusesAnInferenceProfileArnFromAnotherRegion() {
        assertThatThrownBy(() -> new BedrockProperties("us-east-1", BedrockProperties.DEFAULT_MODEL, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ap-southeast-1").hasMessageContaining("us-east-1");
        assertThatThrownBy(() -> new BedrockProperties("ap-southeast-1", "arn:aws:bedrock:broken", true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsPlainModelIds() {
        assertThat(new BedrockProperties("ap-southeast-1", "global.openai.gpt-5.6-sol", true).model())
                .isEqualTo("global.openai.gpt-5.6-sol");
    }
}
