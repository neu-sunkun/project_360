package com.uobkh.pif.extraction;

import com.uobkh.pif.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.bedrockruntime.model.BedrockRuntimeException;

import javax.net.ssl.SSLException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;

/** Only fixed descriptions and safe AWS metadata leave this boundary; raw provider errors may contain input. */
public final class BedrockErrors {
    private static final Logger log = LoggerFactory.getLogger(BedrockErrors.class);
    private static final Set<String> AWS_CODES = Set.of("AccessDeniedException", "ValidationException", "ResourceNotFoundException",
            "ThrottlingException", "ServiceQuotaExceededException", "ModelNotReadyException", "ModelTimeoutException",
            "ModelErrorException", "InternalServerException", "ServiceUnavailableException", "UnrecognizedClientException",
            "InvalidSignatureException", "ExpiredTokenException", "UnauthorizedException");

    private BedrockErrors() { }

    public static ApiException translate(Exception exception, String region, String model) {
        var details = new ArrayList<String>();
        details.add("region=" + region);
        details.add("model=" + model);
        String code = "BEDROCK_CLIENT_ERROR";
        String message = "The Bedrock client failed before a usable response was received.";
        HttpStatus status = HttpStatus.BAD_GATEWAY;
        if (exception instanceof BedrockRuntimeException aws) {
            String awsCode = aws.awsErrorDetails() == null ? "" : aws.awsErrorDetails().errorCode();
            if (!AWS_CODES.contains(awsCode == null ? "" : awsCode)) awsCode = "UnknownAwsError";
            details.add("awsErrorCode=" + awsCode);
            details.add("awsStatus=" + aws.statusCode());
            String requestId = aws.requestId();
            if (requestId != null && requestId.matches("[A-Za-z0-9-]{1,128}")) details.add("awsRequestId=" + requestId);
            String reason = safeClassificationText(aws);
            if (reason.contains("credential should be scoped") || reason.contains("invalid region")) {
                code = "BEDROCK_REGION_MISMATCH";
                message = "AWS rejected the credential signing region. Check the SDK region and selected AWS profile or workload role.";
            } else if (aws.statusCode() == 401 || Set.of("UnrecognizedClientException", "InvalidSignatureException", "ExpiredTokenException", "UnauthorizedException").contains(awsCode)) {
                code = "BEDROCK_AUTHENTICATION_FAILED";
                message = "Bedrock rejected the AWS credentials. Refresh the selected AWS profile or workload role session, and restart the app if its environment changed.";
            } else if (aws.statusCode() == 403 && reason.contains("explicit deny") && reason.contains("service control policy")) {
                code = "BEDROCK_ORGANIZATION_POLICY_DENIED";
                message = "An AWS Organizations service control policy explicitly denies this inference request. Ask your AWS administrator to review the policy for this model and its routing regions.";
            } else if (aws.statusCode() == 403 && reason.contains("aws-marketplace:")
                    && (reason.contains("subscription") || reason.contains("subscribe"))) {
                code = "BEDROCK_MODEL_ACCESS_NOT_ENABLED";
                message = "AWS could not enable this model's Marketplace subscription. Ask an AWS administrator to complete model activation for this account, then retry.";
            } else if (aws.statusCode() == 403) {
                code = "BEDROCK_ACCESS_DENIED";
                message = "AWS denied access. Check model access and bedrock:InvokeModel permissions for the selected AWS profile or workload role.";
            } else if (reason.contains("inference profile")) {
                code = "BEDROCK_INFERENCE_PROFILE_REQUIRED";
                message = "AWS requires an approved inference profile for this model. Configure PIF_BEDROCK_MODEL with its ID; no cross-region profile was selected automatically.";
            } else if (aws.statusCode() == 404 || reason.contains("model identifier is invalid")) {
                code = "BEDROCK_MODEL_NOT_FOUND";
                message = "The configured model is not available to this account in this region. Check PIF_BEDROCK_MODEL and PIF_BEDROCK_REGION.";
            } else if ("ThrottlingException".equals(awsCode) || "ServiceQuotaExceededException".equals(awsCode) || aws.statusCode() == 429) {
                code = "BEDROCK_THROTTLED";
                message = "Bedrock throttled the request or an account quota was exceeded. Retry with backoff or check the model quota.";
                status = HttpStatus.SERVICE_UNAVAILABLE;
            } else if ("ModelTimeoutException".equals(awsCode) || aws.statusCode() == 408) {
                code = "BEDROCK_TIMEOUT"; message = "Bedrock timed out while processing the email."; status = HttpStatus.GATEWAY_TIMEOUT;
            } else if (aws.statusCode() == 400) {
                code = "BEDROCK_REQUEST_REJECTED";
                message = "Bedrock rejected the request parameters. Check the configured model's inference API compatibility.";
                for (String parameter : Set.of("thinking", "max_tokens", "anthropic_version", "temperature", "messages", "system")) {
                    if (reason.contains(parameter)) details.add("mentionedParameter=" + parameter);
                }
            } else {
                code = "BEDROCK_SERVICE_ERROR"; message = "AWS Bedrock returned a service error. Retry later or investigate using the AWS request ID.";
            }
        } else if (exception instanceof ApiCallTimeoutException || exception instanceof ApiCallAttemptTimeoutException
                || hasCause(exception, SocketTimeoutException.class)) {
            code = "BEDROCK_TIMEOUT"; message = "The request to Bedrock timed out."; status = HttpStatus.GATEWAY_TIMEOUT;
        } else if (hasCause(exception, SSLException.class)) {
            code = "BEDROCK_TLS_ERROR"; message = "The server could not validate the TLS connection to Bedrock. Check the JVM truststore and corporate HTTPS proxy.";
        } else if (hasCause(exception, UnknownHostException.class) || hasCause(exception, ConnectException.class)) {
            code = "BEDROCK_CONNECTION_FAILED"; message = "The server could not connect to Bedrock. Check DNS, HTTPS egress and proxy configuration.";
        } else if (exception instanceof SdkClientException && (safeClassificationText(exception).contains("unable to load credentials")
                || safeClassificationText(exception).contains("unable to load aws credentials")
                || safeClassificationText(exception).contains("unable to load token"))) {
            code = "BEDROCK_CREDENTIALS_MISSING";
            message = "No usable AWS SDK credentials are available to this server. Log in to the AWS_PROFILE selected for local development, or configure the workload IAM role.";
        }
        // Never log the exception, message, request headers, email or model response.
        log.warn("Bedrock extraction failed: code={} metadata={}", code, details);
        return new ApiException(status, code, message, details);
    }

    private static String safeClassificationText(Exception exception) {
        return exception.getMessage() == null ? "" : exception.getMessage().toLowerCase(Locale.ROOT);
    }

    private static boolean hasCause(Throwable exception, Class<? extends Throwable> type) {
        for (int depth = 0; exception != null && depth < 12; depth++, exception = exception.getCause()) {
            if (type.isInstance(exception)) return true;
        }
        return false;
    }
}
