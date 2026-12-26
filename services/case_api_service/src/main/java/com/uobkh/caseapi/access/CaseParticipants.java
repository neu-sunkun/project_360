package com.uobkh.caseapi.access;

import com.fasterxml.jackson.databind.JsonNode;
import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.live.CaseChangeStore;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CaseParticipants {
    private static final String UUID = "[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}";
    private static final Pattern ACTOR = Pattern.compile("entra-" + UUID + "-" + UUID);
    private static final Pattern GROUP = Pattern.compile("(?:rbac-" + UUID + "|" + UUID + "|entra-group-" + UUID + "-" + UUID + ")");
    private static final Pattern TASK = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Set<String> USER_ROLES = Set.of("ASSIGNEE", "CANDIDATE", "DELEGATOR", "DELEGATE", "COMPLETED_BY");

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CaseParticipants.class);
    private final JdbcTemplate db;
    private final Clock clock;
    private final CaseChangeStore changes;

    public CaseParticipants(JdbcTemplate db, Clock clock, CaseChangeStore changes) {
        this.db = db;
        this.clock = clock;
        this.changes = changes;
    }

    public static boolean isActor(String actor) {
        return actor != null && ACTOR.matcher(actor).matches();
    }

    static Set<String> groups(WorkbenchRbac.Context context) {
        if (!isActor(context.actor())) return Set.of();
        Set<String> groups = new TreeSet<>();
        for (var group : context.groups()) {
            String rbac = "rbac-" + Objects.toString(group.get("id"), "");
            if (GROUP.matcher(rbac).matches()) groups.add(rbac);
            if (group.get("entra_object_id") instanceof String id && id.matches(UUID)) {
                groups.add(id);
                groups.add("entra-group-" + context.actor().substring(6, 42) + "-" + id);
            }
        }
        return groups;
    }

    static String predicate(String actor, Set<String> groups, List<Object> args) {
        if (!isActor(actor)) return "FALSE";
        args.add(actor);
        String principals = "(p.principal_type='USER' AND p.principal_id=?)";
        if (!groups.isEmpty()) {
            principals += " OR (p.principal_type='GROUP' AND p.principal_id IN (" + CaseAccess.placeholders(groups.size()) + "))";
            args.addAll(groups);
        }
        return """
                EXISTS (SELECT 1 FROM case_participant p
                WHERE p.case_id=c.id AND p.active=TRUE
                  AND (
                """ + principals + "))";
    }

    public boolean contains(long id, WorkbenchRbac.Context context) {
        List<Object> args = new ArrayList<>();
        args.add(id);
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM business_case c WHERE c.id=? AND "
                + predicate(context.actor(), groups(context), args) + ")", Boolean.class, args.toArray()));
    }

    public boolean bound(long id, String root) {
        return root != null && Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM case_workflow_binding WHERE case_id=? AND root_process_id=?)
                """,Boolean.class,id,root));
    }

    @Transactional
    public void apply(long id, JsonNode body) {
        Snapshot snapshot = snapshot(body);
        LOG.info("Case participant intake case={} task={} sequence={} principalCount={}",
                id,snapshot.task(),snapshot.sequence(),snapshot.principals().size());
        if (db.queryForList("SELECT id FROM business_case WHERE id=? FOR UPDATE", Long.class, id).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CASE_NOT_FOUND", "Case not found");
        }
        if (!bound(id,snapshot.root())) throw new ApiException(HttpStatus.CONFLICT,"CASE_WORKFLOW_BINDING_REQUIRED",
                "Case workflow binding could not be verified");

        var prior = db.query("SELECT event_sequence,root_process_id FROM case_participant_task WHERE case_id=? AND task_id=?",
                (rs,row)->new TaskVersion(rs.getLong(1),rs.getString(2)),id,snapshot.task());
        if (!prior.isEmpty() && prior.getFirst().root()!=null && !prior.getFirst().root().equals(snapshot.root()))
            throw new ApiException(HttpStatus.CONFLICT,"CASE_TASK_ROOT_MISMATCH","Task root could not be verified");
        if (!prior.isEmpty() && snapshot.sequence() <= prior.getFirst().sequence()) return;
        if (prior.isEmpty()) {
            db.update("INSERT INTO case_participant_task(case_id,task_id,event_sequence,root_process_id) VALUES(?,?,?,?)",
                    id, snapshot.task(), snapshot.sequence(),snapshot.root());
        } else {
            db.update("UPDATE case_participant_task SET event_sequence=?,root_process_id=? WHERE case_id=? AND task_id=?",
                    snapshot.sequence(),snapshot.root(),id,snapshot.task());
        }

        var existing = db.query("""
                SELECT principal_type,principal_id,role,display_name,email
                FROM case_participant WHERE case_id=? AND task_id=? AND active=TRUE
                """, (rs, row) -> new Principal(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)),
                id, snapshot.task());
        Map<Key, Principal> incoming = snapshot.principals();
        Timestamp now = Timestamp.from(clock.instant());
        boolean changed = false;
        for (Principal previous : existing) {
            Principal next = incoming.remove(previous.key());
            if (next == null && revoked(previous, snapshot, existing)) {
                db.update("""
                        UPDATE case_participant SET active=FALSE,updated_at=?
                        WHERE case_id=? AND task_id=? AND principal_type=? AND principal_id=? AND role=?
                        """, now, id, snapshot.task(), previous.type(), previous.id(), previous.role());
                changed = true;
            } else if (next != null && !next.equals(previous)) {
                db.update("""
                        UPDATE case_participant SET display_name=?,email=?,updated_at=?
                        WHERE case_id=? AND task_id=? AND principal_type=? AND principal_id=? AND role=?
                        """, next.name(), next.email(), now, id, snapshot.task(), next.type(), next.id(), next.role());
            }
        }
        for (Principal next : incoming.values()) {
            int count = db.update("""
                    UPDATE case_participant SET active=TRUE,display_name=?,email=?,updated_at=?
                    WHERE case_id=? AND task_id=? AND principal_type=? AND principal_id=? AND role=?
                    """, next.name(), next.email(), now, id, snapshot.task(), next.type(), next.id(), next.role());
            if (count == 0) {
                db.update("""
                        INSERT INTO case_participant(case_id,task_id,principal_type,principal_id,role,active,display_name,email,created_at,updated_at)
                        VALUES (?,?,?,?,?,TRUE,?,?,?,?)
                        """, id, snapshot.task(), next.type(), next.id(), next.role(), next.name(), next.email(), now, now);
            }
            changed = true;
        }
        if (changed) changes.record(id);
    }

    private static boolean revoked(Principal previous, Snapshot snapshot, List<Principal> existing) {
        if ("COMPLETED_BY".equals(previous.role())) return false;
        if (snapshot.candidatesHidden() && (candidate(previous.role()) || "ASSIGNEE".equals(previous.role()))) return true;
        // Terminal history can include a reassignment or candidate removal coalesced with task end.
        if (!snapshot.ended() || snapshot.terminalHistory() || "DELEGATE".equals(previous.role())) return true;
        return "ASSIGNEE".equals(previous.role()) && existing.stream()
                .anyMatch(row -> "DELEGATE".equals(row.role()) && previous.id().equals(row.id()));
    }

    private static boolean candidate(String role) {
        return "CANDIDATE".equals(role) || "CANDIDATE_GROUP".equals(role);
    }

    private static Snapshot snapshot(JsonNode body) {
        fields(body, Set.of("rootProcessId", "taskId", "sequence", "participants","bindingVersion","ended","terminalHistory","candidatesHidden"));
        var version=body.path("bindingVersion");
        if (version.isMissingNode() || (version.isIntegralNumber() && version.bigIntegerValue().compareTo(java.math.BigInteger.valueOf(3)) < 0)) {
            throw new ApiException(HttpStatus.CONFLICT,"CASE_PARTICIPANT_PROTOCOL_MISMATCH","Case participant protocol v4 is required");
        }
        // A cached v3 writer uses HTTP 400 to detect a protocol change and re-probe.
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue()!=4) throw invalid();
        boolean ended = flag(body, "ended");
        boolean terminalHistory = flag(body, "terminalHistory");
        if (!body.path("candidatesHidden").isBoolean()) throw invalid();
        boolean candidatesHidden = flag(body, "candidatesHidden");
        if (terminalHistory && !ended) throw invalid();
        String root = text(body, "rootProcessId", 64, false);
        String task = text(body, "taskId", 64, false);
        if (!TASK.matcher(root).matches() || !TASK.matcher(task).matches()) throw invalid();
        JsonNode sequence = body.path("sequence"), rows = body.path("participants");
        if (!sequence.isIntegralNumber() || !sequence.canConvertToLong() || sequence.longValue() < 0
                || !rows.isArray() || rows.size() > 10000) throw invalid();
        Map<Key, Principal> principals = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            fields(row, Set.of("principalType", "principalId", "role", "displayName", "email"));
            String type = text(row, "principalType", 5, false);
            String id = text(row, "principalId", 100, false);
            String role = text(row, "role", 16, false);
            if (!(type.equals("USER") && isActor(id) && USER_ROLES.contains(role))
                    && !(type.equals("GROUP") && GROUP.matcher(id).matches() && role.equals("CANDIDATE_GROUP"))) throw invalid();
            if (candidatesHidden && candidate(role)) throw invalid();
            var principal = new Principal(type, id, role, text(row, "displayName", 255, true), text(row, "email", 320, true));
            if (principals.putIfAbsent(principal.key(), principal) != null) throw invalid();
        }
        return new Snapshot(root, task, sequence.longValue(), ended, terminalHistory, candidatesHidden, principals);
    }

    private static boolean flag(JsonNode body, String name) {
        var value = body.path(name);
        if (!value.isMissingNode() && !value.isBoolean()) throw invalid();
        return value.asBoolean(false);
    }

    private static void fields(JsonNode value, Set<String> allowed) {
        if (value == null || !value.isObject()) throw invalid();
        var names = value.fieldNames();
        while (names.hasNext()) if (!allowed.contains(names.next())) throw invalid();
    }

    private static String text(JsonNode object, String property, int max, boolean optional) {
        var value = object.path(property);
        if (optional && (value.isMissingNode() || value.isNull())) return null;
        if (!value.isTextual() || value.textValue().isBlank() || value.textValue().length() > max
                || value.textValue().chars().anyMatch(Character::isISOControl)) throw invalid();
        return value.textValue();
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARTICIPANT_EVENT", "Invalid case participant event");
    }

    private record TaskVersion(long sequence,String root) {}
    private record Key(String type, String id, String role) {}
    private record Principal(String type, String id, String role, String name, String email) {
        Key key() { return new Key(type, id, role); }
    }
    private record Snapshot(String root, String task, long sequence, boolean ended, boolean terminalHistory, boolean candidatesHidden,
                            Map<Key, Principal> principals) {}
}
