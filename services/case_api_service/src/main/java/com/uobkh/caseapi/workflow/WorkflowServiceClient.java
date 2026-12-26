package com.uobkh.caseapi.workflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Component
public class WorkflowServiceClient {
    private final RestClient restClient;
    private final ObjectMapper json = new ObjectMapper();
    private final String baseUrl;
    @org.springframework.beans.factory.annotation.Value("${execution-recovery.case-key-file:}")
    private String caseKeyFile;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.caseapi.access.ServiceJwt serviceJwt;

    private String serviceKey(){
        if(caseKeyFile==null||caseKeyFile.isBlank())
            throw new WorkflowServiceUnavailableException("Case service credential unavailable",
                    new IllegalStateException("Case service key file is not configured"));
        try{
            String key=java.nio.file.Files.readString(java.nio.file.Path.of(caseKeyFile)).trim();
            if(key.length()<32)throw new IllegalStateException("Case service key is shorter than 32 characters");
            return key;
        }
        catch(Exception unavailable){throw new WorkflowServiceUnavailableException("Case service credential unavailable",unavailable);}
    }

    public java.util.Set<String> actionRoots(String actor){
        try{
            var result=restClient.post().uri("/api/v1/internal/action-cases?roots=true")
                    .body(Map.of("actor",actor)).retrieve().body(String[].class);
            if(result==null)throw new IllegalStateException();
            return java.util.Set.copyOf(Arrays.asList(result));
        }catch(Exception failure){throw new com.uobkh.caseapi.common.ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "CASE_ACCESS_UNAVAILABLE","Current case responsibilities could not be verified");}
    }

    public WorkflowServiceClient(@Value("${workflow-service.base-url}") String baseUrl,
                                 @Value("${workflow-service.connect-timeout}") Duration connectTimeout,
                                 @Value("${workflow-service.read-timeout}") Duration readTimeout) {
        this.baseUrl=baseUrl;
        var http=java.net.http.HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(java.net.http.HttpClient.Redirect.NEVER).build();
        var requestFactory = new org.springframework.http.client.JdkClientHttpRequestFactory(http);
        requestFactory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestInterceptor((request,body,execution)->{
                    String path=request.getURI().getPath();
                    if (!path.startsWith("/api/v1/internal/")) {
                        throw new WorkflowServiceUnavailableException("Case service credentials require internal routes", null);
                    }
                    if(serviceJwt!=null&&serviceJwt.enabled()) {
                        String permission=path.equals("/api/v1/internal/action-cases")?"case.responsibilities":
                            path.endsWith("/catalog")?"case.catalog":path.endsWith("/start")?"case.start":
                            path.matches(".*/failures/[^/]+/restart")?"case.recover":"case.read";
                        try {
                            serviceJwt.forward(request.getHeaders(),request.getURI(),"workflow-service",permission);
                        } catch (IllegalStateException failure) {
                            String reason = failure.getMessage();
                            if ("Complete user and session context required".equals(reason)) {
                                throw new com.uobkh.caseapi.common.ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED,
                                        "CASE_IDENTITY_REQUIRED", reason);
                            }
                            if ("Operator user context required".equals(reason)) {
                                throw new com.uobkh.caseapi.common.ApiException(org.springframework.http.HttpStatus.FORBIDDEN,
                                        "OPERATOR_CONTEXT_REQUIRED", reason);
                            }
                            throw new WorkflowServiceUnavailableException("Case service credential unavailable", failure);
                        }
                    } else request.getHeaders().set("X-Case-Service-Key",serviceKey());
                    return execution.execute(request,body);
                })
                .requestFactory(requestFactory)
                .build();
    }
    @jakarta.annotation.PostConstruct void validateTransport(){
        if(serviceJwt!=null&&serviceJwt.enabled())serviceJwt.validatePeerTarget(java.net.URI.create(baseUrl));
        else {
            try { serviceKey(); }
            catch (WorkflowServiceUnavailableException missing) {
                throw new IllegalStateException(
                        "Case service credential is required when service JWT mode is disabled: configure execution-recovery.case-key-file with a valid key (at least 32 characters)");
            }
        }
    }

    public List<WorkflowCatalogItem> publishedMainWorkflows() {
        try {
            WorkflowCatalogItem[] result = restClient.get()
                    .uri("/api/v1/internal/case-workflows/catalog")
                    .retrieve().body(WorkflowCatalogItem[].class);
            return result == null ? List.of() : Arrays.asList(result);
        } catch (RestClientException exception) {
            throw new WorkflowServiceUnavailableException("Workflow catalog is unavailable", exception);
        }
    }

    public StartedWorkflow start(String workflowKey, String caseNumber, long caseId,
                                 Map<String, Object> variables) {
        try {
            return restClient.post().uri("/api/v1/internal/case-workflows/start")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new StartWorkflowRequest(workflowKey, caseNumber, variables,
                            "CASE", Long.toString(caseId)))
                    .retrieve().body(StartedWorkflow.class);
        } catch (RestClientResponseException exception) {
            throw new WorkflowServiceUnavailableException(startFailureMessage(exception), exception);
        } catch (RestClientException exception) {
            throw new WorkflowServiceUnavailableException(
                    "Workflow start could not be confirmed because Workflow Service is unavailable. "
                            + "The case remains pending start. Check service availability and reconcile any uncertain outcome before retrying.", exception);
        }
    }

    private String startFailureMessage(RestClientResponseException exception) {
        String message = "Workflow Service returned an error (HTTP " + exception.getStatusCode().value() + ").";
        String reference = "";
        try {
            byte[] body = exception.getResponseBodyAsByteArray();
            if (body.length <= 16000) {
                var error = json.readTree(body);
                if (error != null && error.isObject()) {
                    String trace = error.path("traceId").asText("");
                    if (trace.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
                        reference = " Reference: " + trace + ".";
                    String code = error.path("code").asText("");
                    String safeMessage = error.path("message").asText("");
                    if (error.path("status").asInt() == exception.getStatusCode().value()
                            && code.matches("[A-Z][A-Z0-9_]{0,99}") && !code.equals("INTERNAL_ERROR")
                            && !safeMessage.isBlank() && safeMessage.length() <= 1200) {
                        message = safeMessage + " [" + code + "]";
                    }
                }
            }
        } catch (java.io.IOException ignored) { /* Never show a raw HTTP body, stack trace or transport message. */ }
        return "Workflow could not start. The case remains pending start. " + message + reference;
    }

    public StartedWorkflow restartFailure(java.util.UUID failureId, String workflowKey, String caseNumber, long caseId,
                                          Map<String, Object> variables, String actor, String credential) {
        try {
            return restClient.post().uri("/api/v1/internal/case-workflows/failures/{id}/restart", failureId)
                    .contentType(MediaType.APPLICATION_JSON).header("X-Execution-Recovery-Key", credential).header("X-Actor", actor)
                    .body(Map.of("variables", variables, "caseId", Long.toString(caseId), "workflowKey", workflowKey, "businessKey", caseNumber))
                    .retrieve().body(StartedWorkflow.class);
        } catch (RestClientResponseException exception) {
            throw new WorkflowServiceUnavailableException(startFailureMessage(exception), exception);
        } catch (RestClientException exception) {
            throw new WorkflowServiceUnavailableException("Workflow recovery could not be confirmed. Retry the same failure to reconcile the existing recovery result.", exception);
        }
    }

    public FailedCasePage failedCaseExecutions(int page) {
        try {
            var result = restClient.get().uri(builder -> builder.path("/api/v1/internal/case-workflows/failed")
                    .queryParam("origin", "CASE").queryParam("status", "FAILED")
                    .queryParam("page", page).queryParam("size", 10).build())
                    .retrieve().body(FailedCasePage.class);
            return result == null ? new FailedCasePage(List.of(), 0) : result;
        } catch (RestClientException exception) {
            throw new WorkflowServiceUnavailableException("Failed workflow status is unavailable", exception);
        }
    }

    public record FailedCasePage(List<FailedCaseExecution> items, int totalPages) { }
    public record FailedCaseExecution(String processInstanceId, String origin, String originReference) { }

    public WorkflowRuntime runtime(String processInstanceId) {
        try {
            ProcessSnapshot process = restClient.get()
                    .uri("/api/v1/internal/case-workflows/{id}", processInstanceId)
                    .retrieve().body(ProcessSnapshot.class);
            if (process == null) {
                throw new WorkflowServiceUnavailableException("Workflow Service returned no process status", null);
            }

            List<TaskSnapshot> tasks = new ArrayList<>(tasks(processInstanceId));
            for (ChildProcessSnapshot child : safe(process.childProcesses())) {
                if (!"COMPLETED".equalsIgnoreCase(child.status())) {
                    tasks.addAll(tasks(child.processInstanceId()));
                }
            }
            return new WorkflowRuntime(process.status(), safe(process.currentActivities()),
                    List.copyOf(tasks), process.variables() == null ? Map.of() : process.variables(),
                    process.failureMessage(), process.recoveryStatus(), process.engineStatus());
        } catch (WorkflowServiceUnavailableException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw new WorkflowServiceUnavailableException("Workflow status is unavailable", exception);
        }
    }

    private List<TaskSnapshot> tasks(String processInstanceId) {
        TaskSnapshot[] result = restClient.get()
                .uri("/api/v1/internal/case-workflows/{id}/tasks", processInstanceId)
                .retrieve().body(TaskSnapshot[].class);
        return result == null ? List.of() : Arrays.asList(result);
    }

    private static <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }

    public record WorkflowCatalogItem(String workflowDefinitionId, String workflowKey,
                                      String workflowName, int version) { }

    private record StartWorkflowRequest(String workflowKey, String businessKey,
                                        Map<String, Object> variables, String origin,
                                        String originReference) { }

    public record StartedWorkflow(String processInstanceId, String workflowDefinitionId,
                                  String workflowKey, int workflowVersion, String status) { }

    private record ProcessSnapshot(String status, List<CurrentActivitySnapshot> currentActivities,
                                   List<ChildProcessSnapshot> childProcesses, Map<String, Object> variables,
                                   String failureMessage, String recoveryStatus, String engineStatus) { }

    public record CurrentActivitySnapshot(String activityId, String activityName, String activityType) { }

    private record ChildProcessSnapshot(String processInstanceId, String status) { }

    public record TaskSnapshot(String id, String name, String taskDefinitionKey,
                               String processInstanceId, String assignee,
                               List<String> candidateGroups, String completionAction) {
        public TaskSnapshot(String id, String name, String taskDefinitionKey, String processInstanceId,
                            String assignee, List<String> candidateGroups) {
            this(id, name, taskDefinitionKey, processInstanceId, assignee, candidateGroups, null);
        }
    }

    public record WorkflowRuntime(String status, List<CurrentActivitySnapshot> currentActivities,
                                  List<TaskSnapshot> activeTasks, Map<String, Object> variables,
                                  String failureMessage, String recoveryStatus, String engineStatus) {
        public WorkflowRuntime(String status, List<CurrentActivitySnapshot> currentActivities,
                               List<TaskSnapshot> activeTasks, Map<String, Object> variables) {
            this(status, currentActivities, activeTasks, variables, null, null, status);
        }
    }

    public static final class WorkflowServiceUnavailableException extends RuntimeException {
        public WorkflowServiceUnavailableException(String message, Throwable cause) { super(message, cause); }
    }
}
