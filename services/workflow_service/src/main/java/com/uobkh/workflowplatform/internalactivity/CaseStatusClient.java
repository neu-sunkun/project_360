package com.uobkh.workflowplatform.internalactivity;

import com.uobkh.workflowplatform.access.ServiceJwt;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * UPDATE_CASE_STATUS: reports the case status to Case API's private service route
 * {@code PATCH /api/v1/internal/cases/{id}/workflow-status} as Workflow Service itself, with no user session: a
 * minted service JWT (case-api, case.status.service) or, in shared-key mode, the Case service key. Case API checks the
 * process is the case's own and the transition is allowed.
 */
@Component
public class CaseStatusClient {
    static final String SERVICE_ROUTE = "/api/v1/internal/cases/{caseId}/workflow-status";
    public static final String SCOPE = "case.status.service";

    private final RestClient restClient;
    private final String baseUrl;
    @Value("${execution-recovery.case-key-file:}") private String caseKeyFile = "";
    @Autowired(required = false) private ServiceJwt serviceJwt;

    @Autowired
    public CaseStatusClient(@Value("${case-api.base-url}") String baseUrl) {
        this(baseUrl, RestClient.builder().baseUrl(baseUrl).requestFactory(factory()).build());
    }

    CaseStatusClient(String baseUrl, RestClient restClient) {
        this.baseUrl = baseUrl;
        this.restClient = restClient;
    }

    private static JdkClientHttpRequestFactory factory() {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        return factory;
    }

    @jakarta.annotation.PostConstruct void validateTransport() {
        if (jwt()) {
            serviceJwt.validatePeerTarget(URI.create(baseUrl));
        } else {
            try {
                caseKey();
            } catch (CaseStatusUnavailableException missing) {
                throw new IllegalStateException(
                        "Case service credential is required when service JWT mode is disabled: configure execution-recovery.case-key-file with a valid key (at least 32 characters)");
            }
        }
    }

    public void update(long caseId, String businessStatus, String currentStep, String processInstanceId,
                       String businessKey) {
        String workflowStatus = "COMPLETED".equals(businessStatus) ? "COMPLETED" : "RUNNING";
        var body = new StatusUpdate(businessStatus, workflowStatus, currentStep, processInstanceId, businessKey);
        RestClient.RequestBodySpec request;
        if (jwt()) {
            String authorization;
            try {
                serviceJwt.validatePeerTarget(URI.create(baseUrl));
                authorization = serviceJwt.authorization("case-api", SCOPE);
            } catch (RuntimeException unavailable) {
                throw new CaseStatusUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, "CASE_STATUS_CREDENTIAL_UNAVAILABLE",
                        "Case service trust unavailable for UPDATE_CASE_STATUS");
            }
            request = restClient.patch().uri(SERVICE_ROUTE, caseId)
                    .header(ServiceJwt.HEADER, authorization);
        } else {
            request = restClient.patch().uri(SERVICE_ROUTE, caseId).header("X-Case-Service-Key", caseKey());
        }
        try {
            request.contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException refused) {
            int status = refused.getStatusCode().value();
            if (status == 401 || status == 403) {
                throw new CaseStatusUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, "CASE_STATUS_CREDENTIAL_UNAVAILABLE",
                        "Case service trust rejected for UPDATE_CASE_STATUS");
            }
            throw refused;
        } catch (RestClientException unavailable) {
            throw new CaseStatusUnavailableException(HttpStatus.BAD_GATEWAY, "CASE_STATUS_UPDATE_UNAVAILABLE",
                    "Case API is unavailable for UPDATE_CASE_STATUS");
        }
    }

    private volatile boolean participantProtocolConfirmed;

    public boolean supportsParticipants() {
        if (!jwt()) return false;
        if (participantProtocolConfirmed) return true;
        try {
            serviceJwt.validatePeerTarget(URI.create(baseUrl));
            restClient.get().uri("/api/v1/internal/case-participant-protocol/v4")
                    .header(ServiceJwt.HEADER,serviceJwt.authorization("case-api",SCOPE))
                    .retrieve().toBodilessEntity();
            participantProtocolConfirmed = true;
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    public boolean recheckParticipantProtocol() {
        participantProtocolConfirmed = false;
        return supportsParticipants();
    }

    public void updateParticipants(long caseId, com.uobkh.workflowplatform.caseinteraction.CaseParticipantProjection.Snapshot snapshot) {
        serviceJwt.validatePeerTarget(URI.create(baseUrl));
        restClient.post().uri("/api/v1/internal/cases/{id}/participants/v4",caseId)
                .header(ServiceJwt.HEADER,serviceJwt.authorization("case-api",SCOPE))
                .contentType(MediaType.APPLICATION_JSON).body(snapshot).retrieve().toBodilessEntity();
    }

    private boolean jwt() {
        return serviceJwt != null && serviceJwt.enabled();
    }

    private String caseKey() {
        if (caseKeyFile == null || caseKeyFile.isBlank()) {
            throw new CaseStatusUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, "CASE_STATUS_CREDENTIAL_UNAVAILABLE",
                    "Case service trust unavailable for UPDATE_CASE_STATUS");
        }
        try {
            String key = Files.readString(Path.of(caseKeyFile)).trim();
            if (key.length() < 32) throw new IllegalStateException();
            return key;
        } catch (Exception failure) {
            throw new CaseStatusUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, "CASE_STATUS_CREDENTIAL_UNAVAILABLE",
                    "Case service trust unavailable for UPDATE_CASE_STATUS");
        }
    }

    /**
     * Non-ApiException runtime failure for UPDATE_CASE_STATUS so Flowable command contexts abort and roll back
     * instead of being caught and returned as a value by WorkflowTaskService.userCommand.
     */
    public static final class CaseStatusUnavailableException extends RuntimeException {
        private final HttpStatus status;
        private final String code;

        public CaseStatusUnavailableException(HttpStatus status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public HttpStatus getStatus() {
            return status;
        }

        public String getCode() {
            return code;
        }

        public static CaseStatusUnavailableException findCause(Throwable exception) {
            var visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable, Boolean>());
            for (Throwable cause = exception; cause != null && visited.add(cause); cause = cause.getCause()) {
                if (cause instanceof CaseStatusUnavailableException failure) return failure;
            }
            return null;
        }
    }

    record StatusUpdate(String businessStatus, String workflowStatus, String currentStep,
                        String workflowInstanceId, String businessKey) { }
}
