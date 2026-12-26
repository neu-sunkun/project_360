package com.uobkh.workflowplatform.serviceoperation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.HexFormat;
import java.util.TreeMap;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.task.api.Task;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Narrow service-delegated completion; user-authorized tasks continue through the public API. */
@Service
public class DelegatedTaskService {
    private static final Set<String> RESERVED = Set.of("caseId", "caseNumber", "requestType", "externalReference",
            "workflowInstanceId", "workflowStatus", "businessStatus", ReusableOverrides.VARIABLE,
            "serviceCaller", "humanActor", CaseOrigin.SOURCE, CaseOrigin.APPLICATION);
    private final TaskService taskService;
    private final HistoryService history;
    private final RepositoryService repository;
    private final WorkflowTaskService tasks;
    private final ExecutionContextResolver contexts;
    private final ExecutionAuditService audit;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final CaseOrigin caseOrigin;
    private final UserProofVerifier proofs;
    private final TaskRoleCheck roles;
    private final com.uobkh.workflowplatform.groupvoting.CaseCreatorClient cases;

    public DelegatedTaskService(TaskService taskService, HistoryService history, RepositoryService repository,
                                WorkflowTaskService tasks, ExecutionContextResolver contexts,
                                ExecutionAuditService audit, JdbcTemplate jdbc, ObjectMapper json, CaseOrigin caseOrigin,
                                UserProofVerifier proofs, TaskRoleCheck roles,
                                com.uobkh.workflowplatform.groupvoting.CaseCreatorClient cases) {
        this.taskService = taskService; this.history = history; this.repository = repository; this.tasks = tasks;
        this.contexts = contexts; this.audit = audit; this.jdbc = jdbc; this.json = json; this.caseOrigin = caseOrigin;
        this.proofs = proofs; this.roles = roles; this.cases = cases;
    }

    @Transactional
    public DelegatedTaskDtos.Occurrence occurrence(String processId, String taskKey, String caseReference,
                                                   String caseNumber, String serviceCaller, ServiceOperationTrust trust) {
        return occurrence(processId, taskKey, caseReference, caseNumber, null, serviceCaller, trust);
    }

    @Transactional
    public DelegatedTaskDtos.Occurrence occurrence(String processId, String taskKey, String caseReference,
                                                   String caseNumber, String taskId, String serviceCaller,
                                                   ServiceOperationTrust trust) {
        Task task = find(processId, taskKey, taskId);
        if (taskId != null && !taskId.equals(task.getId())) {
            throw conflict("TASK_OCCURRENCE_CONFLICT", "The task occurrence changed; refresh before completing");
        }
        var process = validateBinding(task, caseReference, caseNumber);
        requireOwner(task, serviceCaller, trust, caseReference, process.getBusinessKey());
        return occurrence(task, caseReference, caseNumber);
    }

    @Transactional(readOnly = true)
    public DelegatedTaskDtos.CompletionResponse command(String commandId, String serviceCaller,
                                                        ServiceOperationTrust trust) {
        UUID id;
        try { id = UUID.fromString(commandId); } catch (Exception invalid) { throw invalid("commandId must be a UUID"); }
        var rows = jdbc.query("""
                SELECT command_id,task_id,task_definition_key,process_instance_id,revision,case_reference,case_number
                FROM application.delegated_task_command WHERE command_id=? AND caller_service=?
                """, (rs, row) -> new CommandRow(rs.getObject("command_id", UUID.class).toString(),
                rs.getString("task_id"), rs.getString("task_definition_key"), rs.getString("process_instance_id"),
                rs.getLong("revision"), rs.getString("case_reference"), rs.getString("case_number")), id, serviceCaller);
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "COMMAND_NOT_FOUND", "The command has not been recorded");
        CommandRow row = rows.getFirst();
        Task task = taskService.createTaskQuery().taskId(row.taskId()).singleResult();
        HistoricProcessInstance process = task == null ? history.createHistoricProcessInstanceQuery()
                .processInstanceId(row.processId()).singleResult() : validateBinding(task, row.caseReference(), row.caseNumber());
        if (process == null) throw new ApiException(HttpStatus.NOT_FOUND, "COMMAND_NOT_FOUND", "The command resource is unavailable");
        if (task != null) requireOwner(task, serviceCaller, trust, row.caseReference(), row.caseNumber());
        return new DelegatedTaskDtos.CompletionResponse("ALREADY_COMPLETED", row.commandId(), row.taskId(), row.processId(), row.revision());
    }

    @Transactional
    public DelegatedTaskDtos.AuthorizationResponse authorize(DelegatedTaskDtos.AuthorizationRequest request,
            String caller, ServiceOperationTrust trust, String header) {
        UUID command = validateRequest(request);
        String actor = request.humanActor().trim();
        var hash = hash(request, caller, null);
        var previous = authorization(command);
        if (previous != null && !hash.equals(previous.hash())) throw replayConflict();

        Task task = boundTask(request);
        requireRevision(task, request);
        var origin = caseOrigin.of(task.getProcessInstanceId());
        var details = lookupOrigin(request.caseReference(), request.caseNumber());
        requireOwner(task, caller, trust, origin, details.source());
        var proof = proofs.verify(header);
        if (!proof.actor().equals(actor)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "USER_PROOF_MISMATCH", "You can't act for another user");
        }
        if (!caller.equals(details.source()) || !proof.action().targetsReference(details.reference())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "USER_PROOF_MISMATCH", "The user proof is for another case");
        }
        roles.require(element(task), actor, !"workbench".equals(proof.application()));
        Task current = boundTask(request);
        tasks.eligibleServiceCompleter(current, actor);
        long revision = requireRevision(current, request);

        if (previous == null) {
            String insert = """
                    INSERT INTO application.service_task_authorization
                        (command_id,caller_service,task_id,revision,human_actor,request_hash,proof_jti,created_at)
                    VALUES (?,?,?,?,?,?,?,CURRENT_TIMESTAMP)
                    """;
            int inserted;
            try {
                inserted = jdbc.update(postgres() ? insert + " ON CONFLICT (command_id) DO NOTHING" : insert,
                        command, caller, current.getId(), revision, actor, hash, proof.jti());
            } catch (org.springframework.dao.DuplicateKeyException concurrent) {
                inserted = 0;
            }
            if (inserted == 0) {
                previous = authorization(command);
                if (!hash.equals(previous.hash())) throw replayConflict();
            }
        }
        if (previous == null || !proof.jti().equals(previous.proofJti())) proofs.consume(proof);
        return new DelegatedTaskDtos.AuthorizationResponse(true, command.toString(), revision);
    }

    @Transactional
    public DelegatedTaskDtos.CompletionResponse complete(DelegatedTaskDtos.CompletionRequest request,
                                                         String serviceCaller, ServiceOperationTrust trust, String traceId) {
        var binding = request == null ? null : request.authorization();
        UUID command = validateRequest(binding);
        String hash = hash(binding, serviceCaller, request.variables());
        var previous = jdbc.query("SELECT request_hash,task_id,process_instance_id,revision,caller_service FROM application.delegated_task_command WHERE command_id=?",
                (rs, row) -> new Previous(rs.getString("request_hash"), rs.getString("task_id"),
                        rs.getString("process_instance_id"), rs.getLong("revision"), rs.getString("caller_service")), command).stream().findFirst().orElse(null);
        if (previous != null) {
            if (!serviceCaller.equals(previous.caller()) || !MessageDigest.isEqual(previous.hash().getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8)))
                throw conflict("COMMAND_REPLAY_CONFLICT", "The command id was already used with different content or caller");
            return new DelegatedTaskDtos.CompletionResponse("ALREADY_COMPLETED", command.toString(), previous.taskId(),
                    previous.processId(), previous.revision());
        }
        var authorized = authorization(command);
        if (authorized == null || !hash(binding, serviceCaller, null).equals(authorized.hash())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "COMMAND_NOT_AUTHORIZED", "Authorize this task command before completing it");
        }
        Task task = boundTask(binding);
        long revision = requireRevision(task, binding);
        requireOwner(task, serviceCaller, trust, request.caseReference(), request.caseNumber());
        String actor = request.humanActor().trim();
        roles.require(element(task), actor);
        Map<String, Object> variables = tasks.isGroupVote(task) ? request.variables() : checkedVariables(task, request.variables());
        String verifiedCompleter = tasks.completeForService(task.getId(), variables, actor, traceId, current -> requireRevision(current, binding));
        var context = contexts.resolve(task.getProcessInstanceId());
        audit.record(context, "TASK_COMPLETION_DELEGATED", task.getTaskDefinitionKey(), task.getId(), serviceCaller,
                "SERVICE", "COMPLETED", traceId, "Service-delegated task completion",
                Map.of("humanActor", actor, "commandId", command.toString(), "userProofJti", authorized.proofJti()));
        try {
            jdbc.update("INSERT INTO application.delegated_task_command(command_id,request_hash,caller_service,case_reference,case_number,task_id,task_definition_key,process_instance_id,revision,created_at,verified_completer) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    command, hash, serviceCaller, request.caseReference(), request.caseNumber(), task.getId(), task.getTaskDefinitionKey(), task.getProcessInstanceId(), revision, java.sql.Timestamp.from(Instant.now()), verifiedCompleter);
        } catch (org.springframework.dao.DuplicateKeyException replay) {
            throw conflict("COMMAND_REPLAY_CONFLICT", "The command was concurrently submitted");
        }
        return new DelegatedTaskDtos.CompletionResponse("COMPLETED", command.toString(), task.getId(),
                task.getProcessInstanceId(), revision);
    }

    private static UUID validateRequest(DelegatedTaskDtos.AuthorizationRequest request) {
        if (request == null || blank(request.taskId()) || blank(request.processInstanceId()) || blank(request.taskDefinitionKey())
                || blank(request.caseReference()) || blank(request.commandId()) || blank(request.humanActor())
                || request.expectedRevision() == null) throw invalid("task, process, reference, command, actor and revision are required");
        try { return UUID.fromString(request.commandId()); }
        catch (IllegalArgumentException invalid) { throw invalid("commandId must be a UUID"); }
    }

    private Task boundTask(DelegatedTaskDtos.AuthorizationRequest request) {
        Task task = find(request.processInstanceId(), request.taskDefinitionKey(), request.taskId());
        if (!task.getId().equals(request.taskId())) {
            throw conflict("TASK_OCCURRENCE_CONFLICT", "The task occurrence changed; refresh before completing");
        }
        validateBinding(task, request.caseReference(), request.caseNumber());
        return task;
    }

    private long requireRevision(Task task, DelegatedTaskDtos.AuthorizationRequest request) {
        long revision = revision(task);
        if (revision != request.expectedRevision()) {
            throw conflict("TASK_REVISION_CONFLICT", "The task occurrence changed; refresh before completing");
        }
        return revision;
    }

    private Authorization authorization(UUID command) {
        return jdbc.query("""
                SELECT request_hash, proof_jti FROM application.service_task_authorization WHERE command_id=?
                """, (rs, row) -> new Authorization(rs.getString(1), rs.getString(2)), command)
                .stream().findFirst().orElse(null);
    }

    private static ApiException replayConflict() {
        return conflict("COMMAND_REPLAY_CONFLICT", "The command id was already used with different content or caller");
    }

    private Task find(String processId, String taskKey, String taskId) {
        var found = taskService.createTaskQuery().active().processInstanceId(processId).taskDefinitionKey(taskKey).list();
        if (found.size() > 1 && taskId != null && found.stream().allMatch(tasks::isGroupVote)) {
            found = found.stream().filter(task -> taskId.equals(task.getId())).toList();
        }
        if (found.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "TASK_NOT_WAITING", "The task is not waiting");
        if (found.size() != 1) throw conflict("TASK_OCCURRENCE_AMBIGUOUS", "More than one matching task is waiting");
        return found.getFirst();
    }

    private HistoricProcessInstance validateBinding(Task task, String caseReference, String caseNumber) {
        String root = contexts.resolve(task.getProcessInstanceId()).rootProcessInstanceId();
        HistoricProcessInstance process = history.createHistoricProcessInstanceQuery().processInstanceId(root).singleResult();
        if (process == null || !"CASE".equals(process.getReferenceType())
                || !String.valueOf(process.getReferenceId()).equals(caseReference)
                || (caseNumber != null && !caseNumber.isBlank() && !caseNumber.equals(process.getBusinessKey()))) {
            throw new ApiException(HttpStatus.CONFLICT, "TASK_CASE_MISMATCH", "The task is not bound to the declared case");
        }
        return process;
    }

    private void requireOwner(Task task, String serviceCaller, ServiceOperationTrust trust,
                                                String caseReference, String caseNumber) {
        var origin = caseOrigin.of(task.getProcessInstanceId());
        String recordedSource = origin.classified() ? null : lookupOrigin(caseReference, caseNumber).source();
        requireOwner(task, serviceCaller, trust, origin, recordedSource);
    }

    private void requireOwner(Task task, String serviceCaller, ServiceOperationTrust trust,
                              CaseOrigin.Origin origin, String recordedSource) {
        FlowElement element = element(task);
        String delegated = element == null ? null : element.getAttributeValue(WorkflowBpmnService.APP_NS, "delegatedService");
        trust.authorize(serviceCaller, origin, delegated, recordedSource);
    }

    private com.uobkh.workflowplatform.groupvoting.CaseCreatorClient.ExternalOrigin lookupOrigin(
            String caseReference, String caseNumber) {
        try {
            var origin = cases.origin(caseReference, caseNumber);
            if (origin != null) return origin;
        } catch (RuntimeException unavailable) {
            // Case API is authoritative for cases without a trusted start snapshot.
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "SERVICE_NOT_ALLOWED", "The case origin could not be verified");
    }

    private FlowElement element(Task task) {
        return repository.getBpmnModel(task.getProcessDefinitionId()).getFlowElement(task.getTaskDefinitionKey());
    }

    private DelegatedTaskDtos.Occurrence occurrence(Task task, String reference, String number) {
        return new DelegatedTaskDtos.Occurrence(task.getId(), task.getProcessInstanceId(), task.getTaskDefinitionKey(),
                revision(task), reference, number == null ? validateBinding(task, reference, null).getBusinessKey() : number, task.getAssignee());
    }
    private long revision(Task task) {
        java.sql.Timestamp created = java.sql.Timestamp.from(task.getCreateTime().toInstant());
        // PostgreSQL: concurrent callers race on the unique key without aborting the transaction. H2 (tests) has no
        // ON CONFLICT outside PostgreSQL mode.
        if (postgres()) jdbc.update("INSERT INTO application.delegated_task_occurrence(task_id,process_instance_id,task_definition_key,created_at) VALUES(?,?,?,?) ON CONFLICT (task_id,created_at) DO NOTHING",
                task.getId(), task.getProcessInstanceId(), task.getTaskDefinitionKey(), created);
        else jdbc.update("INSERT INTO application.delegated_task_occurrence(task_id,process_instance_id,task_definition_key,created_at) SELECT ?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM application.delegated_task_occurrence WHERE task_id=? AND created_at=?)",
                task.getId(), task.getProcessInstanceId(), task.getTaskDefinitionKey(), created, task.getId(), created);
        return jdbc.queryForObject("""
                SELECT occurrence_revision + (SELECT COUNT(*) FROM application.execution_audit_event
                    WHERE process_instance_id=? AND task_id=? AND event_type IN ('TASK_ASSIGNED','TASK_CLAIMED','TASK_DELEGATED','TASK_RETURNED'))
                FROM application.delegated_task_occurrence WHERE task_id=? AND created_at=?
                """, Long.class, task.getProcessInstanceId(), task.getId(), task.getId(), created);
    }

    private Map<String, Object> checkedVariables(Task task, Map<String, Object> variables) {
        if (variables == null || variables.size() > 50) throw invalid("At most 50 output variables are allowed");
        CaseOrigin.rejectVariables(variables);
        FlowElement element = element(task);
        String declared = element == null ? null : element.getAttributeValue(WorkflowBpmnService.APP_NS, "delegatedOutputVariables");
        Set<String> allowed = declared == null ? Set.of() : java.util.Arrays.stream(declared.split(","))
                .map(String::strip).filter(v -> !v.isBlank()).collect(java.util.stream.Collectors.toSet());
        for (String name : variables.keySet()) {
            if (!name.matches("[A-Za-z_][A-Za-z0-9_]{0,63}") || RESERVED.contains(name) || !allowed.contains(name))
                throw invalid("Variable is not declared for this delegated task: " + name);
            Object value = variables.get(name);
            if (!(value == null || value instanceof String || value instanceof Number || value instanceof Boolean))
                throw invalid("Delegated output variables must be scalar");
        }
        return Map.copyOf(new LinkedHashMap<>(variables));
    }
    private String hash(DelegatedTaskDtos.AuthorizationRequest request, String caller, Map<String, Object> variables) {
        try {
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("caller", caller); canonical.put("taskId", request.taskId());
            canonical.put("processInstanceId", request.processInstanceId()); canonical.put("taskDefinitionKey", request.taskDefinitionKey());
            canonical.put("caseReference", request.caseReference()); canonical.put("caseNumber", request.caseNumber());
            canonical.put("expectedRevision", request.expectedRevision()); canonical.put("humanActor", variables == null ? request.humanActor().trim() : request.humanActor());
            if (variables != null) canonical.put("variables", new TreeMap<>(variables));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(canonical)));
        } catch (JsonProcessingException | java.security.NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
    private boolean postgres() {
        return Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>)
                connection -> connection.getMetaData().getDatabaseProductName().equals("PostgreSQL")));
    }
    private static boolean blank(String v) { return v == null || v.isBlank(); }
    private static ApiException invalid(String m) { return new ApiException(HttpStatus.BAD_REQUEST, "DELEGATED_TASK_INVALID", m); }
    private static ApiException conflict(String code, String m) { return new ApiException(HttpStatus.CONFLICT, code, m); }
    private record Authorization(String hash, String proofJti) { }
    private record Previous(String hash, String taskId, String processId, long revision, String caller) { }
    private record CommandRow(String commandId, String taskId, String taskKey, String processId, long revision,
                              String caseReference, String caseNumber) { }
}
