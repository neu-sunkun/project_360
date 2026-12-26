package com.uobkh.pif.workflow;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.config.PifProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The two synchronous calls this service makes to the workflow platform, both on a user action: create the case
 * for a new order (Case API starts the PIF workflow), and complete the Verify task with the verifier's decision.
 * Everything the workflow asks of this service arrives over RabbitMQ instead.
 */
@Component
public class WorkflowClients {
    public static final String APPLICATION_NAME = "PIF";
    static final String CASE_CREATE_SCOPE = "case.create.service";
    static final String TASK_COMPLETE_SCOPE = "workflow.task.complete.service";
    static final String SERVICE_KEY_HEADER = "X-Case-Service-Key";
    static final String WORKFLOW_SERVICE_KEY_HEADER = "X-Workflow-Service-Key";

    private static final String AUTHORIZATION_UNAVAILABLE = "Workflow Service could not authorize this action. Please try again.";

    private final RestClient caseApi;
    private final RestClient workflowService;
    private final PifProperties.Workflow settings;
    private final ServiceTokens tokens;
    private final String reviewKeyFile;
    @Value("${pif.workflow.case-service-key-file:}")
    private String caseKeyFile;

    public WorkflowClients(PifProperties properties, ServiceTokens tokens,
                           @Value("${pif.workflow.service-key-file:${pif.workflow.review-key-file:}}") String reviewKeyFile) {
        this.tokens = tokens;
        this.reviewKeyFile = reviewKeyFile.strip();
        this.settings = properties.workflow();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(settings.connectTimeout());
        factory.setReadTimeout(settings.readTimeout());
        this.caseApi = RestClient.builder().baseUrl(settings.caseApiUrl()).requestFactory(factory).build();
        // Use the JDK client's error body on 401, where HttpURLConnection can discard it in streaming mode.
        var taskFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(settings.connectTimeout()).version(HttpClient.Version.HTTP_1_1).build());
        taskFactory.setReadTimeout(settings.readTimeout());
        this.workflowService = RestClient.builder().baseUrl(settings.workflowServiceUrl()).requestFactory(taskFactory).build();
    }

    public StartedCase createCase(Map<String, Object> payload, String actor) {
        Object reference = payload.get("pifOrderId");
        if (reference == null) throw new IllegalArgumentException("A stable external reference is required");
        return createExternalCase(reference.toString(), settings.requestType(), payload,
                caseCredential());
    }

    public StartedCase createExternalCase(String externalReference, String requestType, Map<String, Object> payload,
                                          String serviceAuthorization) {
        ExternalResponse response = caseApi.post().uri("/api/v1/internal/cases")
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (tokens.enabled()) headers.set(com.uobkh.pif.common.ServiceTokens.HEADER, serviceAuthorization);
                    else headers.set(SERVICE_KEY_HEADER, serviceAuthorization);
                })
                .body(Map.of("requestTypeCode", requestType, "externalReference", externalReference,
                        "applicationName", APPLICATION_NAME, "payload", payload))
                .retrieve().body(ExternalResponse.class);
        if (response == null) throw new IllegalStateException("Case API returned no case");
        return new StartedCase(response.caseId(), response.caseNumber(), response.processInstanceId(), response.startError());
    }

    /**
     * Opens the case for a mailbox order through Case API's generic external route, with pif-service's service JWT
     * (no user is signed in at intake). The order id is the idempotency key: a repeat after a lost response returns
     * the same case.
     */
    public StartedCase createIntakeCase(java.util.UUID orderId, String trEmail, String trCode,
                                        Map<String, Object> payload, String serviceAuthorization) {
        return createExternalCase(orderId.toString(), settings.requestType(), payload, caseCredential());
    }

    /** What Workflow Service did with a decision. */
    public enum Recorded { COMPLETED, ALREADY_COMPLETED }

    /**
     * Records the reviewer's decision on the configured Verify task through Workflow Service's generic delegated task
     * operation (service JWT or its local shared key). Workflow completes only the waiting task of this order's
     * case workflow and acknowledges a repeat of a decision it already has. A refusal is an HTTP 4xx
     * ({@link org.springframework.web.client.HttpClientErrorException}).
     */
    /** Reads the waiting occurrence of the delegated task {@code taskKey} (verifyOrder, correctOrder, ...). */
    /**
     * The command id is derived from the task occurrence read here, so repeating a decision on the same occurrence is
     * the same command, while the same decision on a later occurrence (a send retried and timed out again) is new.
     */
    public WorkflowDecision prepareDecision(String taskKey, String processInstanceId, long caseId,
                                            Map<String, Object> variables, String actor) {
        return prepareDecision(taskKey, processInstanceId, caseId, variables, actor,
                occurrence(taskKey, processInstanceId, caseId));
    }

    /** The shared dev approval belongs to the assigned tester. Validate the actor before reserving the approval. */
    public WorkflowDecision prepareAssignedDecision(String taskKey, String processInstanceId, long caseId,
                                                     Map<String, Object> variables, String actor) {
        Occurrence occurrence = occurrence(taskKey, processInstanceId, caseId);
        if (actor == null || !actor.equals(occurrence.assignee())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_NOT_GRANTED",
                    "Only the assigned tester can approve this order");
        }
        return prepareDecision(taskKey, processInstanceId, caseId, variables, actor, occurrence);
    }

    private static WorkflowDecision prepareDecision(String taskKey, String processInstanceId, long caseId,
                                                     Map<String, Object> variables, String actor, Occurrence occurrence) {
        String commandId = UUID.nameUUIDFromBytes((processInstanceId + ":" + taskKey + ":" + occurrence.taskId() + ":"
                + occurrence.revision() + ":" + actor + ":" + new java.util.TreeMap<>(variables)).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return decision(commandId, taskKey, processInstanceId, caseId, occurrence, variables, actor);
    }

    public WorkflowDecision prepareDecision(String commandId, String taskKey, String processInstanceId, long caseId,
                                            Map<String, Object> variables, String actor) {
        return decision(commandId, taskKey, processInstanceId, caseId, occurrence(taskKey, processInstanceId, caseId),
                variables, actor);
    }

    /** Whether the delegated task {@code taskKey} is waiting in the case's workflow (Workflow Service answers 409 if not). */
    public boolean waiting(String taskKey, String processInstanceId, long caseId) {
        try {
            occurrence(taskKey, processInstanceId, caseId);
            return true;
        } catch (org.springframework.web.client.HttpClientErrorException.Conflict notWaiting) {
            return false;
        }
    }

    private Occurrence occurrence(String taskKey, String processInstanceId, long caseId) {
        Occurrence occurrence = workflowService.get().uri(uri -> uri.path("/api/v1/internal/task-operations/occurrence")
                .queryParam("processInstanceId", processInstanceId).queryParam("taskDefinitionKey", taskKey)
                .queryParam("caseReference", caseId).build()).headers(headers -> credential(headers, TASK_COMPLETE_SCOPE))
                .retrieve().body(Occurrence.class);
        if (occurrence == null) throw new IllegalStateException("Workflow Service returned no task occurrence");
        return occurrence;
    }

    private static WorkflowDecision decision(String commandId, String taskKey, String processInstanceId, long caseId,
                                             Occurrence occurrence, Map<String, Object> variables, String actor) {
        return new WorkflowDecision(commandId, processInstanceId, caseId, occurrence.taskId(), taskKey,
                occurrence.caseNumber(), occurrence.revision(), variables, actor);
    }

    public void authorize(WorkflowDecision decision, String userProof) {
        String proof = GatewayAuthentication.requireUserProof(userProof);
        try {
            var response = workflowService.post().uri("/api/v1/internal/task-operations/authorize")
                    .contentType(MediaType.APPLICATION_JSON).headers(headers -> {
                        credential(headers, TASK_COMPLETE_SCOPE);
                        headers.set(GatewayAuthentication.USER_PROOF, proof);
                    })
                    .body(commandBody(decision)).retrieve().toEntity(AuthorizedResponse.class);
            AuthorizedResponse authorization = response.getBody();
            if (response.getStatusCode() != HttpStatus.OK || authorization == null || !authorization.authorized()
                    || !decision.commandId().equals(authorization.commandId())
                    || decision.revision() != authorization.revision()) throw authorizationUnavailable();
        } catch (HttpClientErrorException refused) {
            ApiException unauthorized = WorkflowRefusals.unauthorized(refused, AUTHORIZATION_UNAVAILABLE);
            if (unauthorized != null) throw unauthorized;
            HttpStatus status = HttpStatus.resolve(refused.getStatusCode().value());
            if (status == null) throw authorizationUnavailable();
            String code = WorkflowRefusals.code(refused);
            if (code == null || proof.contains(code)) code = "WORKFLOW_AUTHORIZATION_REFUSED";
            throw new ApiException(status, code, WorkflowRefusals.message(code));
        } catch (RestClientException | ServiceTokens.ServiceUnavailable unavailable) {
            throw authorizationUnavailable();
        }
    }

    private static ApiException authorizationUnavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "WORKFLOW_UNAVAILABLE", AUTHORIZATION_UNAVAILABLE);
    }

    public Recorded deliverDecision(WorkflowDecision decision) {
        try {
            RecordedResponse previous = workflowService.get().uri(uri -> uri.path("/api/v1/internal/task-operations/commands/{id}")
                    .build(decision.commandId()))
                    .headers(headers -> credential(headers, TASK_COMPLETE_SCOPE)).retrieve().body(RecordedResponse.class);
            if (previous != null && "ALREADY_COMPLETED".equals(previous.outcome())) return Recorded.ALREADY_COMPLETED;
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound ignored) { }
        Map<String, Object> body = commandBody(decision);
        body.put("variables", decision.variables());
        RecordedResponse response = workflowService.post().uri("/api/v1/internal/task-operations/complete")
                .contentType(MediaType.APPLICATION_JSON).headers(headers -> credential(headers, TASK_COMPLETE_SCOPE))
                .body(body).retrieve().body(RecordedResponse.class);
        return response != null && "ALREADY_COMPLETED".equals(response.outcome()) ? Recorded.ALREADY_COMPLETED : Recorded.COMPLETED;
    }

    private static Map<String, Object> commandBody(WorkflowDecision decision) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("taskId", decision.taskId());
        body.put("processInstanceId", decision.processInstanceId());
        body.put("taskDefinitionKey", decision.taskKey());
        body.put("caseReference", Long.toString(decision.caseId()));
        body.put("caseNumber", decision.caseNumber());
        body.put("expectedRevision", decision.revision());
        body.put("commandId", decision.commandId());
        body.put("humanActor", decision.actor());
        return body;
    }

    private void credential(org.springframework.http.HttpHeaders headers, String scope) {
        if (tokens.enabled()) headers.set(ServiceTokens.HEADER, tokens.authorization("workflow-service", scope));
        else headers.set(WORKFLOW_SERVICE_KEY_HEADER, reviewKey());
    }
    private String caseCredential() {
        if (tokens.enabled()) return tokens.authorization("case-api", CASE_CREATE_SCOPE);
        try {
            String key = caseKeyFile == null || caseKeyFile.isBlank() ? "" : Files.readString(Path.of(caseKeyFile)).strip();
            if (key.length() >= 32) return key;
        } catch (java.io.IOException ignored) { }
        throw new ServiceTokens.ServiceUnavailable("No credential for Case Service external creation");
    }

    private String reviewKey() {
        try {
            String key = reviewKeyFile.isBlank() ? "" : Files.readString(Path.of(reviewKeyFile)).strip();
            if (key.length() >= 32) return key;
        } catch (java.io.IOException unreadable) {
            // Reported below without the path's contents.
        }
        throw new ServiceTokens.ServiceUnavailable(
                "No credential for Workflow Service's task operation (pif.service-auth or pif.workflow.service-key-file)");
    }

    private static StartedCase started(CaseResponse response) {
        if (response == null) throw new IllegalStateException("Case API returned no case");
        CaseWorkflow workflow = response.workflow();
        return new StartedCase(response.id(), response.caseNumber(),
                workflow == null ? null : workflow.workflowInstanceId(),
                workflow == null ? "Case API returned no workflow" : workflow.lastError());
    }

    public record StartedCase(long caseId, String caseNumber, String processInstanceId, String startError) { }

    public record WorkflowDecision(String commandId, String processInstanceId, long caseId, String taskId, String taskKey,
                                   String caseNumber, long revision, Map<String, Object> variables, String actor) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CaseResponse(long id, String caseNumber, CaseWorkflow workflow) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ExternalResponse(long caseId, String caseNumber, String processInstanceId, String startError,
                                    boolean created) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CaseWorkflow(String workflowInstanceId, String status, String lastError) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AuthorizedResponse(boolean authorized, String commandId, long revision) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RecordedResponse(String outcome, String taskId) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Occurrence(String taskId, String processInstanceId, String taskDefinitionKey, long revision,
                              String caseReference, String caseNumber, String assignee) { }
}
