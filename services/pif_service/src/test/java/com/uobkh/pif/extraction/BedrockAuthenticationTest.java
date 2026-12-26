package com.uobkh.pif.extraction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.*;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.Message;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Exercises the SDK signer with synthetic session credentials and a transport that never contacts AWS. */
class BedrockAuthenticationTest {
    @Test
    @ResourceLock("aws.bearerTokenBedrock")
    void signsWithAwsSessionCredentialsEvenWhenAStaleBearerTokenExists() throws Exception {
        String previous = System.getProperty("aws.bearerTokenBedrock");
        System.setProperty("aws.bearerTokenBedrock", "synthetic-stale-token");
        var request = new AtomicReference<HttpExecuteRequest>();
        var transport = mock(SdkHttpClient.class);
        var exchange = mock(ExecutableHttpRequest.class);
        when(transport.prepareRequest(any())).thenAnswer(call -> { request.set(call.getArgument(0)); return exchange; });
        when(exchange.call()).thenReturn(HttpExecuteResponse.builder()
                .response(SdkHttpResponse.builder().statusCode(200).putHeader("Content-Type", "application/json").build())
                .responseBody(AbortableInputStream.create(new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8)))).build());
        var credentials = AwsSessionCredentials.create("synthetic-access-key", "synthetic-secret-key", "synthetic-session-token");
        try (var client = BedrockOrderExtractor.clientBuilder("ap-southeast-1").httpClient(transport)
                .credentialsProvider(StaticCredentialsProvider.create(credentials)).build()) {
            client.converse(ConverseRequest.builder().modelId("global.openai.gpt-5.6-sol")
                    .messages(Message.builder().role(ConversationRole.USER).content(ContentBlock.fromText("Synthetic email")).build())
                    .build());
            assertThat(request.get().httpRequest().encodedPath()).endsWith("/converse");
            assertThat(request.get().httpRequest().firstMatchingHeader("Authorization").orElseThrow())
                    .startsWith("AWS4-HMAC-SHA256 ").contains("ap-southeast-1/bedrock/aws4_request").doesNotContain("synthetic-stale-token");
            assertThat(request.get().httpRequest().firstMatchingHeader("X-Amz-Security-Token")).contains("synthetic-session-token");
            verify(exchange).call();
        } finally {
            if (previous == null) System.clearProperty("aws.bearerTokenBedrock"); else System.setProperty("aws.bearerTokenBedrock", previous);
        }
    }
}
