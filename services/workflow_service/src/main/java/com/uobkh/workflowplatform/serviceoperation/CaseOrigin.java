package com.uobkh.workflowplatform.serviceoperation;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class CaseOrigin {
    public static final String SOURCE = "caseSource";
    public static final String APPLICATION = "caseApplication";

    private final ExecutionContextResolver contexts;
    private final JdbcTemplate jdbc;

    public CaseOrigin(ExecutionContextResolver contexts, JdbcTemplate jdbc) {
        this.contexts = contexts;
        this.jdbc = jdbc;
    }

    public Origin of(String processInstanceId) {
        return ofRoot(rootProcessId(processInstanceId));
    }

    public String rootProcessId(String processInstanceId) {
        return contexts.resolve(processInstanceId).rootProcessInstanceId();
    }

    public Origin ofRoot(String root) {
        // Workflow mappings can write process variables. Use the Case API start record for authorization.
        return jdbc.query("""
                SELECT external_source, external_application, origin_classified
                FROM application.case_start_identity WHERE process_instance_id=?
                """, (rs, row) -> new Origin(rs.getString(1), rs.getString(2), rs.getBoolean(3)), root)
                .stream().findFirst().orElse(new Origin(null, null));
    }

    public void requireInternal(String processInstanceId) {
        of(processInstanceId).requireInternal();
    }

    public static void rejectVariables(Map<String, Object> variables) {
        if (variables.containsKey(SOURCE) || variables.containsKey(APPLICATION)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "RESERVED_WORKFLOW_VARIABLE",
                    "Case origin is set by Case API");
        }
    }

    public record Origin(String source, String application, boolean classified) {
        public Origin(String source, String application) { this(source, application, false); }
        public Origin requireInternal() {
            if (external()) {
                throw new ApiException(HttpStatus.FORBIDDEN, "CASE_HANDLED_EXTERNALLY",
                        "Handled in " + displayApplication() + ". Act from there.");
            }
            return this;
        }

        public boolean external() { return source != null && !source.isBlank(); }
        public String displayApplication() { return application == null || application.isBlank() ? source : application; }
    }
}
