package com.uobkh.pif.extraction;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.bedrockruntime.model.BedrockRuntimeException;

import javax.net.ssl.SSLHandshakeException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class BedrockErrorsTest {
    @Test void organizationPolicyDenyIsDistinctAndDoesNotExposePolicyDetails() {
        var translated = BedrockErrors.translate(aws(403, "AccessDeniedException",
                "Not authorized to perform bedrock:InvokeModel with an explicit deny in a service control policy: private-policy"),
                "ap-southeast-1", "global.openai.gpt-5.6-sol");
        assertThat(translated.code()).isEqualTo("BEDROCK_ORGANIZATION_POLICY_DENIED");
        assertThat(translated.getMessage()).contains("service control policy", "AWS administrator");
        assertThat(translated.getMessage() + translated.details()).doesNotContain("private-policy");
    }

    @Test void accessFailureIncludesAwsMetadataWithoutRawProviderText() {
        var translated = BedrockErrors.translate(aws(403, "AccessDeniedException", "private-api-key / private-email"), "ap-southeast-1", "test-model");
        assertThat(translated.code()).isEqualTo("BEDROCK_ACCESS_DENIED");
        assertThat(translated.details()).contains("awsErrorCode=AccessDeniedException", "awsStatus=403",
                "awsRequestId=11111111-2222-3333-4444-555555555555", "region=ap-southeast-1", "model=test-model");
        assertThat(translated.getMessage() + translated.details()).doesNotContain("private-api-key", "private-email");
    }

    @Test void modelActivationFailureIsDistinctFromInvocationPermissions() {
        var translated = BedrockErrors.translate(aws(403, "AccessDeniedException",
                "Model access is denied: not authorized to perform required AWS Marketplace actions "
                        + "(aws-marketplace:ViewSubscriptions, aws-marketplace:Subscribe). "
                        + "Marketplace subscription cannot be completed. private-provider-data"), "ap-southeast-1", "test-model");
        assertThat(translated.code()).isEqualTo("BEDROCK_MODEL_ACCESS_NOT_ENABLED");
        assertThat(translated.getMessage()).contains("AWS administrator", "model activation")
                .doesNotContain("private-provider-data");
        assertThat(translated.details().toString()).doesNotContain("private-provider-data");
    }

    @Test void expiredCredentialsAndWrongRegionAreDistinct() {
        assertThat(BedrockErrors.translate(aws(401, "ExpiredTokenException", "private-api-key"), "ap-southeast-1", "test-model").code())
                .isEqualTo("BEDROCK_AUTHENTICATION_FAILED");
        assertThat(BedrockErrors.translate(aws(403, "AccessDeniedException", "Credential should be scoped to a valid region"), "ap-southeast-1", "test-model").code())
                .isEqualTo("BEDROCK_REGION_MISMATCH");
    }

    @Test void inferenceProfileRequirementDoesNotAutomaticallyChangeRegion() {
        var translated = BedrockErrors.translate(aws(400, "ValidationException", "Use the ID or ARN of an inference profile"), "ap-southeast-1", "test-model");
        assertThat(translated.code()).isEqualTo("BEDROCK_INFERENCE_PROFILE_REQUIRED");
        assertThat(translated.getMessage()).contains("no cross-region profile was selected automatically");
    }

    @Test void missingCredentialsHaveAnActionableMessageWithoutProviderDetails() {
        var translated = BedrockErrors.translate(SdkClientException.create("Unable to load credentials from private provider details"), "ap-southeast-1", "test-model");
        assertThat(translated.code()).isEqualTo("BEDROCK_CREDENTIALS_MISSING");
        assertThat(translated.getMessage()).contains("AWS_PROFILE", "IAM role").doesNotContain("private provider details");
    }

    @Test void connectivityAndTimeoutFailuresStaySeparate() {
        assertThat(BedrockErrors.translate(SdkClientException.create("private", new SSLHandshakeException("private")), "ap-southeast-1", "test-model").code())
                .isEqualTo("BEDROCK_TLS_ERROR");
        assertThat(BedrockErrors.translate(SdkClientException.create("private", new ConnectException("private")), "ap-southeast-1", "test-model").code())
                .isEqualTo("BEDROCK_CONNECTION_FAILED");
        assertThat(BedrockErrors.translate(SdkClientException.create("private", new SocketTimeoutException("private")), "ap-southeast-1", "test-model").status())
                .isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
    }

    @Test void requestRejectionAndThrottleReturnUsefulCodes() {
        var rejected = BedrockErrors.translate(aws(400, "ValidationException", "thinking is unsupported; private-email"), "ap-southeast-1", "test-model");
        assertThat(rejected.code()).isEqualTo("BEDROCK_REQUEST_REJECTED");
        assertThat(rejected.details()).contains("mentionedParameter=thinking").doesNotContain("private-email");
        assertThat(BedrockErrors.translate(aws(429, "ThrottlingException", "private-email"), "ap-southeast-1", "test-model").status())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    private BedrockRuntimeException aws(int status, String code, String message) {
        var builder = BedrockRuntimeException.builder();
        builder.statusCode(status);
        builder.requestId("11111111-2222-3333-4444-555555555555");
        builder.message(message);
        builder.awsErrorDetails(AwsErrorDetails.builder().errorCode(code).errorMessage(message).build());
        return (BedrockRuntimeException) builder.build();
    }
}
