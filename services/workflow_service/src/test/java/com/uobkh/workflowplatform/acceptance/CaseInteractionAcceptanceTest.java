package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.caseinteraction.*;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.flowable.engine.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"case-notifications.enabled=true","case-notifications.delay-ms=3600000",
        "spring.datasource.url=jdbc:h2:mem:caseinteraction;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("test")
class CaseInteractionAcceptanceTest {
    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired TaskService tasks;
    @Autowired RuntimeService runtime;
    @Autowired CaseInteractionOutbox outbox;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager transactions;
    private String publish() {
        return publish(null);
    }
    private String publish(String assignee) {
        String key="casealert"+UUID.randomUUID().toString().replace("-", "");
        var created=definitions.create(new CreateWorkflowRequest(key,key,WorkflowType.MAIN,null),"tester");
        String xml=BpmnFixtures.reusableUserTask(key,"Case approval");
        if(assignee!=null) xml=xml.replace("<bpmn:userTask ","<bpmn:userTask app:assignee=\""+assignee+"\" ");
        definitions.saveDraft(created.definition().id(),new SaveDraftRequest(xml,created.draft().lockVersion()),"tester");
        definitions.publish(created.definition().id(),"tester");
        return key;
    }
    @Test void taskEventsCommitWithTheEngineCommandAndReassignmentGetsANewEvent() {
        String key=publish();
        var process=executions.start(new StartProcessRequest(key,1,"CASE-TEST",Map.of(),ExecutionOrigin.CASE,"123"));
        try {
            var task=tasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult();
            assertThat(outbox.hasTask(task.getId())).isTrue();
            long first=jdbc.sql("SELECT COUNT(*) FROM application.case_interaction_outbox WHERE task_id=:id").param("id",task.getId()).query(Long.class).single();
            tasks.setAssignee(task.getId(),"entra-11111111-1111-4111-8111-111111111111-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
            assertThat(jdbc.sql("SELECT COUNT(*) FROM application.case_interaction_outbox WHERE task_id=:id")
                    .param("id",task.getId()).query(Long.class).single()).isGreaterThan(first);
        } finally { runtime.deleteProcessInstance(process.processInstanceId(),"test cleanup"); }
    }
    @Test void taskBornWithAnAssigneeCapturesIntentWithoutBreakingProcessStart() {
        String assignee="entra-11111111-1111-4111-8111-111111111111-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
        String key=publish(assignee);
        var process=executions.start(new StartProcessRequest(key,1,"ASSIGNED",Map.of(),ExecutionOrigin.CASE,"125"));
        try {
            var task=tasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult();
            assertThat(task.getAssignee()).isEqualTo(assignee);
            assertThat(outbox.hasTask(task.getId())).isTrue();
        } finally { runtime.deleteProcessInstance(process.processInstanceId(),"test cleanup"); }
    }
    @Test void rolledBackStartsDoNotLeaveAnInteractionEvent() {
        String key=publish();
        long before=jdbc.sql("SELECT COUNT(*) FROM application.case_interaction_outbox").query(Long.class).single();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            executions.start(new StartProcessRequest(key,1,"ROLLBACK",Map.of(),ExecutionOrigin.CASE,"124"));
            assertThat(jdbc.sql("SELECT COUNT(*) FROM application.case_interaction_outbox").query(Long.class).single()).isGreaterThan(before);
            status.setRollbackOnly();
        });
        assertThat(jdbc.sql("SELECT COUNT(*) FROM application.case_interaction_outbox").query(Long.class).single()).isEqualTo(before);
    }
    @Test void latestLiveIntentPrecedesBackfillAndClaimsAreExclusive() {
        outbox.capture("old-backfill"); outbox.capture("new-live");
        // Claim ordering assumes both rows are due; avoid wall-clock/timestamp precision races.
        jdbc.sql("UPDATE application.case_interaction_outbox SET available_at=TIMESTAMP '2000-01-01 00:00:00' WHERE task_id IN ('old-backfill','new-live')").update();
        var first=outbox.claim(1);
        assertThat(first).hasSize(1); assertThat(first.getFirst().taskId()).isEqualTo("new-live");
        var next=outbox.claim(1);
        assertThat(next).hasSize(1); assertThat(next.getFirst().taskId()).isEqualTo("old-backfill");
        outbox.retry(first.getFirst(),"TEST_OUTAGE");
        assertThat(jdbc.sql("SELECT status FROM application.case_interaction_outbox WHERE id=:id")
                .param("id",first.getFirst().id()).query(String.class).single()).isEqualTo("PENDING");
    }

    @Test void largeCaseStartUsesTheUpstreamDigestAndRejectsDifferentInput() throws Exception {
        String key = publish();
        String payload = "x".repeat(1024);
        var fields = new LinkedHashMap<String, Object>();
        fields.put("value", payload);
        fields.put("nullable", null);
        fields.put("amount", 2.5);
        var request = caseStart(key, 1, "126", Map.of("items", List.of(fields)));

        var first = executions.start(request);
        String expectedRaw = key + "|1|CASE-126|{items=[{value=" + payload + ", nullable=null, amount=2.5}]}";
        assertThat(storedHash("126")).isEqualTo("sha256:" + sha256Hex(expectedRaw));
        assertThat(executions.start(request).processInstanceId()).isEqualTo(first.processInstanceId());
        var changed = new LinkedHashMap<>(fields);
        changed.put("amount", 3.5);
        assertReused(caseStart(key, 1, "126", Map.of("items", List.of(changed))));
    }

    @Test void matchingLegacyRetryUpgradesTheHashAndRejectsChangedInput() {
        String key = publish();
        var request = caseStart(key, 1, "127", Map.of("amount", 2));
        var first = executions.start(request);
        String digest = storedHash("127");
        String legacy = key + "|1|CASE-127|{amount=2}";
        jdbc.sql("UPDATE application.case_start_identity SET request_hash=:hash WHERE origin_reference='127'")
                .param("hash", legacy).update();

        assertReused(caseStart(key, 1, "127", Map.of("amount", 3)));
        assertThat(storedHash("127")).isEqualTo(legacy);
        assertThat(executions.start(request).processInstanceId()).isEqualTo(first.processInstanceId());
        assertThat(storedHash("127")).isEqualTo(digest);
        assertReused(caseStart(key, 1, "127", Map.of("amount", 3)));
    }

    @ParameterizedTest
    @CsvSource({"131, upstream", "132, raw", "133, json"})
    void retryRecognisesEachStoredFormatAndRejectsDifferentInput(String reference, String format) throws Exception {
        String key = publish();
        var fields = new LinkedHashMap<String, Object>();
        fields.put("label", "item");
        fields.put("amount", 2);
        var request = caseStart(key, 1, reference, Map.of("items", List.of(fields)));
        var first = executions.start(request);
        String raw = key + "|1|CASE-" + reference + "|{items=[{label=item, amount=2}]}";
        String json = """
                {"businessKey":"CASE-%s","variables":{"items":[{"amount":2,"label":"item"}]},"workflowKey":"%s","workflowVersion":1}"""
                .formatted(reference, key);
        String prefixed = "sha256:" + sha256Hex(raw);
        String recorded = switch (format) {
            case "upstream" -> prefixed;
            case "raw" -> raw;
            case "json" -> sha256Hex(json);
            default -> throw new AssertionError(format);
        };
        jdbc.sql("UPDATE application.case_start_identity SET request_hash=:hash WHERE origin_reference=:reference")
                .param("hash", recorded).param("reference", reference).update();

        if (format.equals("json")) {
            var differentType = new LinkedHashMap<>(fields);
            differentType.put("amount", "2");
            assertReused(caseStart(key, 1, reference, Map.of("items", List.of(differentType))));
            assertThat(storedHash(reference)).isEqualTo(recorded);
        }
        assertThat(executions.start(request).processInstanceId()).isEqualTo(first.processInstanceId());
        assertThat(storedHash(reference)).isEqualTo(prefixed);
        var changed = new LinkedHashMap<>(fields);
        changed.put("amount", 3);
        assertReused(caseStart(key, 1, reference, Map.of("items", List.of(changed))));
    }

    @Test void unversionedRetryStaysPinnedAfterPublishingANewVersion() {
        var definition = definitions.create(new CreateWorkflowRequest("Case start version", "caseStartVersion", WorkflowType.MAIN, null), "tester");
        var id = definition.definition().id();
        String key = definition.definition().key();
        definitions.saveDraft(id, new SaveDraftRequest(BpmnFixtures.reusableUserTask(key, "Case approval"),
                definition.draft().lockVersion()), "tester");
        definitions.publish(id, "tester");
        var request = caseStart(key, null, "128", Map.of());
        var first = executions.start(request);
        definitions.createDraft(id, "tester");
        assertThat(definitions.publish(id, "tester").version()).isEqualTo(2);

        var retry = executions.start(request);
        assertThat(retry.processInstanceId()).isEqualTo(first.processInstanceId());
        assertThat(retry.workflowVersion()).isEqualTo(1);
        assertReused(caseStart(key, 2, "128", Map.of()));
        assertThat(executions.start(caseStart(key, null, "129", Map.of())).workflowVersion()).isEqualTo(2);

        jdbc.sql("""
                INSERT INTO application.case_start_identity(origin_reference, workflow_key, workflow_version,
                    business_key, request_hash, status, created_at, updated_at)
                VALUES ('130', :key, 1, 'CASE-130', :hash, 'STARTING', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """).param("key", key).param("hash", key + "|1|CASE-130|{}").update();
        var pending = executions.start(caseStart(key, null, "130", Map.of()));
        assertThat(pending.workflowVersion()).isEqualTo(1);
        assertThat(storedHash("130")).matches("sha256:[0-9a-f]{64}");
    }

    private static String sha256Hex(String input) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
    }

    private static StartProcessRequest caseStart(String key, Integer version, String reference, Map<String, Object> variables) {
        return new StartProcessRequest(key, version, "CASE-" + reference, variables, ExecutionOrigin.CASE, reference);
    }

    private String storedHash(String reference) {
        return jdbc.sql("SELECT request_hash FROM application.case_start_identity WHERE origin_reference=:reference")
                .param("reference", reference).query(String.class).single();
    }

    private void assertReused(StartProcessRequest request) {
        assertThatThrownBy(() -> executions.start(request)).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(error.getCode()).isEqualTo("CASE_START_REUSED");
        });
    }
}
