package com.uobkh.pif.order;

import com.uobkh.pif.sending.EmailPlanner.EmailPlan;
import com.uobkh.pif.workflow.WorkflowClients.WorkflowDecision;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** PIF-owned durable decision envelope; the platform only receives this exact saved occurrence. */
@Repository
public class WorkflowDecisionRepository {
    private static final TypeReference<Map<String, Object>> VARIABLES = new TypeReference<>() { };
    private final JdbcClient jdbc;
    private final JsonMapper json;

    public WorkflowDecisionRepository(JdbcClient jdbc, JsonMapper json) { this.jdbc = jdbc; this.json = json; }

    public Optional<SavedDecision> findFor(UUID orderId, String decision) {
        return jdbc.sql("SELECT command_id,order_id,decision,order_version,note,actor,process_instance_id,case_id,task_id,task_key,case_number,revision,variables,delivered_at FROM pif_workflow_decision WHERE order_id=:orderId AND decision=:decision ORDER BY created_at DESC LIMIT 1")
                .param("orderId", orderId).param("decision", decision).query(this::map).optional();
    }

    public void insert(UUID orderId, WorkflowDecision decision, String outcome, int orderVersion, String note, Instant now) {
        insert(orderId, decision, outcome, orderVersion, note, now, null);
    }

    public void insert(UUID orderId, WorkflowDecision decision, String outcome, int orderVersion, String note, Instant now,
                       ApprovedEmails approvedEmails) {
        jdbc.sql("""
                INSERT INTO pif_workflow_decision(command_id,order_id,decision,order_version,note,actor,process_instance_id,
                    case_id,task_id,task_key,case_number,revision,variables,created_at,delivered_at,approved_email_plans)
                VALUES (:commandId,:orderId,:decision,:orderVersion,:note,:actor,:process,:caseId,:taskId,:taskKey,:caseNumber,:revision,
                    CAST(:variables AS jsonb),:now,NULL,CAST(:plans AS jsonb))
                """).param("commandId", UUID.fromString(decision.commandId())).param("orderId", orderId)
                .param("decision", outcome).param("orderVersion", orderVersion).param("note", note)
                .param("actor", decision.actor()).param("process", decision.processInstanceId()).param("caseId", decision.caseId())
                .param("taskId", decision.taskId()).param("taskKey", decision.taskKey()).param("caseNumber", decision.caseNumber()).param("revision", decision.revision())
                .param("variables", json.writeValueAsString(decision.variables())).param("now", Timestamp.from(now))
                .param("plans", approvedEmails == null ? null : json.writeValueAsString(approvedEmails)).update();
    }

    public Optional<ApprovedEmails> approvedEmails(UUID orderId, int version) {
        return jdbc.sql("""
                SELECT approved_email_plans FROM pif_workflow_decision
                WHERE order_id = :orderId AND decision = 'SUBMIT' AND order_version = :version
                    AND approved_email_plans IS NOT NULL
                ORDER BY created_at DESC LIMIT 1
                """).param("orderId", orderId).param("version", version).query(String.class).optional()
                .map(plans -> json.readValue(plans, ApprovedEmails.class));
    }

    public record ApprovedEmails(String approvalToken, List<EmailPlan> plans) { }

    public void markDelivered(UUID commandId, Instant now) {
        jdbc.sql("UPDATE pif_workflow_decision SET delivered_at=COALESCE(delivered_at,:now) WHERE command_id=:commandId")
                .param("commandId", commandId).param("now", Timestamp.from(now)).update();
    }

    private SavedDecision map(ResultSet rs, int row) throws SQLException {
        return new SavedDecision(rs.getObject("command_id", UUID.class), rs.getObject("order_id", UUID.class),
                rs.getString("decision"), rs.getInt("order_version"), rs.getString("note"), rs.getString("actor"),
                rs.getString("process_instance_id"), rs.getLong("case_id"), rs.getString("task_id"),
                rs.getString("task_key"), rs.getString("case_number"), rs.getLong("revision"), json.readValue(rs.getString("variables"), VARIABLES),
                rs.getTimestamp("delivered_at") == null ? null : rs.getTimestamp("delivered_at").toInstant());
    }

    public record SavedDecision(UUID commandId, UUID orderId, String decision, int orderVersion, String note,
                                String actor, String processInstanceId, long caseId, String taskId, String taskKey, String caseNumber,
                                long revision, Map<String, Object> variables, Instant deliveredAt) {
        WorkflowDecision workflowDecision() {
            return new WorkflowDecision(commandId.toString(), processInstanceId, caseId, taskId, taskKey, caseNumber, revision, variables, actor);
        }
    }
}
