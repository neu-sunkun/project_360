package com.uobkh.caseapi.casehandling;

import com.uobkh.caseapi.access.CaseAccess;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.casehandling.CaseDtos.CasePageResponse;
import com.uobkh.caseapi.casehandling.CaseDtos.CaseResponse;
import com.uobkh.caseapi.casehandling.CaseDtos.CreateCaseRequest;
import com.uobkh.caseapi.casehandling.CaseDtos.WorkflowAssociationResponse;
import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import com.uobkh.caseapi.workflow.WorkflowServiceClient.StartedWorkflow;
import com.uobkh.caseapi.workflow.WorkflowServiceClient.WorkflowServiceUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Collections;
import java.util.stream.Collectors;

@Service
public class CaseService {
    private final JdbcTemplate jdbc;
    private final CaseNumberAllocator numbers;
    private final WorkflowServiceClient workflows;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate transactions;
    @org.springframework.beans.factory.annotation.Autowired
    private CaseAccess access;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.caseapi.live.CaseChangeStore liveChanges;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.caseapi.live.CaseResultNotifications creatorResults;

    public CaseService(JdbcTemplate jdbc, CaseNumberAllocator numbers, WorkflowServiceClient workflows,
                       ObjectMapper objectMapper, Clock clock, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.numbers = numbers;
        this.workflows = workflows;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.transactions = transactions;
    }

    public CaseResponse create(CreateCaseRequest request, String actor) {
        CaseResponse pending = transactions.execute(status -> createPending(request, actor, null, null, null));
        if (pending == null) throw new IllegalStateException("Case transaction returned no result");
        return startWorkflow(pending.id(), actor);
    }

    /** {@code created} is false when the external item already had a case: that case is returned unchanged. */
    public record ExternalCase(CaseResponse item, boolean created) { }

    /**
     * Opens a case for an external item through the normal create path, once: a repeat for the same
     * {@code source}/{@code reference}, including one racing the first, returns the existing case without starting
     * another workflow. A start that failed stays pending with its error, for the existing retry route; it is never
     * retried implicitly, because a start whose response was lost may already have created a process.
     */
    public ExternalCase createForExternal(String source, String reference, String applicationName,
                                          CreateCaseRequest request, String actor) {
        CaseResponse existing = findExternal(source, reference);
        if (existing != null) {
            if (!existing.requestTypeCode().equals(request.requestTypeCode()) || !externalOrigin(existing.id()).matches(applicationName)) {
                throw new ApiException(HttpStatus.CONFLICT, "EXTERNAL_REFERENCE_REUSED",
                        "The external reference already belongs to another request type or application");
            }
            // The workflow start itself is idempotent on the CASE origin reference. Reissue the same stable command
            // to reconcile a response lost after Workflow Service committed; it cannot create a second process.
            if (existing.workflow() != null && existing.workflow().workflowInstanceId() == null
                    && ("PENDING_START".equals(existing.workflow().status()) || "FAILED".equals(existing.workflow().status()))) {
                return new ExternalCase(startWorkflow(existing.id(), actor), false);
            }
            return new ExternalCase(existing, false);
        }
        CaseResponse pending;
        try {
            pending = transactions.execute(status -> createPending(request, actor, source, reference, applicationName));
        } catch (org.springframework.dao.DuplicateKeyException concurrent) {
            CaseResponse winner = findExternal(source, reference);
            if (winner == null) throw concurrent;
            if (!winner.requestTypeCode().equals(request.requestTypeCode()) || !externalOrigin(winner.id()).matches(applicationName)) {
                throw new ApiException(HttpStatus.CONFLICT, "EXTERNAL_REFERENCE_REUSED",
                        "The external reference already belongs to another request type or application");
            }
            if (winner.workflow() != null && winner.workflow().workflowInstanceId() == null
                    && ("PENDING_START".equals(winner.workflow().status()) || "FAILED".equals(winner.workflow().status()))) {
                return new ExternalCase(startWorkflow(winner.id(), actor), false);
            }
            return new ExternalCase(winner, false);
        }
        if (pending == null) throw new IllegalStateException("Case transaction returned no result");
        return new ExternalCase(startWorkflow(pending.id(), actor), true);
    }

    public CaseResponse findExternal(String source, String reference) {
        List<CaseResponse> found = jdbc.query(BASE_SELECT + " WHERE c.external_source=? AND c.external_ref=?",
                (rs, row) -> map(rs), source, reference);
        return found.isEmpty() ? null : found.getFirst();
    }

    /**
     * Workflow Service's UPDATE_CASE_STATUS, on the private service route. The process must be the case's own: the
     * bound process, or, before Case API has recorded the start response, a process started with this case's number
     * (which is then bound). A finished case (COMPLETED, REJECTED, CANCELLED, RETURNED) can only be repeated, never
     * reopened; SUBMITTED is never set by a workflow. A repeat of the current state is acknowledged without a new
     * history row or result notification.
     */
    public CaseResponse updateWorkflowStatusFromWorkflow(long caseId, CaseDtos.ServiceWorkflowStatusRequest request,
                                                         String actor) {
        transactions.executeWithoutResult(status -> {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT c.status, c.current_step, c.case_number, cw.id workflow_id, cw.workflow_instance_id,
                           cw.workflow_status
                    FROM business_case c
                    JOIN LATERAL (SELECT * FROM case_workflow association WHERE association.case_id=c.id
                                  ORDER BY association.id DESC LIMIT 1) cw ON TRUE
                    WHERE c.id=? FOR UPDATE OF c
                    """, caseId);
            if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "CASE_NOT_FOUND", "Case was not found");
            Map<String, Object> current = rows.getFirst();
            String bound = (String) current.get("workflow_instance_id");
            String process = request.workflowInstanceId().trim();
            boolean ours = bound != null ? bound.equals(process)
                    : Objects.equals(current.get("case_number"), blankToNull(request.businessKey()));
            if (!ours) throw new ApiException(HttpStatus.CONFLICT, "CASE_PROCESS_MISMATCH",
                    "The workflow instance is not the one bound to this case");
            String from = (String) current.get("status");
            String to = request.businessStatus();
            LifecyclePolicy policy = lifecyclePolicy(caseId);
            if (!policy.allowed().contains(to)) throw new ApiException(HttpStatus.CONFLICT, "CASE_STATUS_NOT_ALLOWED",
                    "The request type lifecycle does not allow status " + to);
            String step = blankToNull(request.currentStep());
            if (to.equals(from) && Objects.equals(step, current.get("current_step"))
                    && request.workflowStatus().equals(current.get("workflow_status")) && bound != null) {
                return;
            }
            if (policy.terminal().contains(from) && !to.equals(from)) {
                throw new ApiException(HttpStatus.CONFLICT, "CASE_STATUS_TRANSITION_NOT_ALLOWED",
                        "A " + from + " case cannot change to " + to);
            }
            Instant now = clock.instant();
            jdbc.update("UPDATE business_case SET status=?, current_step=?, updated_at=? WHERE id=?",
                    to, step, Timestamp.from(now), caseId);
            jdbc.update("""
                    UPDATE case_workflow SET workflow_status=?, workflow_instance_id=?,
                        completed_at=CASE WHEN ?='COMPLETED' THEN COALESCE(completed_at, ?) ELSE completed_at END,
                        updated_at=? WHERE id=?
                    """, request.workflowStatus(), process, request.workflowStatus(), Timestamp.from(now),
                    Timestamp.from(now), current.get("workflow_id"));
            if (!to.equals(from) || !request.workflowStatus().equals(current.get("workflow_status"))) {
                history(caseId, to, request.workflowStatus(), actor, now, "Status updated by Workflow Service");
            }
        });
        return get(caseId);
    }

    public CaseResponse retryWorkflow(long caseId, String actor) {
        CaseResponse current = get(caseId);
        if (!current.workflow().status().equals("PENDING_START") && !current.workflow().status().equals("FAILED")) {
            throw new ApiException(HttpStatus.CONFLICT, "WORKFLOW_ALREADY_STARTED",
                    "The case workflow has already started");
        }
        return startWorkflow(caseId, actor);
    }

    public CaseResponse retryFailedExecution(long caseId, java.util.UUID failureId, String actor, String credential) {
        CaseResponse current = get(caseId);
        // A resolved start can be replayed after a lost HTTP response; Workflow Service returns the original recovery result.
        if (current.workflow().workflowInstanceId() != null)
            throw new ApiException(HttpStatus.CONFLICT, "WORKFLOW_ALREADY_STARTED", "The case workflow has already started");
        return startWorkflow(caseId, actor, failureId, credential);
    }

    public List<CaseResponse> listAll() {
        var conditions=new ArrayList<String>();var arguments=new ArrayList<Object>();
        scopeFilter(conditions,arguments);
        if(conditions.isEmpty())return jdbc.query(BASE_SELECT+" ORDER BY c.created_at DESC, c.id DESC",(rs,row)->map(rs));
        return jdbc.query(BASE_SELECT +(conditions.isEmpty()?"":" WHERE "+String.join(" AND ",conditions))+ " ORDER BY c.created_at DESC, c.id DESC", (rs, row) -> map(rs),arguments.toArray());
    }

    private void scopeFilter(List<String> conditions,List<Object> arguments){
        var scope=access.scope();
        if(!scope.all())conditions.add(CaseAccess.predicate(scope,arguments));
    }

    public CasePageResponse list(int page, int size) {
        return list(page, size, "");
    }

    public CasePageResponse list(int page, int size, String search) {
        return list(page, size, search, null, null);
    }

    public CasePageResponse list(int page, int size, String search, LocalDate createdFrom, LocalDate createdTo) {
        if ((createdFrom != null && (createdFrom.getYear() < 1 || createdFrom.getYear() > 9999))
                || (createdTo != null && (createdTo.getYear() < 1 || createdTo.getYear() > 9999))
                || (createdFrom != null && createdTo != null && createdFrom.isAfter(createdTo))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CREATED_DATE_RANGE",
                    "Please select a valid created date range. The start date must be on or before the end date.");
        }
        String term = search == null ? "" : search.trim();
        List<String> conditions = new ArrayList<>();
        List<Object> arguments = new ArrayList<>();
        scopeFilter(conditions,arguments);
        if (!term.isEmpty()) {
            conditions.add("strpos(lower(concat_ws(' ', c.case_number, rt.name, rt.code, c.status, c.created_by)), lower(?)) > 0");
            arguments.add(term);
        }
        if (createdFrom != null) {
            conditions.add("c.created_at >= ?");
            arguments.add(Timestamp.from(createdFrom.atStartOfDay(CASE_SEARCH_ZONE).toInstant()));
        }
        if (createdTo != null) {
            conditions.add("c.created_at < ?");
            arguments.add(Timestamp.from(createdTo.plusDays(1).atStartOfDay(CASE_SEARCH_ZONE).toInstant()));
        }
        String filter = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        long totalElements = Objects.requireNonNullElse(
                conditions.isEmpty() ? jdbc.queryForObject("SELECT COUNT(*) FROM business_case", Long.class)
                        : jdbc.queryForObject("SELECT COUNT(*) " + BASE_SELECT.substring(BASE_SELECT.indexOf("FROM business_case")) + filter,
                                Long.class, arguments.toArray()), 0L);
        long offset = Math.multiplyExact((long) page, size);
        arguments.add(size);
        arguments.add(offset);
        List<CaseResponse> items = jdbc.query(
                BASE_SELECT + filter + " ORDER BY c.created_at DESC, c.id DESC LIMIT ? OFFSET ?",
                (rs, row) -> map(rs), arguments.toArray());
        int totalPages = totalElements == 0
                ? 0
                : Math.toIntExact(((totalElements - 1) / size) + 1);
        return new CasePageResponse(items, page, size, totalElements, totalPages,
                page == 0, totalPages == 0 || page >= totalPages - 1);
    }

    public CaseResponse synchronizeWorkflow(long caseId, String actor) {
        CaseResponse current = get(caseId);
        String processInstanceId = current.workflow().workflowInstanceId();
        if (processInstanceId == null || processInstanceId.isBlank()) {
            return current;
        }

        WorkflowStateProjection.Projection projection;
        try {
            projection = WorkflowStateProjection.from(current.status(), workflows.runtime(processInstanceId), lifecyclePolicy(caseId));
        } catch (WorkflowServiceUnavailableException exception) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WORKFLOW_STATUS_UNAVAILABLE",
                    "The current workflow status could not be loaded");
        }
        if (Objects.equals(current.status(), projection.businessStatus())
                && Objects.equals(current.workflow().status(), projection.workflowStatus())
                && Objects.equals(current.workflow().lastError(), projection.lastError())
                && Objects.equals(current.currentStep(), projection.currentStep())) {
            return current;
        }

        transactions.executeWithoutResult(status -> {
            Instant latest = jdbc.queryForObject("SELECT updated_at FROM business_case WHERE id=? FOR UPDATE",
                    (rs, row) -> rs.getTimestamp(1).toInstant(), caseId);
            if (!Objects.equals(latest, current.updatedAt())) return;
            Instant now = clock.instant();
            jdbc.update("UPDATE business_case SET status=?, current_step=?, updated_at=? WHERE id=?",
                    projection.businessStatus(), blankToNull(projection.currentStep()), Timestamp.from(now), caseId);
            jdbc.update("""
                    UPDATE case_workflow SET workflow_status=?, last_error=?,
                        completed_at=CASE WHEN ?='COMPLETED' THEN COALESCE(completed_at, ?) ELSE completed_at END,
                        updated_at=? WHERE id=(SELECT id FROM case_workflow WHERE case_id=? ORDER BY id DESC LIMIT 1)
                    """, projection.workflowStatus(), projection.lastError(), projection.workflowStatus(), Timestamp.from(now),
                    Timestamp.from(now), caseId);
            history(caseId, projection.businessStatus(), projection.workflowStatus(), actor, now,
                    "Status synchronized from Workflow Service");
        });
        return get(caseId);
    }

    public CaseResponse getVisible(long id) {
        return getVisible(id, access.scope());
    }

    public CaseResponse getVisible(long id, CaseAccess.Scope scope) {
        List<Object> arguments = new ArrayList<>();
        arguments.add(id);
        List<CaseResponse> result = jdbc.query(BASE_SELECT + " WHERE c.id=? AND " + CaseAccess.predicate(scope,arguments),
                (rs, row) -> map(rs), arguments.toArray());
        if (result.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "CASE_NOT_FOUND", "Case not found");
        return result.getFirst();
    }

    public void requireCommandVisibility(long id) {
        var scope = access.scope();
        getVisible(id, scope.reading(false));
    }

    public CaseResponse synchronizeVisibleWorkflow(long id, String actor) {
        var scope = access.scope();
        var item = getVisible(id,scope.reading(true));
        var arguments = new ArrayList<Object>();
        arguments.add(id);
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM business_case c WHERE c.id=? AND "
                        + CaseAccess.predicate(scope.reading(false),arguments)+")",
                Boolean.class,arguments.toArray())) ? synchronizeWorkflow(id,actor) : item;
    }

    public CaseResponse get(long id) {
        List<CaseResponse> result = jdbc.query(BASE_SELECT + " WHERE c.id=?", (rs, row) -> map(rs), id);
        if (result.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "CASE_NOT_FOUND", "Case was not found");
        return result.getFirst();
    }

    private CaseResponse createPending(CreateCaseRequest request, String actor, String externalSource,
                                       String externalRef, String applicationName) {
        LocalDate today = LocalDate.now(clock);
        List<RouteAndScheme> routes = jdbc.query("""
                SELECT rt.id request_type_id, rt.code, rt.name, rt.workflow_definition_key, rt.payload_fields,
                       ns.id scheme_id, ns.version_number, ns.prefix
                FROM request_type rt
                JOIN numbering_scheme ns ON ns.request_type_id=rt.id
                WHERE rt.code=? AND rt.active=TRUE
                  AND ns.effective_from <= ?
                  AND (ns.effective_to IS NULL OR ns.effective_to >= ?)
                """, (rs, row) -> new RouteAndScheme(rs.getLong("request_type_id"), rs.getString("code"),
                        rs.getString("name"), rs.getString("workflow_definition_key"),
                        rs.getLong("scheme_id"), rs.getInt("version_number"), rs.getString("prefix"),
                        CasePayloadFields.read(objectMapper, rs.getString("payload_fields"))),
                request.requestTypeCode(), today, today);
        if (routes.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "REQUEST_TYPE_NOT_EFFECTIVE",
                "The request type has no effective numbering configuration");
        if (routes.size() > 1) throw new ApiException(HttpStatus.CONFLICT, "NUMBERING_SCHEME_AMBIGUOUS",
                "More than one numbering scheme is effective for the request type");

        RouteAndScheme route = routes.getFirst();
        Map<String, Object> data = request.payload() == null ? Map.of() : request.payload();
        List<String> undefined = data.keySet().stream()
                .filter(field -> CasePayloadFields.reservedVariable(field) || !route.payloadFields().contains(field))
                .limit(6).toList();
        if (!undefined.isEmpty()) {
            String names = undefined.stream().limit(5)
                    .map(field -> field.isEmpty() ? "\"\"" : abbreviate(field, 64).replaceAll("[\\p{C}]", "?"))
                    .collect(Collectors.joining(", "));
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNDEFINED_CASE_FIELD",
                    "Undefined case fields: " + names + (undefined.size() > 5 ? ", …" : ""));
        }
        String payload = writeJson(data);
        Instant now = clock.instant();
        String caseNumber = numbers.next(route.schemeId(), route.prefix(), today, now);
        Long caseId = jdbc.queryForObject("""
                INSERT INTO business_case(case_number, request_type_id, numbering_scheme_id,
                    numbering_scheme_version, status, payload, created_by, created_at, updated_at,
                    external_source, external_ref, external_application)
                VALUES (?, ?, ?, ?, 'SUBMITTED', CAST(? AS jsonb), ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, caseNumber, route.requestTypeId(), route.schemeId(), route.schemeVersion(),
                payload, actor, Timestamp.from(now), Timestamp.from(now), externalSource, externalRef, applicationName);
        jdbc.update("""
                INSERT INTO case_workflow(case_id, workflow_definition_key, workflow_status, updated_at)
                VALUES (?, ?, 'PENDING_START', ?)
                """, caseId, route.workflowKey(), Timestamp.from(now));
        history(caseId, "SUBMITTED", "PENDING_START", actor, now, "Case created; workflow start pending");
        return get(caseId);
    }

    private CaseResponse startWorkflow(long caseId, String actor) {
        return startWorkflow(caseId, actor, null, null);
    }

    private CaseResponse startWorkflow(long caseId, String actor, java.util.UUID failureId, String credential) {
        CaseResponse current = get(caseId);
        List<String> fields = CasePayloadFields.read(objectMapper, jdbc.queryForObject(
                "SELECT payload_fields FROM request_type WHERE id=?", String.class, current.requestTypeId()));
        Map<String, Object> variables = new LinkedHashMap<>();
        for (String field : fields) {
            if (!CasePayloadFields.reservedVariable(field) && current.payload().containsKey(field)) {
                variables.put(field, current.payload().get(field));
            }
        }
        var origin = externalOrigin(caseId);
        if (origin.source() != null) {
            variables.put("caseSource", origin.source());
            variables.put("caseApplication", origin.application() == null ? origin.source() : origin.application());
        }
        variables.put("caseId", current.id());
        variables.put("caseNumber", current.caseNumber());
        variables.put("requestType", current.requestTypeCode());
        try {
            StartedWorkflow started = failureId == null ? workflows.start(current.workflow().workflowDefinitionKey(),
                    current.caseNumber(), current.id(), variables) : workflows.restartFailure(failureId,
                    current.workflow().workflowDefinitionKey(), current.caseNumber(), current.id(), variables, actor, credential);
            if (started == null) throw new WorkflowServiceUnavailableException("Workflow Service returned no response", null);
            transactions.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT id FROM business_case WHERE id=? FOR UPDATE",Long.class,caseId);
                Instant now = clock.instant();
                boolean completed = "COMPLETED".equalsIgnoreCase(started.status());
                String workflowStatus = completed ? "COMPLETED" : "RUNNING";
                String caseStatus = completed ? "COMPLETED" : "IN_PROGRESS";
                jdbc.update("""
                        UPDATE case_workflow SET workflow_definition_version=?, workflow_instance_id=?,
                            workflow_status=?, last_error=NULL, started_at=?, completed_at=?, updated_at=?
                        WHERE id=(SELECT id FROM case_workflow WHERE case_id=? ORDER BY id DESC LIMIT 1)
                        """, started.workflowVersion(), started.processInstanceId(), workflowStatus, Timestamp.from(now),
                        completed ? Timestamp.from(now) : null, Timestamp.from(now), caseId);
                jdbc.update("UPDATE business_case SET status=?, updated_at=? WHERE id=?", caseStatus, Timestamp.from(now), caseId);
                history(caseId, caseStatus, workflowStatus, actor, now,
                        completed ? "Workflow instance completed during start" : "Workflow instance started");
            });
        } catch (WorkflowServiceUnavailableException exception) {
            transactions.executeWithoutResult(status -> {
                Instant now = clock.instant();
                jdbc.update("UPDATE case_workflow SET workflow_status='PENDING_START', last_error=?, updated_at=? WHERE case_id=?",
                        abbreviate(exception.getMessage(), 2000), Timestamp.from(now), caseId);
                history(caseId, "SUBMITTED", "PENDING_START", actor, now, "Workflow start failed; retry is available");
            });
        }
        return get(caseId);
    }

    public ExternalOrigin externalOrigin(long caseId) {
        return jdbc.query("SELECT external_source, external_application, external_ref, case_number FROM business_case WHERE id=?",
                (rs, row) -> new ExternalOrigin(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)), caseId)
                .stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CASE_NOT_FOUND", "Case was not found"));
    }

    public record ExternalOrigin(String source, String application, String reference, String caseNumber) {
        boolean matches(String applicationName) {
            return application == null || application.equals(applicationName);
        }
    }

    private CaseResponse map(ResultSet rs) throws SQLException {
        return new CaseResponse(rs.getLong("case_id"), rs.getString("case_number"),
                rs.getLong("request_type_id"), rs.getString("request_type_code"), rs.getString("request_type_name"),
                rs.getLong("numbering_scheme_id"), rs.getInt("numbering_scheme_version"),
                rs.getString("case_status"), rs.getString("current_step"), readJson(rs.getString("payload")),
                new WorkflowAssociationResponse(rs.getString("workflow_definition_key"),
                        nullableInteger(rs, "workflow_definition_version"), rs.getString("workflow_instance_id"),
                        rs.getString("workflow_status"), rs.getString("last_error"),
                        rs.getTimestamp("started_at") == null ? null : rs.getTimestamp("started_at").toInstant()),
                rs.getString("created_by"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private Map<String, Object> readJson(String json) {
        try { return objectMapper.readValue(json, new TypeReference<>() { }); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("Stored case payload is invalid", exception); }
    }

    private String writeJson(Map<String, Object> payload) {
        try { return objectMapper.writeValueAsString(payload); }
        catch (JsonProcessingException exception) { throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAYLOAD", "Case payload is not valid JSON"); }
    }

    private void history(long caseId, String caseStatus, String workflowStatus, String actor,
                         Instant now, String note) {
        if (creatorResults != null) creatorResults.capture(caseId, caseStatus);
        jdbc.update("""
                INSERT INTO case_status_history(case_id, status, workflow_status, changed_by, changed_at, note)
                VALUES (?, ?, ?, ?, ?, ?)
                """, caseId, caseStatus, workflowStatus, actor, Timestamp.from(now), note);
        if (liveChanges != null) liveChanges.record(caseId);
    }

    private static Integer nullableInteger(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static String abbreviate(String value, int max) {
        if (value == null) return "Workflow Service call failed";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private LifecyclePolicy lifecyclePolicy(long caseId) {
        String policy = jdbc.query("SELECT ns.lifecycle_policy::text FROM business_case c JOIN numbering_scheme ns ON ns.id=c.numbering_scheme_id WHERE c.id=?",
                rs -> rs.next() ? rs.getString(1) : null, caseId);
        if (policy == null) return LifecyclePolicy.defaults();
        try { return LifecyclePolicy.from(objectMapper.readTree(policy)); }
        catch (JsonProcessingException invalid) { return LifecyclePolicy.defaults(); }
    }

    private static final ZoneId CASE_SEARCH_ZONE = ZoneId.of("Asia/Singapore");

    private static final String BASE_SELECT = """
            SELECT c.id case_id, c.case_number, c.request_type_id, rt.code request_type_code,
                   rt.name request_type_name, c.numbering_scheme_id, c.numbering_scheme_version,
                   c.status case_status, c.current_step, c.payload::text payload, c.created_by,
                   c.created_at, c.updated_at, cw.workflow_definition_key,
                   cw.workflow_definition_version, cw.workflow_instance_id,
                   cw.workflow_status, cw.last_error, cw.started_at
            FROM business_case c
            JOIN request_type rt ON rt.id=c.request_type_id
            JOIN LATERAL (
                SELECT * FROM case_workflow association
                WHERE association.case_id=c.id
                ORDER BY association.id DESC
                LIMIT 1
            ) cw ON TRUE
            """;

    private record RouteAndScheme(long requestTypeId, String requestTypeCode, String requestTypeName,
                                  String workflowKey, long schemeId, int schemeVersion, String prefix,
                                  List<String> payloadFields) { }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
