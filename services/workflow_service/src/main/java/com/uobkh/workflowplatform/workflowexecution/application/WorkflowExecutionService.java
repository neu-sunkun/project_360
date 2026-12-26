package com.uobkh.workflowplatform.workflowexecution.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionContext;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions;
import com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions.Definition;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.executionhistory.IncidentInput;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService.IncidentSummary;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDefinitionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowVersionRepository;
import com.uobkh.workflowplatform.workflowexecution.api.ChildProcessResponse;
import com.uobkh.workflowplatform.workflowexecution.api.CurrentActivityResponse;
import com.uobkh.workflowplatform.workflowexecution.api.HistoryActivityResponse;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionPageResponse;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionSummaryResponse;
import com.uobkh.workflowplatform.workflowexecution.api.ProcessHistoryResponse;
import com.uobkh.workflowplatform.workflowexecution.api.ProcessInstanceResponse;
import com.uobkh.workflowplatform.workflowexecution.api.RuntimeDiagramResponse;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.engine.runtime.Execution;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.runtime.ProcessInstanceBuilder;
import org.flowable.task.api.Task;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class WorkflowExecutionService {

    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");
    private static final ObjectWriter START_IDENTITY_JSON = new ObjectMapper()
            .setDefaultPropertyInclusion(JsonInclude.Include.ALWAYS)
            .writer()
            .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .without(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS.mappedFeature())
            .without(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN);

    private final WorkflowDefinitionRepository definitionRepository;
    private final WorkflowVersionRepository versionRepository;
    private final ExecutionDefinitions executionDefinitions;
    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final HistoryService historyService;
    private final ExecutionContextResolver executionContextResolver;
    private final ExecutionAuditService executionAuditService;
    private final ExecutionIncidentService incidentService;
    private final Clock clock;
    private final FailedExecutionQuery failedExecutions;
    private final com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService bpmnService;
    private final JdbcTemplate jdbc;

    public WorkflowExecutionService(WorkflowDefinitionRepository definitionRepository,
                                    WorkflowVersionRepository versionRepository,
                                    RuntimeService runtimeService,
                                    TaskService taskService,
                                    HistoryService historyService,
                                    ExecutionContextResolver executionContextResolver,
                                    ExecutionAuditService executionAuditService,
                                    ExecutionIncidentService incidentService,
                                    Clock clock, FailedExecutionQuery failedExecutions, ExecutionDefinitions executionDefinitions,
                                    com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService bpmnService,
                                    JdbcTemplate jdbc) {
        this.definitionRepository = definitionRepository;
        this.versionRepository = versionRepository;
        this.executionDefinitions = executionDefinitions;
        this.runtimeService = runtimeService;
        this.taskService = taskService;
        this.historyService = historyService;
        this.executionContextResolver = executionContextResolver;
        this.executionAuditService = executionAuditService;
        this.incidentService = incidentService;
        this.clock = clock;
        this.failedExecutions = failedExecutions;
        this.bpmnService = bpmnService;
        this.jdbc = jdbc;
    }

    @Transactional
    public ProcessInstanceResponse start(StartProcessRequest request) {
        return start(request, "system", null);
    }

    @Transactional
    public ProcessInstanceResponse start(StartProcessRequest request, String actor, String traceId) {
        return startInternal(request, actor, traceId, true, "API");
    }

    @Transactional
    public ProcessInstanceResponse startPublishedTest(StartProcessRequest request, String actor, String traceId) {
        return startInternal(request, actor, traceId, true, ExecutionAuditService.VERIFIED_PUBLISHED_TEST);
    }

    @Transactional
    public ProcessInstanceResponse restartFailedStart(StartProcessRequest request, String actor, String traceId) {
        return startInternal(request, actor, traceId, false, "API");
    }

    private ProcessInstanceResponse startInternal(StartProcessRequest request, String actor, String traceId,
                                                  boolean recordFailure, String auditSource) {
        if (request.variables().containsKey(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE))
            throw new ApiException(HttpStatus.BAD_REQUEST, "RESERVED_WORKFLOW_VARIABLE", "Reusable overrides must be configured on the parent Call Activity");
        WorkflowDefinitionEntity definition = definitionRepository.findByKey(request.workflowKey())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WORKFLOW_NOT_FOUND",
                        "Workflow " + request.workflowKey() + " was not found"));
        if (definition.getWorkflowType() != WorkflowType.MAIN) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REUSABLE_WORKFLOW_DIRECT_START_FORBIDDEN",
                    "REUSABLE workflows must be started through a Reusable Flow Call Activity");
        }
        Integer versionNumber = request.workflowVersion() == null
                ? definition.getLatestPublishedVersion() : request.workflowVersion();
        if (versionNumber == null) {
            throw new ApiException(HttpStatus.CONFLICT, "WORKFLOW_NOT_PUBLISHED", "Workflow is not published");
        }
        WorkflowVersionEntity version = publishedVersion(definition, versionNumber);
        // The identity row is inserted/locked in this transaction before the engine start.  This serializes
        // concurrent retries on the same case reference, while the unique key also protects multiple replicas.
        if (request.origin() == ExecutionOrigin.CASE && request.originReference() != null) {
            String identityHash = startIdentityHash(request, version.getVersion());
            // PostgreSQL: concurrent replicas race on the primary key, so the loser must not abort its transaction.
            // H2 (tests) has no ON CONFLICT outside PostgreSQL mode.
            jdbc.update(postgres() ? """
                    INSERT INTO application.case_start_identity(origin_reference, workflow_key, workflow_version,
                        business_key, request_hash, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, 'STARTING', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    ON CONFLICT (origin_reference) DO NOTHING
                    """ : """
                    INSERT INTO application.case_start_identity(origin_reference, workflow_key, workflow_version,
                        business_key, request_hash, status, created_at, updated_at)
                    SELECT ?, ?, ?, ?, ?, 'STARTING', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
                     WHERE NOT EXISTS (SELECT 1 FROM application.case_start_identity WHERE origin_reference = ?)
                    """, postgres()
                    ? new Object[]{request.originReference(), request.workflowKey(), version.getVersion(), request.businessKey(), identityHash}
                    : new Object[]{request.originReference(), request.workflowKey(), version.getVersion(), request.businessKey(), identityHash,
                    request.originReference()});
            var identity = jdbc.query("""
                    SELECT workflow_key, workflow_version, business_key, request_hash, process_instance_id, status
                    FROM application.case_start_identity WHERE origin_reference=? FOR UPDATE
                    """, (rs, row) -> new StartIdentity(rs.getString("workflow_key"), rs.getInt("workflow_version"),
                    rs.getString("business_key"), rs.getString("request_hash"), rs.getString("process_instance_id"),
                    rs.getString("status")), request.originReference()).stream().findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "CASE_START_IDENTITY_MISSING",
                            "The case start identity could not be recorded"));
            int comparedVersion = request.workflowVersion() == null ? identity.workflowVersion() : version.getVersion();
            String comparedHash = comparedVersion == version.getVersion() ? identityHash : startIdentityHash(request, comparedVersion);
            verifyStartIdentity(request, identity, comparedVersion, comparedHash);
            if (identity.processInstanceId() != null) return get(identity.processInstanceId());
            if (identity.status().equals("COMPLETED"))
                throw new ApiException(HttpStatus.CONFLICT, "CASE_START_IDENTITY_LOST",
                        "The case start was marked complete without a process instance");
            // A response can be lost after Flowable commits but before the identity update. Reconcile that process.
            var existing = historyService.createHistoricProcessInstanceQuery()
                    .processInstanceBusinessKey(request.businessKey())
                    .list().stream().filter(item -> "CASE".equals(item.getReferenceType())
                            && request.originReference().equals(item.getReferenceId())).toList();
            if (existing.size() > 1) throw new ApiException(HttpStatus.CONFLICT, "CASE_START_AMBIGUOUS",
                    "More than one process exists for this case start command");
            if (existing.size() == 1) {
                String processId = existing.getFirst().getId();
                recordCaseStart(request, processId, false);
                return get(processId);
            }
            if (comparedVersion != version.getVersion()) {
                version = publishedVersion(definition, comparedVersion);
            }
        }
        ProcessInstance instance;
        try {
            ProcessInstanceBuilder builder = runtimeService.createProcessInstanceBuilder()
                    .processDefinitionId(version.getFlowableProcessDefinitionId())
                    .businessKey(request.businessKey())
                    .referenceType(request.origin().name())
                    .variables(request.variables());
            if (request.originReference() != null) builder.referenceId(request.originReference());
            instance = builder.start();
        } catch (RuntimeException exception) {
            ApiException applicationFailure = ApiException.findCause(exception);
            ExecutionContext failedContext = new ExecutionContext(null, null, definition.getId(), definition.getKey(),
                    version.getVersion(), request.businessKey());
            if (recordFailure) incidentService.record(new IncidentInput(failedContext, null, null, null,
                    "PROCESS_START", "ERROR", applicationFailure == null ? "PROCESS_START_FAILED" : applicationFailure.getCode(),
                    applicationFailure == null ? "The workflow engine could not start the process." : applicationFailure.getMessage(),
                    exception.getClass().getName(), actor, traceId,
                    "process-start:" + definition.getKey() + ":"
                            + (traceId == null ? UUID.randomUUID() : traceId)), request.origin().name(), request.originReference());
            throw applicationFailure == null ? exception : applicationFailure;
        }
        if (request.origin() == ExecutionOrigin.CASE && request.originReference() != null) {
            recordCaseStart(request, instance.getId(), true);
        }
        ExecutionContext context = executionContextResolver.resolve(instance.getId());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("requestedVersion", version.getVersion());
        details.put("origin", request.origin().name());
        if (request.originReference() != null) details.put("originReference", request.originReference());
        executionAuditService.record(context, "PROCESS_STARTED", null, null, actor,
                auditSource, "STARTED", traceId, "Process instance started",
                Map.copyOf(details));
        return get(instance.getId());
    }

    private void recordCaseStart(StartProcessRequest request, String processId, boolean newProcess) {
        var source = request.variables().get(com.uobkh.workflowplatform.serviceoperation.CaseOrigin.SOURCE);
        var application = request.variables().get(com.uobkh.workflowplatform.serviceoperation.CaseOrigin.APPLICATION);
        String externalSource = source instanceof String name && !name.isBlank() ? name : null;
        String externalApplication = externalSource == null ? null
                : application instanceof String label && !label.isBlank() ? label : externalSource;
        jdbc.update("""
                UPDATE application.case_start_identity
                SET process_instance_id=?, status='COMPLETED', updated_at=CURRENT_TIMESTAMP,
                    external_source=?, external_application=?, origin_classified=?
                WHERE origin_reference=?
                """, processId, externalSource, externalApplication, newProcess || externalSource != null, request.originReference());
    }

    private boolean postgres() {
        return Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>)
                connection -> connection.getMetaData().getDatabaseProductName().equals("PostgreSQL")));
    }

    private static String startIdentityHash(StartProcessRequest request, int version) {
        return "sha256:" + sha256Hex(rawStartIdentity(request, version).getBytes(StandardCharsets.UTF_8));
    }

    // Upstream's text format conflates some value types and preserves nested map key order.
    private static String rawStartIdentity(StartProcessRequest request, int version) {
        return request.workflowKey() + "|" + version + "|" + request.businessKey() + "|"
                + new TreeMap<>(request.variables());
    }

    private WorkflowVersionEntity publishedVersion(WorkflowDefinitionEntity definition, int version) {
        return versionRepository.findByWorkflowDefinitionIdAndVersion(definition.getId(), version)
                .filter(item -> item.getStatus() == WorkflowVersionStatus.PUBLISHED)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WORKFLOW_VERSION_NOT_FOUND",
                        "Published workflow version " + version + " was not found"));
    }

    private void verifyStartIdentity(StartProcessRequest request, StartIdentity identity, int version, String hash) {
        String recorded = identity.requestHash();
        if (identity.workflowKey().equals(request.workflowKey())
                && identity.workflowVersion() == version
                && Objects.equals(identity.businessKey(), request.businessKey())) {
            if (recorded.equals(hash) || matchesStartBeforeOrigin(request, version, recorded)) return;
            // shortcut: Remove both fallbacks once no legacy raw or plain-hex JSON rows remain.
            if (recorded.equals(rawStartIdentity(request, version))
                    || (SHA256_HEX.matcher(recorded).matches() && recorded.equals(jsonStartIdentityHash(request, version)))) {
                jdbc.update("UPDATE application.case_start_identity SET request_hash=?, updated_at=CURRENT_TIMESTAMP WHERE origin_reference=?",
                        hash, request.originReference());
                return;
            }
        }
        throw new ApiException(HttpStatus.CONFLICT, "CASE_START_REUSED",
                "The case start reference was already used with different workflow input");
    }

    private static boolean matchesStartBeforeOrigin(StartProcessRequest request, int version, String recorded) {
        var variables = new LinkedHashMap<>(request.variables());
        if (variables.remove(com.uobkh.workflowplatform.serviceoperation.CaseOrigin.SOURCE) == null) return false;
        variables.remove(com.uobkh.workflowplatform.serviceoperation.CaseOrigin.APPLICATION);
        var previous = new StartProcessRequest(request.workflowKey(), request.workflowVersion(), request.businessKey(),
                variables, request.origin(), request.originReference());
        return recorded.equals(startIdentityHash(previous, version)) || recorded.equals(rawStartIdentity(previous, version))
                || (SHA256_HEX.matcher(recorded).matches() && recorded.equals(jsonStartIdentityHash(previous, version)));
    }

    private static String jsonStartIdentityHash(StartProcessRequest request, int version) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("workflowKey", request.workflowKey());
        input.put("workflowVersion", version);
        input.put("businessKey", request.businessKey());
        input.put("variables", request.variables());
        try {
            return sha256Hex(START_IDENTITY_JSON.writeValueAsBytes(input));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not hash case start input", exception);
        }
    }

    private static String sha256Hex(byte[] input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record StartIdentity(String workflowKey, int workflowVersion, String businessKey, String requestHash,
                                 String processInstanceId, String status) { }

    @Transactional(readOnly = true)
    public ExecutionPageResponse list(String workflowKey, String businessKey, String status,
                                      ExecutionOrigin origin, Instant startedFrom, Instant startedTo,
                                      boolean hasActiveIncident, int page, int size) {
        return list(workflowKey, businessKey, status, origin, startedFrom, startedTo,
                hasActiveIncident, null, page, size);
    }

    @Transactional(readOnly = true)
    public ExecutionPageResponse list(String workflowKey, String businessKey, String status,
                                      ExecutionOrigin origin, Instant startedFrom, Instant startedTo,
                                      boolean hasActiveIncident, UUID incidentId, int page, int size) {
        boolean failedOnly = "FAILED".equalsIgnoreCase(status);
        boolean completedOnly = "COMPLETED".equalsIgnoreCase(status);
        Set<String> completedErrors = completedOnly ? incidentService.rootProcessIdsWithActiveIncidents() : Set.of();
        Set<String> incidentProcessIds = hasActiveIncident || failedOnly
                ? incidentService.rootProcessIdsWithActiveIncidents() : null;
        if (incidentId != null) {
            String root = failedExecutions.rootForIncident(incidentId);
            Set<String> selected = root == null ? Set.of() : Set.of(root);
            incidentProcessIds = incidentProcessIds == null ? selected
                    : selected.stream().filter(incidentProcessIds::contains).collect(Collectors.toSet());
        }
        var starts = failedExecutions.starts(workflowKey, businessKey, status, origin, startedFrom, startedTo,
                incidentId, Math.addExact(Math.multiplyExact(page, size), size));
        if (incidentProcessIds != null && incidentProcessIds.isEmpty()) {
            return page(starts.items().stream().skip((long) page * size).limit(size).toList(), page, size, starts.total());
        }
        String engineStatus = failedOnly ? null : status;
        HistoricProcessInstanceQuery countQuery = executionQuery(workflowKey, businessKey, engineStatus, origin,
                startedFrom, startedTo, incidentProcessIds);
        long excludedCompleted = completedErrors.isEmpty() ? 0 : executionQuery(workflowKey, businessKey, engineStatus, origin,
                startedFrom, startedTo, completedErrors).count();
        long total = countQuery.count() - excludedCompleted + starts.total();
        if (total == 0) return ExecutionPageResponse.empty(page, size);

        List<HistoricProcessInstance> processes = executionQuery(workflowKey, businessKey, engineStatus, origin,
                startedFrom, startedTo, incidentProcessIds)
                .orderByProcessInstanceStartTime().desc()
                .orderByProcessInstanceId().desc()
                .listPage(starts.total() == 0 && excludedCompleted == 0 ? Math.multiplyExact(page, size) : 0,
                        starts.total() == 0 && excludedCompleted == 0 ? size : Math.addExact(Math.addExact(Math.multiplyExact(page, size), size), Math.toIntExact(excludedCompleted)))
                .stream().filter(process -> !completedErrors.contains(process.getId())).toList();

        Set<String> processDefinitionIds = processes.stream().map(HistoricProcessInstance::getProcessDefinitionId)
                .collect(Collectors.toSet());
        Map<String, Definition> versions = executionDefinitions.findAll(processDefinitionIds);
        Set<UUID> definitionIds = versions.values().stream().map(Definition::definitionId)
                .collect(Collectors.toSet());
        Map<UUID, WorkflowDefinitionEntity> definitions = definitionRepository.findAllById(definitionIds).stream()
                .collect(Collectors.toMap(WorkflowDefinitionEntity::getId, Function.identity()));
        List<String> processIds = processes.stream().map(HistoricProcessInstance::getId).toList();
        Map<String, List<String>> activeSteps = activeSteps(processIds);
        Map<String, IncidentSummary> incidentSummaries = incidentService.activeSummaries(processIds);

        List<ExecutionSummaryResponse> items = processes.stream().map(process -> {
            Definition version = requiredVersion(versions, process.getProcessDefinitionId());
            WorkflowDefinitionEntity definition = definitions.get(version.definitionId());
            if (definition == null) {
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "WORKFLOW_DEFINITION_MAPPING_NOT_FOUND",
                        "No application workflow definition maps to process " + process.getId());
            }
            List<String> steps = activeSteps.getOrDefault(process.getId(), List.of());
            IncidentSummary incident = incidentSummaries.get(process.getId());
            var failure = failedExecutions.forRoot(process.getId());
            boolean completed = process.getEndTime() != null;
            String executionStatus = failure != null ? "FAILED" : completed ? "COMPLETED" : (steps.isEmpty() ? "RUNNING" : "WAITING");
            Long duration = process.getDurationInMillis();
            if (duration == null && process.getStartTime() != null) {
                duration = Math.max(0, Duration.between(process.getStartTime().toInstant(), clock.instant()).toMillis());
            }
            return new ExecutionSummaryResponse(process.getId(), definition.getId().toString(), definition.getKey(),
                    definition.getName(), version.version(), process.getBusinessKey(),
                    origin(process.getReferenceType()), process.getReferenceId(), executionStatus,
                    steps.isEmpty() ? null : String.join(", ", steps), instant(process.getStartTime()),
                    instant(process.getEndTime()), duration, incident == null ? 0 : incident.count(),
                    incident == null ? null : incident.highestSeverity(), failure == null ? null : failure.id().toString(),
                    failure == null ? null : failure.message(), failure == null ? null : failure.action(),
                    failure == null ? null : failure.status());
        }).toList();
        List<ExecutionSummaryResponse> merged = new ArrayList<>(items);
        merged.addAll(starts.items());
        merged.sort(java.util.Comparator.comparing(ExecutionSummaryResponse::startedAt).reversed()
                .thenComparing(item -> item.processInstanceId() == null ? item.failureId() : item.processInstanceId(),
                        java.util.Comparator.reverseOrder()));
        return page(merged.stream().skip(starts.total() == 0 && excludedCompleted == 0 ? 0 : (long) page * size).limit(size).toList(), page, size, total);
    }

    @Transactional(readOnly = true)
    public ProcessInstanceResponse get(String processInstanceId) {
        ProcessInstance active = runtimeService.createProcessInstanceQuery()
                .processInstanceId(processInstanceId).includeProcessVariables().singleResult();
        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId).includeProcessVariables().singleResult();
        if (active == null && historic == null) {
            throw notFound(processInstanceId);
        }
        String processDefinitionId = active != null ? active.getProcessDefinitionId() : historic.getProcessDefinitionId();
        Definition version = versionFor(processDefinitionId);
        WorkflowDefinitionEntity definition = definitionRepository.findById(version.definitionId()).orElseThrow();
        Map<String, Object> variables = active != null ? active.getProcessVariables() : historic.getProcessVariables();
        Date start = active != null ? active.getStartTime() : historic.getStartTime();
        Date end = active == null ? historic.getEndTime() : null;
        List<CurrentActivityResponse> current = currentActivities(processInstanceId, variables == null ? null :
                variables.get(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE));
        String rootId = processInstanceId;
        String ancestor = parentId(active, historic);
        while (ancestor != null) {
            rootId = ancestor;
            var parent = historyService.createHistoricProcessInstanceQuery().processInstanceId(ancestor).singleResult();
            ancestor = parent == null ? null : parent.getSuperProcessInstanceId();
        }
        var failure = failedExecutions.forRoot(rootId);
        return new ProcessInstanceResponse(processInstanceId, definition.getId().toString(), definition.getKey(), version.version(),
                active != null ? active.getBusinessKey() : historic.getBusinessKey(),
                historic == null ? "UNKNOWN" : origin(historic.getReferenceType()),
                historic == null ? null : historic.getReferenceId(),
                failure != null ? "FAILED" : active != null ? (active.isSuspended() ? "SUSPENDED" : current.isEmpty() ? "RUNNING" : "WAITING") : "COMPLETED",
                current, parentId(active, historic), childProcesses(processInstanceId),
                variables == null ? Map.of() : variables, instant(start), instant(end),
                failure == null ? null : failure.id().toString(), failure == null ? null : failure.message(),
                failure == null ? null : failure.action(), failure == null ? null : failure.status(),
                active != null ? (active.isSuspended() ? "SUSPENDED" : current.isEmpty() ? "RUNNING" : "WAITING") : "COMPLETED");
    }

    @Transactional(readOnly = true)
    public ProcessHistoryResponse history(String processInstanceId) {
        requireProcess(processInstanceId);
        var stored = historyService.createHistoricVariableInstanceQuery().processInstanceId(processInstanceId)
                .variableName(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE).singleResult();
        Object overrides = stored == null ? null : stored.getValue();
        List<HistoryActivityResponse> activities = historyService.createHistoricActivityInstanceQuery()
                .processInstanceId(processInstanceId)
                .orderByHistoricActivityInstanceStartTime().asc()
                .list().stream().map(activity -> historyResponse(activity, overrides)).toList();
        return new ProcessHistoryResponse(processInstanceId, activities);
    }

    @Transactional(readOnly = true)
    public RuntimeDiagramResponse diagram(String processInstanceId) {
        ProcessInstanceResponse process = get(processInstanceId);
        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId).singleResult();
        ProcessInstance active = runtimeService.createProcessInstanceQuery().processInstanceId(processInstanceId).singleResult();
        String definitionId = active != null ? active.getProcessDefinitionId() : historic.getProcessDefinitionId();
        Definition version = versionFor(definitionId);
        List<HistoricActivityInstance> history = historyService.createHistoricActivityInstanceQuery()
                .processInstanceId(processInstanceId).list();
        List<String> completed = history.stream()
                .filter(activity -> activity.getEndTime() != null)
                .map(HistoricActivityInstance::getActivityId)
                .distinct().toList();
        List<String> activeIds = process.currentActivities().stream()
                .map(CurrentActivityResponse::activityId).distinct().toList();
        return new RuntimeDiagramResponse(processInstanceId, bpmnService.withOverrides(version.xml(),
                process.variables().get(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE)), completed, activeIds,
                process.childProcesses());
    }

    private List<CurrentActivityResponse> currentActivities(String processInstanceId, Object overrides) {
        List<CurrentActivityResponse> activities = new ArrayList<>();
        for (Task task : taskService.createTaskQuery().processInstanceId(processInstanceId).active().list()) {
            activities.add(new CurrentActivityResponse(task.getTaskDefinitionKey(), task.getName(), "USER_TASK"));
        }
        LinkedHashSet<String> existing = activities.stream().map(CurrentActivityResponse::activityId)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        for (Execution execution : runtimeService.createExecutionQuery().processInstanceId(processInstanceId).list()) {
            String activityId = execution.getActivityId();
            if (activityId != null && existing.add(activityId)) {
                activities.add(new CurrentActivityResponse(activityId, com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.value(
                        overrides, activityId, "name", activityId), "WAIT_STATE"));
            }
        }
        return List.copyOf(activities);
    }

    private List<ChildProcessResponse> childProcesses(String parentId) {
        List<ChildProcessResponse> children = new ArrayList<>();
        historyService.createHistoricActivityInstanceQuery().processInstanceId(parentId).list().stream()
                .filter(activity -> activity.getCalledProcessInstanceId() != null)
                .forEach(activity -> {
                    String childId = activity.getCalledProcessInstanceId();
                    HistoricProcessInstance child = historyService.createHistoricProcessInstanceQuery()
                            .processInstanceId(childId).singleResult();
                    if (child != null) {
                        Definition version = versionFor(child.getProcessDefinitionId());
                        WorkflowDefinitionEntity definition = definitionRepository.findById(version.definitionId()).orElseThrow();
                        children.add(new ChildProcessResponse(activity.getActivityId(), childId, definition.getKey(),
                                version.version(), child.getEndTime() == null ? "RUNNING" : "COMPLETED"));
                    }
                });
        return List.copyOf(children);
    }

    private String parentId(ProcessInstance active, HistoricProcessInstance historic) {
        if (active != null && active.getSuperExecutionId() != null) {
            Execution execution = runtimeService.createExecutionQuery().executionId(active.getSuperExecutionId()).singleResult();
            return execution == null ? null : execution.getProcessInstanceId();
        }
        return historic == null ? null : historic.getSuperProcessInstanceId();
    }

    private HistoryActivityResponse historyResponse(HistoricActivityInstance activity, Object overrides) {
        return new HistoryActivityResponse(activity.getActivityId(), com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.value(
                overrides, activity.getActivityId(), "name", activity.getActivityName()), activity.getActivityType(),
                activity.getTaskId(), activity.getAssignee(), activity.getCalledProcessInstanceId(),
                instant(activity.getStartTime()), instant(activity.getEndTime()), activity.getDurationInMillis());
    }

    private Definition versionFor(String processDefinitionId) {
        return executionDefinitions.require(processDefinitionId);
    }

    private HistoricProcessInstanceQuery executionQuery(String workflowKey, String businessKey, String status,
                                                         ExecutionOrigin origin, Instant startedFrom,
                                                         Instant startedTo, Set<String> processIds) {
        HistoricProcessInstanceQuery query = historyService.createHistoricProcessInstanceQuery()
                .excludeSubprocesses(true);
        if (workflowKey != null && !workflowKey.isBlank()) {
            var selectedDefinition=definitionRepository.findByKey(workflowKey.trim());
            query.processDefinitionKeyIn(selectedDefinition.isPresent()
                ? List.of(workflowKey.trim(),ExecutionDefinitions.testKey(selectedDefinition.get().getId()))
                : List.of(workflowKey.trim()));
        }
        if (businessKey != null && !businessKey.isBlank()) {
            query.processInstanceBusinessKeyLikeIgnoreCase("%" + businessKey.trim() + "%");
        }
        if (status != null && !status.isBlank()) {
            switch (status.trim().toUpperCase()) {
                case "ACTIVE" -> query.unfinished();
                case "COMPLETED" -> query.finished();
                default -> throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EXECUTION_STATUS",
                        "status must be ACTIVE or COMPLETED");
            }
        }
        if (origin != null) query.processInstanceReferenceType(origin.name());
        if (startedFrom != null) query.startedAfter(Date.from(startedFrom));
        if (startedTo != null) query.startedBefore(Date.from(startedTo));
        if (processIds != null) query.processInstanceIds(processIds);
        return query;
    }

    private Map<String, List<String>> activeSteps(List<String> processInstanceIds) {
        if (processInstanceIds.isEmpty()) return Map.of();
        Map<String, LinkedHashSet<String>> grouped = new HashMap<>();
        historyService.createHistoricActivityInstanceQuery().processInstanceIds(new LinkedHashSet<>(processInstanceIds))
                .unfinished().orderByHistoricActivityInstanceStartTime().asc().list().stream()
                .filter(this::visibleCurrentActivity)
                .forEach(activity -> grouped.computeIfAbsent(activity.getProcessInstanceId(), ignored -> new LinkedHashSet<>())
                        .add(activity.getActivityName() == null ? activity.getActivityId() : activity.getActivityName()));
        return grouped.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                entry -> List.copyOf(entry.getValue())));
    }

    private boolean visibleCurrentActivity(HistoricActivityInstance activity) {
        return switch (activity.getActivityType()) {
            case "sequenceFlow", "startEvent", "process" -> false;
            default -> true;
        };
    }

    private Definition requiredVersion(Map<String, Definition> versions,
                                                   String processDefinitionId) {
        Definition version = versions.get(processDefinitionId);
        if (version == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "PROCESS_VERSION_MAPPING_NOT_FOUND",
                    "No application workflow version maps to Flowable process definition " + processDefinitionId);
        }
        return version;
    }

    private ExecutionPageResponse page(List<ExecutionSummaryResponse> items, int page, int size, long total) {
        if (total == 0) return ExecutionPageResponse.empty(page, size);
        int totalPages = Math.toIntExact(((total - 1) / size) + 1);
        return new ExecutionPageResponse(items, page, size, total, totalPages, page == 0,
                page >= totalPages - 1);
    }

    private String origin(String referenceType) {
        if (referenceType == null || referenceType.isBlank()) return "UNKNOWN";
        try {
            return ExecutionOrigin.valueOf(referenceType.toUpperCase()).name();
        } catch (IllegalArgumentException ignored) {
            return "UNKNOWN";
        }
    }

    private void requireProcess(String id) {
        if (historyService.createHistoricProcessInstanceQuery().processInstanceId(id).count() == 0
                && runtimeService.createProcessInstanceQuery().processInstanceId(id).count() == 0) {
            throw notFound(id);
        }
    }

    private ApiException notFound(String id) {
        return new ApiException(HttpStatus.NOT_FOUND, "PROCESS_INSTANCE_NOT_FOUND",
                "Process instance " + id + " was not found");
    }

    private Instant instant(Date date) {
        return date == null ? null : date.toInstant();
    }
}
