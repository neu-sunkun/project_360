package com.uobkh.caseapi.access;

import com.uobkh.caseapi.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Objects;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Who may call the private service routes under /api/v1/internal/cases. With service JWTs (SERVICE_AUTH_MODE=jwt) the
 * gateway-minted token must carry the route's scope for the configured service ({@code sub}) and, when configured, the
 * Kubernetes workload it was exchanged for; there is no user and no X-Actor. In shared-key mode (local runs) each
 * route needs its own key file, sent as X-Case-Service-Key; a route without a configured key is unavailable.
 */
@Component
public class InternalServiceTrust {
    public static final String CASE_CREATE_SCOPE = "case.create.service";
    public static final String WORKFLOW_STATUS_SCOPE = "case.status.service";
    public static final String KEY_HEADER = "X-Case-Service-Key";

    private final ServiceJwt serviceJwt;
    private final Set<String> createGrants;
    private final String serviceKeyFile;
    private final String workflowService;
    private final String workflowKeyFile;

    public InternalServiceTrust(ServiceJwt serviceJwt,
                                @Value("${case-api.service-grants:}") String createGrants,
                                @Value("${case-api.service-key-file:}") String serviceKeyFile,
                                @Value("${case-api.workflow-status.service-subject:workflow-service}") String workflowService,
                                @Value("${execution-recovery.case-key-file:}") String workflowKeyFile) {
        this.serviceJwt = serviceJwt;
        this.createGrants = Arrays.stream(createGrants.split(","))
                .map(String::trim).filter(value -> !value.isBlank()).collect(Collectors.toUnmodifiableSet());
        this.serviceKeyFile = serviceKeyFile.trim();
        this.workflowService = workflowService.trim();
        this.workflowKeyFile = workflowKeyFile.trim();
    }

    /** A verified service may create only explicitly configured request types. */
    public String requireCaseCreate(HttpServletRequest request, String requestTypeCode) {
        String service = requireServiceSubject(request, CASE_CREATE_SCOPE, serviceKeyFile);
        if (!createGrants.contains(service + "=" + requestTypeCode.strip())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SERVICE_OPERATION_NOT_GRANTED",
                    "The calling service is not authorized for this request type");
        }
        return "service:" + service;
    }

    /** Workflow Service reporting a case status from an UPDATE_CASE_STATUS step. */
    public String requireWorkflowStatus(HttpServletRequest request) {
        require(request, WORKFLOW_STATUS_SCOPE, workflowService, "", workflowKeyFile);
        return workflowService;
    }

    public void requireWorkflowParticipants(HttpServletRequest request) {
        requireServiceRequest(request);
        try {
            if (!serviceJwt.enabled() || workflowService.isBlank()) throw new IllegalArgumentException();
            var claims = serviceJwt.verify(request.getHeader(ServiceJwt.HEADER), "case-api", WORKFLOW_STATUS_SCOPE, workflowService);
            String workload = claims.getStringClaim("workload");
            if (workload == null || !workload.matches("system:serviceaccount:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?:"
                    + java.util.regex.Pattern.quote(workflowService))) throw new IllegalArgumentException();
        } catch (Exception invalid) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SERVICE_CREDENTIAL_REQUIRED", "A Workflow Service workload JWT is required");
        }
    }

    static void requireServiceRequest(HttpServletRequest request) {
        for (String header : Set.of("X-Gateway-Service","X-Actor","Authorization","X-Session-Id","X-User-Roles")) {
            if (request.getHeader(header) != null)
                throw new ApiException(HttpStatus.FORBIDDEN,"SERVICE_CREDENTIAL_REQUIRED","A workload request is required");
        }
    }

    private String requireServiceSubject(HttpServletRequest request, String scope, String keyFile) {
        if (serviceJwt.enabled()) {
            try {
                // The subject is intentionally read only after signature/audience/scope validation.
                var claims = serviceJwt.verifyAnySubject(request.getHeader(ServiceJwt.HEADER), "case-api", scope);
                return claims.getSubject();
            } catch (Exception invalid) {
                throw new ApiException(HttpStatus.FORBIDDEN, "SERVICE_CREDENTIAL_REQUIRED",
                        "A valid service credential with " + scope + " is required");
            }
        }
        String supplied = request.getHeader(KEY_HEADER);
        String expected = read(keyFile);
        if (supplied == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SERVICE_CREDENTIAL_REQUIRED",
                    "A trusted service request is required");
        }
        if (createGrants.size() != 1) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "SERVICE_TRUST_NOT_CONFIGURED", "Shared-key mode requires one explicit service grant");
        return createGrants.iterator().next().split("=", 2)[0];
    }

    private void require(HttpServletRequest request, String scope, String service, String workload, String keyFile) {
        if (serviceJwt.enabled()) {
            try {
                var claims = serviceJwt.verify(request.getHeader(ServiceJwt.HEADER), "case-api", scope, service);
                if (!workload.isEmpty() && !workload.equals(claims.getStringClaim("workload"))) {
                    throw new IllegalArgumentException();
                }
                return;
            } catch (Exception invalid) {
                throw new ApiException(HttpStatus.FORBIDDEN, "SERVICE_CREDENTIAL_REQUIRED",
                        "A valid " + service + " credential with " + scope + " is required");
            }
        }
        String expected = read(keyFile);
        String supplied = request.getHeader(KEY_HEADER);
        if (supplied == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SERVICE_CREDENTIAL_REQUIRED",
                    "A trusted " + service + " request is required");
        }
    }

    private static String read(String file) {
        String key = "";
        try {
            if (!file.isEmpty()) key = Files.readString(Path.of(file), StandardCharsets.UTF_8).trim();
        } catch (java.io.IOException ignored) {
            // Treated as not configured below.
        }
        if (key.length() < 32) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_TRUST_NOT_CONFIGURED",
                "This internal route is not configured");
        return Objects.requireNonNull(key);
    }
}
