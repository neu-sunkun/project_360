package com.uobkh.workflowplatform.acceptance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.JWTClaimsSet;
import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.access.WorkflowCaseAccess;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.delegation.DelegationService;
import com.uobkh.workflowplatform.directory.UserDirectory;
import com.uobkh.workflowplatform.executionhistory.ExecutionAuditService;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.groupvoting.ApprovalCaseCreators;
import com.uobkh.workflowplatform.groupvoting.CaseCreatorClient;
import com.uobkh.workflowplatform.groupvoting.GroupVotingService;
import com.uobkh.workflowplatform.serviceoperation.ServiceOperationController;
import com.uobkh.workflowplatform.serviceoperation.DelegatedTaskDtos.CompletionRequest;
import com.uobkh.workflowplatform.serviceoperation.DelegatedTaskService;
import com.uobkh.workflowplatform.serviceoperation.ServiceOperationTrust;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController;
import com.uobkh.workflowplatform.workflowtask.application.TaskActionAccess;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Service-delegated completion of user tasks against the real engine. A synthetic invoice domain stands in for any
 * service (PIF uses the same contract for verifyOrder, correctOrder and its timeout tasks), so nothing here is PIF.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:delegatedTasks;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class DelegatedTaskAcceptanceTest {
    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired DelegatedTaskService delegated;
    @Autowired TaskService tasks;
    @Autowired HistoryService history;
    @Autowired com.uobkh.workflowplatform.serviceoperation.CaseOrigin caseOrigin;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.uobkh.workflowplatform.access.WorkbenchRbac rbac;
    @MockitoBean CaseCreatorClient creators;
    @Autowired com.uobkh.workflowplatform.caseinteraction.CaseParticipantProjection participants;
    @TempDir static Path configDirectory;

    @DynamicPropertySource static void creatorList(DynamicPropertyRegistry registry) {
        UserProofFixture.configure(registry);
        registry.add("trusted-case-creators.file", () -> creatorListFile().toString());
    }

    private static Path creatorListFile() { return configDirectory.resolve("creators.json"); }

    @BeforeAll static void createEmptyList() throws IOException { Files.writeString(creatorListFile(), "[]"); }

    @BeforeEach void setupCreator() throws IOException {
        Files.writeString(creatorListFile(), "[]");
        when(creators.creator(anyString(), anyString())).thenReturn(CaseParticipantEventsTest.ALICE);
    }

    private static final String SERVICE = "invoice-service";
    private static final String TWO_DELEGATED_TASKS = """
            <bpmn:startEvent id="start"/>
            <bpmn:userTask id="reviewInvoice" name="Review invoice" app:userTaskAction="REVIEW"
              app:delegatedService="invoice-service" app:delegatedOutputVariables="invoiceDecision,invoiceNote"/>
            <bpmn:userTask id="resolveInvoice" name="Resolve invoice" app:userTaskAction="REVIEW"
              app:delegatedService="invoice-service" app:delegatedOutputVariables="invoiceOutcome"/>
            <bpmn:endEvent id="end"/>
            <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="reviewInvoice"/>
            <bpmn:sequenceFlow id="f2" sourceRef="reviewInvoice" targetRef="resolveInvoice"/>
            <bpmn:sequenceFlow id="f3" sourceRef="resolveInvoice" targetRef="end"/>
            """;

    private record Case(String key, String processId, String reference, String number, ServiceOperationTrust trust) { }

    /** Publishes the workflow, grants the invoice service its two tasks, and starts it for a case. */
    private Case startCase() {
        Case c = startCase(UUID.randomUUID().toString());
        addCandidate(c, "reviewInvoice");
        return c;
    }

    private void addCandidate(Case c, String taskKey) {
        var task = tasks.createTaskQuery().processInstanceId(c.processId()).taskDefinitionKey(taskKey).singleResult();
        tasks.addCandidateUser(task.getId(), CaseParticipantEventsTest.BOB);
    }

    private Case startCase(String reference) {
        return startCase(reference, TWO_DELEGATED_TASKS, Map.of("requestType", "INVOICE_REVIEW"));
    }

    private Case startCase(String reference, String bpmn, Map<String, Object> variables) {
        String key = "invoice" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        var definition = definitions.create(new CreateWorkflowRequest(key, key, WorkflowType.MAIN, null), "test");
        definitions.saveDraft(definition.definition().id(),
                new SaveDraftRequest(BpmnFixtures.definitions(key, bpmn), definition.draft().lockVersion()), "test");
        definitions.publish(definition.definition().id(), "test");
        String number = "INV-" + key.substring(7);
        String process = executions.start(new StartProcessRequest(key, 1, number, variables,
                ExecutionOrigin.CASE, reference)).processInstanceId();
        if (!variables.containsKey("caseSource")) {
            jdbc.update("UPDATE application.case_start_identity SET origin_classified=FALSE WHERE process_instance_id=?", process);
        }
        when(creators.origin(org.mockito.ArgumentMatchers.eq(reference), org.mockito.ArgumentMatchers.nullable(String.class)))
                .thenReturn(new CaseCreatorClient.ExternalOrigin(number, SERVICE, reference));
        var trust = new ServiceOperationTrust(mock(ServiceJwt.class));
        return new Case(key, process, reference, number, trust);
    }

    private CompletionRequest completion(Case c, String taskKey, Map<String, Object> variables) {
        var occurrence = delegated.occurrence(c.processId(), taskKey, c.reference(), c.number(), SERVICE, c.trust());
        return new CompletionRequest(occurrence.taskId(), c.processId(), taskKey, c.reference(), c.number(),
                occurrence.revision(), UUID.randomUUID().toString(), CaseParticipantEventsTest.BOB, variables);
    }

    private void authorize(Case c, CompletionRequest command) {
        delegated.authorize(command.authorization(), SERVICE, c.trust(), UserProofFixture.proof(command.humanActor().trim(), command.caseReference()));
    }

    private com.uobkh.workflowplatform.serviceoperation.DelegatedTaskDtos.CompletionResponse deliver(Case c, CompletionRequest command) {
        authorize(c, command);
        return delegated.complete(command, SERVICE, c.trust(), null);
    }

    private Case externalCase() {
        return externalCase(TWO_DELEGATED_TASKS);
    }

    private Case externalCase(String bpmn) {
        var c = startCase("5081" + java.util.concurrent.ThreadLocalRandom.current().nextInt(100000, 999999), bpmn,
                Map.of("caseSource", SERVICE, "caseApplication", "Invoices"));
        tasks.setAssignee(tasks.createTaskQuery().processInstanceId(c.processId()).singleResult().getId(),
                CaseParticipantEventsTest.BOB);
        return c;
    }

    @Test void authorizeThenCompleteSucceeds() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT"));
        var proof = UserProofFixture.proof(command.humanActor(), command.caseReference());
        var result = delegated.authorize(command.authorization(), SERVICE, c.trust(), proof);
        assertThat(result.authorized()).isTrue();
        assertThat(result.revision()).isEqualTo(command.expectedRevision());
        assertThat(delegated.complete(command, SERVICE, c.trust(), null).outcome()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT details FROM application.execution_audit_event WHERE task_id=? AND event_type='TASK_COMPLETION_DELEGATED'",
                String.class, command.taskId())).contains("userProofJti").doesNotContain(proof);
    }

    @Test void completeWithoutAuthorizeIsRefused() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of());
        assertCode("COMMAND_NOT_AUTHORIZED", () -> delegated.complete(command, SERVICE, c.trust(), null));
    }

    @Test void authorizeRefusalStoresNothing() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of());
        String proof = UserProofFixture.proof(CaseParticipantEventsTest.ALICE, c.reference());
        assertCode("USER_PROOF_MISMATCH", () -> delegated.authorize(command.authorization(), SERVICE, c.trust(), proof));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.service_task_authorization WHERE command_id=?",
                Long.class, UUID.fromString(command.commandId()))).isZero();
        String jti = assertProofJti(proof);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.used_user_proof WHERE jti=?",
                Long.class, jti)).isZero();
    }

    private static String assertProofJti(String proof) {
        try {
            return com.nimbusds.jwt.SignedJWT.parse(proof.substring(7)).getJWTClaimsSet().getJWTID();
        } catch (java.text.ParseException invalid) {
            throw new AssertionError("Invalid test proof", invalid);
        }
    }

    @Test void nonAssigneeIsRefusedAtAuthorize() {
        var c = externalCase();
        var command = attestedBy(completion(c, "reviewInvoice", Map.of()), CaseParticipantEventsTest.CAROL);
        assertCode("TASK_NOT_ASSIGNEE", () -> authorize(c, command));
    }

    @Test void candidateMayAuthorizeUnassignedTask() {
        var c = externalCase();
        var task = tasks.createTaskQuery().processInstanceId(c.processId()).singleResult();
        tasks.setAssignee(task.getId(), null);
        tasks.addCandidateGroup(task.getId(), CaseParticipantEventsTest.GROUP);
        when(rbac.context(CaseParticipantEventsTest.BOB)).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(
                CaseParticipantEventsTest.BOB, java.util.List.of(),
                java.util.List.of(Map.of("id", CaseParticipantEventsTest.GROUP.substring(5)))));
        authorize(c, completion(c, "reviewInvoice", Map.of()));
    }

    @Test void sameCommandAndProofCanBeRetried() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of());
        var proof = UserProofFixture.proof(command.humanActor(), c.reference());
        var first = delegated.authorize(command.authorization(), SERVICE, c.trust(), proof);
        assertThat(delegated.authorize(command.authorization(), SERVICE, c.trust(), proof)).isEqualTo(first);
    }

    @Test void proofMustContainTheExternalReferenceAsAPathSegment() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of());
        var order = UUID.randomUUID().toString();
        when(creators.origin(c.reference(), c.number()))
                .thenReturn(new CaseCreatorClient.ExternalOrigin(c.number(), SERVICE, order));
        for (String target : java.util.List.of("/orders/" + c.reference(), "/orders/" + order + "-other",
                "/orders/different?order=" + order, "/orders/different#" + order)) {
            var proof = UserProofFixture.proofForTarget(command.humanActor(), target);
            assertCode("USER_PROOF_MISMATCH", () -> delegated.authorize(command.authorization(), SERVICE, c.trust(), proof));
        }
        var proof = UserProofFixture.proofForTarget(command.humanActor(), "/orders/" + order + "/fields?mode=test");
        assertThat(delegated.authorize(command.authorization(), SERVICE, c.trust(), proof).authorized()).isTrue();
    }

    @Test void legacyExternalTaskStillChecksTheRequiredRole() {
        String bpmn = TWO_DELEGATED_TASKS.replace("name=\"Review invoice\"",
                "name=\"Review invoice\" app:checkRequiredRole=\"true\" app:requiredRole=\"invoice_ops\"");
        var c = startCase("7028", bpmn, Map.of("requestType", "INVOICE_REVIEW"));
        addCandidate(c, "reviewInvoice");
        when(rbac.taskRoles()).thenReturn(java.util.List.of(
                new com.uobkh.workflowplatform.access.WorkbenchRbac.TaskRole("invoice_ops", "Invoice operations")));
        assertCode("TASK_ROLE_REQUIRED", () -> authorize(c, completion(c, "reviewInvoice", Map.of())));
    }

    @Test void legacyMarkerCannotAuthorizeAnInternalWorkbenchCase() {
        var c = startCase();
        when(creators.origin(c.reference(), c.number()))
                .thenReturn(new CaseCreatorClient.ExternalOrigin(c.number(), null, null));
        assertCode("SERVICE_NOT_ALLOWED", () -> completion(c, "reviewInvoice", Map.of()));
    }

    @Test void replayedProofIsRefused() {
        var c = externalCase();
        var first = completion(c, "reviewInvoice", Map.of());
        var second = completion(c, "reviewInvoice", Map.of());
        var proof = UserProofFixture.proof(first.humanActor(), first.caseReference());
        delegated.authorize(first.authorization(), SERVICE, c.trust(), proof);
        assertCode("USER_PROOF_REPLAYED", () -> delegated.authorize(second.authorization(), SERVICE, c.trust(), proof));
    }

    @Test void authorizeRepeatWithSameCommandReturnsStored() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of());
        var first = delegated.authorize(command.authorization(), SERVICE, c.trust(), UserProofFixture.proof(command.humanActor(), command.caseReference()));
        assertThat(delegated.authorize(command.authorization(), SERVICE, c.trust(), UserProofFixture.proof(command.humanActor(), command.caseReference())))
                .isEqualTo(first);
        assertCode("COMMAND_REPLAY_CONFLICT", () -> authorize(c, attestedBy(command, CaseParticipantEventsTest.CAROL)));
    }

    @Test void completeRefusedAfterReassignmentSinceAuthorize() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of());
        authorize(c, command);
        tasks.setAssignee(command.taskId(), CaseParticipantEventsTest.CAROL);
        assertCode("TASK_NOT_ASSIGNEE", () -> delegated.complete(command, SERVICE, c.trust(), null));
        assertThat(waitingAt(c, "reviewInvoice")).isTrue();
    }

    @Test void authorizationRechecksAssigneeAfterRequiredRoleLookup() {
        String bpmn = TWO_DELEGATED_TASKS.replace("name=\"Review invoice\"",
                "name=\"Review invoice\" app:checkRequiredRole=\"true\" app:requiredRole=\"invoice_ops\"");
        var c = externalCase(bpmn);
        var command = completion(c, "reviewInvoice", Map.of());
        var role = new com.uobkh.workflowplatform.access.WorkbenchRbac.TaskRole("invoice_ops", "Invoice operations");
        when(rbac.context(command.humanActor())).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(
                command.humanActor(), java.util.List.of(role.code()), java.util.List.of()));
        when(rbac.taskRoles()).thenAnswer(lookup -> {
            tasks.setAssignee(command.taskId(), CaseParticipantEventsTest.CAROL);
            return java.util.List.of(role);
        });

        assertCode("TASK_NOT_ASSIGNEE", () -> authorize(c, command));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application.service_task_authorization WHERE command_id=?",
                Long.class, UUID.fromString(command.commandId()))).isZero();
    }

    @Test void completionRechecksRevisionAfterRequiredRoleLookup() {
        String bpmn = TWO_DELEGATED_TASKS.replace("name=\"Review invoice\"", "name=\"Review invoice\" app:checkRequiredRole=\"true\" app:requiredRole=\"invoice_ops\"");
        var c = externalCase(bpmn);
        var command = completion(c, "reviewInvoice", Map.of());
        var role = new com.uobkh.workflowplatform.access.WorkbenchRbac.TaskRole("invoice_ops", "Invoice operations");
        when(rbac.taskRoles()).thenReturn(java.util.List.of(role));
        when(rbac.context(command.humanActor())).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(
                command.humanActor(), java.util.List.of(role.code()), java.util.List.of()));
        authorize(c, command);
        when(rbac.taskRoles()).thenAnswer(lookup -> {
            jdbc.update("UPDATE application.delegated_task_occurrence SET occurrence_revision=occurrence_revision+1 WHERE task_id=?",
                    command.taskId());
            return java.util.List.of(role);
        });
        assertCode("TASK_REVISION_CONFLICT", () -> delegated.complete(command, SERVICE, c.trust(), null));
        assertThat(waitingAt(c, "reviewInvoice")).isTrue();
    }

    @Test void lateRedeliveryWorksWithoutProof() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT"));
        var proof = UserProofFixture.proof(command.humanActor(), command.caseReference());
        delegated.authorize(command.authorization(), SERVICE, c.trust(), proof);
        jdbc.update("DELETE FROM application.used_user_proof WHERE jti=?", assertProofJti(proof));
        assertThat(delegated.complete(command, SERVICE, c.trust(), null).outcome()).isEqualTo("COMPLETED");
    }

    @Test void otherServiceCannotActOnCase() {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of());
        assertCode("SERVICE_NOT_ALLOWED", () -> delegated.authorize(command.authorization(), "reporting",
                c.trust(), UserProofFixture.proof(command.humanActor(), command.caseReference())));
    }

    @Test void occurrenceAndCommandNeedNoProof() throws Exception {
        var c = externalCase();
        var command = completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT"));
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.verifyAnySubject("Bearer invoice-fixture", "workflow-service", ServiceOperationTrust.SCOPE))
                .thenReturn(new JWTClaimsSet.Builder().subject(SERVICE).build());
        var mvc = MockMvcBuilders.standaloneSetup(new ServiceOperationController(new ServiceOperationTrust(jwt), delegated)).build();
        mvc.perform(get("/api/v1/internal/task-operations/occurrence").param("processInstanceId", c.processId())
                        .param("taskDefinitionKey", "reviewInvoice").param("caseReference", c.reference())
                        .param("caseNumber", c.number()).header(ServiceJwt.HEADER, "Bearer invoice-fixture"))
                .andExpect(status().isOk());
        deliver(c, command);
        mvc.perform(get("/api/v1/internal/task-operations/commands/{id}", command.commandId())
                        .header(ServiceJwt.HEADER, "Bearer invoice-fixture"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ALREADY_COMPLETED"));
    }

    private static void assertCode(String code, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getCode()).isEqualTo(code));
    }

    private Object variable(String process, String name) {
        return history.createHistoricVariableInstanceQuery().processInstanceId(process).variableName(name)
                .singleResult().getValue();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"assignee","candidate","member","nonmember","unavailable","unrelated","noncanonical"})
    void onlyAnEligibleServiceAttestedActorIsCapturedAsTheCompleter(String eligibility) {
        String reference = Integer.toUnsignedString(eligibility.hashCode());
        Case c = startCase(reference);
        String actor = eligibility.equals("noncanonical") ? "tenant:object" : CaseParticipantEventsTest.BOB;
        String task = tasks.createTaskQuery().processInstanceId(c.processId()).singleResult().getId();
        switch (eligibility) {
            case "assignee" -> tasks.setAssignee(task,actor);
            case "candidate", "noncanonical" -> tasks.addCandidateUser(task,actor);
            case "member", "nonmember", "unavailable" -> {
                tasks.addCandidateGroup(task,CaseParticipantEventsTest.GROUP);
                var groups = eligibility.equals("member")
                        ? java.util.List.of(Map.<String,Object>of("id",CaseParticipantEventsTest.GROUP.substring(5)))
                        : java.util.List.<Map<String,Object>>of();
                if (eligibility.equals("unavailable")) {
                    when(rbac.context(actor)).thenThrow(new IllegalStateException("Fixture unavailable"));
                } else {
                    when(rbac.context(actor)).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(actor,java.util.List.of(),groups));
                }
            }
        }
        var command = completion(c, "reviewInvoice", Map.of("invoiceDecision", "RETURN"));
        var attested = new CompletionRequest(command.taskId(), command.processInstanceId(), command.taskDefinitionKey(),
                command.caseReference(), command.caseNumber(), command.expectedRevision(), command.commandId(),
                actor, command.variables());
        if (java.util.Set.of("nonmember", "unavailable", "unrelated", "noncanonical").contains(eligibility)) {
            assertThatThrownBy(() -> delegated.authorize(attested.authorization(), SERVICE, c.trust(),
                            UserProofFixture.proof(CaseParticipantEventsTest.BOB, c.reference())))
                    .isInstanceOfSatisfying(ApiException.class, error -> {
                        assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                        assertThat(error.getCode()).isEqualTo(eligibility.equals("noncanonical")
                                ? "USER_PROOF_MISMATCH" : "TASK_NOT_CANDIDATE");
                    });
            assertThat(waitingAt(c, "reviewInvoice")).isTrue();
            return;
        }
        deliver(c, attested);
        var snapshot = participants.read(Long.parseLong(reference), c.processId(), command.taskId());
        assertThat(snapshot.ended()).isTrue();
        assertThat(history.createHistoricTaskInstanceQuery().taskId(task).singleResult().getCompletedBy())
                .isEqualTo(actor);
        assertThat(snapshot.participants().stream().anyMatch(row -> row.role().equals("COMPLETED_BY") && row.principalId().equals(actor)))
                .isTrue();
        if (eligibility.equals("assignee")) {
            jdbc.update("UPDATE application.delegated_task_command SET verified_completer=NULL WHERE task_id=?",task);
            assertThat(participants.read(Long.parseLong(reference),c.processId(),task).participants())
                    .noneMatch(row -> row.role().equals("COMPLETED_BY"));
        }
    }

    @Test
    void delegatedApprovalCannotChangeAssignmentInputsAndRequiresTheCanonicalAssignee() throws Exception {
        String actor = CaseParticipantEventsTest.BOB;
        String bpmn = TWO_DELEGATED_TASKS.replace("invoiceDecision,invoiceNote", "invoiceDecision,invoiceNote,senderEntraId")
                .replace("name=\"Resolve invoice\" app:userTaskAction=\"REVIEW\"",
                        "name=\"Resolve invoice\" app:userTaskAction=\"APPROVAL\" app:assignee=\"${senderEntraId}\"");
        Case c = startCase("42", bpmn, Map.of("requestType", "INVOICE_REVIEW", "senderEntraId", actor));
        addCandidate(c, "reviewInvoice");
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.verifyAnySubject("Bearer invoice-fixture", "workflow-service", ServiceOperationTrust.SCOPE))
                .thenReturn(new JWTClaimsSet.Builder().subject(SERVICE).build());
        var trust = new ServiceOperationTrust(jwt);
        var mvc = MockMvcBuilders.standaloneSetup(new ServiceOperationController(trust, delegated))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var overwrite = completion(c, "reviewInvoice", Map.of("senderEntraId", CaseParticipantEventsTest.ALICE));
        completeAsService(mvc, overwrite).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASSIGNEE_VARIABLE_PROTECTED"));
        assertThat(variable(c.processId(), "senderEntraId")).isEqualTo(actor);
        assertThat(waitingAt(c, "reviewInvoice")).isTrue();
        completeAsService(mvc, completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT")))
                .andExpect(status().isOk());

        var approval = completion(c, "resolveInvoice", Map.of("invoiceOutcome", "ACCEPT"));
        assertThat(tasks.createTaskQuery().taskId(approval.taskId()).singleResult().getAssignee()).isEqualTo(actor);
        refuses(mvc, attestedBy(approval, CaseParticipantEventsTest.ALICE), "TASK_SELF_APPROVAL_FORBIDDEN");

        when(creators.creator(c.reference(), c.number())).thenReturn("service:pif-service");
        refuses(mvc, approval, "TASK_CREATOR_NOT_TRUSTED");
        Files.writeString(creatorListFile(), "[\"service:pif-service\"]");
        refuses(mvc, attestedBy(approval, CaseParticipantEventsTest.ALICE), "TASK_NOT_ASSIGNEE");
        tasks.setAssignee(approval.taskId(), "tenant:object");
        refuses(mvc, approval, "TASK_NOT_ASSIGNEE");
        tasks.setAssignee(approval.taskId(), actor);

        completeAsService(mvc, approval).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("COMPLETED"));
        assertThat(history.createHistoricTaskInstanceQuery().taskId(approval.taskId()).singleResult().getCompletedBy()).isEqualTo(actor);
        assertThat(jdbc.queryForObject("SELECT verified_completer FROM application.delegated_task_command WHERE task_id=?",
                String.class, approval.taskId())).isEqualTo(actor);
    }

    private ResultActions completeAsService(MockMvc mvc, CompletionRequest command) throws Exception {
        authorizeAsService(mvc, command).andExpect(status().isOk());
        return mvc.perform(post("/api/v1/internal/task-operations/complete")
                .header(ServiceJwt.HEADER, "Bearer invoice-fixture").contentType("application/json")
                .content(new ObjectMapper().writeValueAsString(command)));
    }

    private ResultActions authorizeAsService(MockMvc mvc, CompletionRequest command) throws Exception {
        return mvc.perform(post("/api/v1/internal/task-operations/authorize")
                .header(ServiceJwt.HEADER, "Bearer invoice-fixture")
                .header("X-Workbench-User-Proof", UserProofFixture.proof(command.humanActor().trim(), command.caseReference()))
                .contentType("application/json").content(new ObjectMapper().writeValueAsString(command.authorization())));
    }

    private void refuses(MockMvc mvc, CompletionRequest command, String code) throws Exception {
        authorizeAsService(mvc, command).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(code));
    }

    private CompletionRequest attestedBy(CompletionRequest command, String actor) {
        return new CompletionRequest(command.taskId(), command.processInstanceId(), command.taskDefinitionKey(),
                command.caseReference(), command.caseNumber(), command.expectedRevision(), command.commandId(), actor, command.variables());
    }

    @Test
    void aServiceCompletesEachDelegatedTaskInTurnWithOnlyItsDeclaredOutputs() {
        Case c = startCase();

        var reviewed = deliver(c, completion(c, "reviewInvoice", Map.of("invoiceDecision", "RETURN",
                "invoiceNote", "Wrong amount")));
        assertThat(reviewed.outcome()).isEqualTo("COMPLETED");
        assertThat(tasks.createTaskQuery().processInstanceId(c.processId()).singleResult().getTaskDefinitionKey())
                .isEqualTo("resolveInvoice");

        addCandidate(c, "resolveInvoice");
        deliver(c, completion(c, "resolveInvoice", Map.of("invoiceOutcome", "CANCEL")));

        assertThat(history.createHistoricProcessInstanceQuery().processInstanceId(c.processId()).finished().count()).isOne();
        assertThat(variable(c.processId(), "invoiceDecision")).isEqualTo("RETURN");
        assertThat(variable(c.processId(), "invoiceNote")).isEqualTo("Wrong amount");
        assertThat(variable(c.processId(), "invoiceOutcome")).isEqualTo("CANCEL");
    }

    @Test
    void aNonApprovalTaskRequiresAnEligibleHuman() {
        Case c = startCase("48", TWO_DELEGATED_TASKS.replace("app:userTaskAction=\"REVIEW\"", "app:userTaskAction=\"COMPLETE\""),
                Map.of("requestType", "INVOICE_REVIEW"));
        var command = completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT"));
        assertThatThrownBy(() -> authorize(c, command)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getCode()).isEqualTo("TASK_NOT_CANDIDATE"));
    }

    private boolean waitingAt(Case c, String taskKey) {
        return tasks.createTaskQuery().processInstanceId(c.processId()).taskDefinitionKey(taskKey).count() == 1;
    }

    @Test
    void refusesOutputsTheTaskDoesNotDeclareOrThatAreReservedOrNotScalar() {
        Case c = startCase();

        for (Map<String, Object> outputs : java.util.List.<Map<String, Object>>of(Map.of("invoiceOutcome", "CANCEL"),
                Map.of("businessStatus", "APPROVED"), Map.of("invoiceNote", java.util.List.of("not", "scalar")))) {
            assertThatThrownBy(() -> deliver(c, completion(c, "reviewInvoice", outputs)))
                    .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        assertThat(waitingAt(c, "reviewInvoice")).isTrue();
    }

    @Test
    void refusesACompletionForAnOccurrenceThatHasChanged() {
        Case c = startCase();
        var stale = completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT"));
        var wrongRevision = new CompletionRequest(stale.taskId(), stale.processInstanceId(), stale.taskDefinitionKey(),
                stale.caseReference(), stale.caseNumber(), stale.expectedRevision() + 1, stale.commandId(),
                stale.humanActor(), stale.variables());

        assertThatThrownBy(() -> authorize(c, wrongRevision))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getCode()).isEqualTo("TASK_REVISION_CONFLICT"));
        assertThat(waitingAt(c, "reviewInvoice")).isTrue();
    }

    @Test
    void theSameCommandIsAcknowledgedOnceAndCannotBeReusedForDifferentContent() {
        Case c = startCase();
        var command = completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT"));

        assertThat(deliver(c, command).outcome()).isEqualTo("COMPLETED");
        assertThat(delegated.complete(command, SERVICE, c.trust(), null).outcome()).isEqualTo("ALREADY_COMPLETED");
        assertThat(waitingAt(c, "resolveInvoice")).as("the repeat did not complete the next task").isTrue();

        var reused = new CompletionRequest(command.taskId(), command.processInstanceId(), command.taskDefinitionKey(),
                command.caseReference(), command.caseNumber(), command.expectedRevision(), command.commandId(),
                command.humanActor(), Map.of("invoiceDecision", "RETURN"));
        assertThatThrownBy(() -> delegated.complete(reused, SERVICE, c.trust(), null))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getCode()).isEqualTo("COMMAND_REPLAY_CONFLICT"));
    }

    @Test
    void aDifferentServiceCannotSeeTheOwningServicesTask() {
        Case c = startCase();
        deliver(c, completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT")));

        assertThatThrownBy(() -> delegated.occurrence(c.processId(), "resolveInvoice", c.reference(), c.number(), "other-service", c.trust()))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(waitingAt(c, "resolveInvoice")).isTrue();
    }

    @Test
    void publicCompletionRejectsLegacyTaskWhileInternalCompletionRequiresOwningService(
            @Autowired ProcessEngine engine, @Autowired WorkflowCaseAccess caseAccess,
            @Autowired ExecutionContextResolver contexts, @Autowired ExecutionAuditService audit,
            @Autowired ExecutionIncidentService incidents, @Autowired UserDirectory directory,
            @Autowired DelegationService delegation, @Autowired GroupVotingService voting,
            @Autowired ApprovalCaseCreators approvalCreators) throws Exception {
        Case c = startCase();
        var occurrence = delegated.occurrence(c.processId(), "reviewInvoice", c.reference(), c.number(), SERVICE, c.trust());
        tasks.addCandidateGroup(occurrence.taskId(), CaseParticipantEventsTest.GROUP);
        var access = new TaskActionAccess(caseAccess, tasks, approvalCreators, audit);
        var userTasks = new WorkflowTaskService(tasks, history, contexts, audit, incidents,
                engine.getRepositoryService(), directory, delegation, voting, access, engine.getManagementService(), caseOrigin);
        var command = completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT"));

        ServiceJwt jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.verifyAnySubject("Bearer invoice-fixture", "workflow-service", ServiceOperationTrust.SCOPE))
                .thenReturn(new JWTClaimsSet.Builder().subject(SERVICE).build());
        when(jwt.verifyAnySubject("Bearer other-fixture", "workflow-service", ServiceOperationTrust.SCOPE))
                .thenReturn(new JWTClaimsSet.Builder().subject("other-service").build());
        var trust = new ServiceOperationTrust(jwt);
        var mvc = MockMvcBuilders.standaloneSetup(new WorkflowTaskController(userTasks),
                new ServiceOperationController(trust, delegated)).setControllerAdvice(new GlobalExceptionHandler()).build();
        var lookup = get("/api/v1/internal/task-operations/occurrence")
                .param("processInstanceId", c.processId()).param("taskDefinitionKey", "reviewInvoice")
                .param("caseReference", c.reference()).param("caseNumber", c.number())
                .header(ServiceJwt.HEADER, "Bearer invoice-fixture");
        mvc.perform(lookup).andExpect(status().isOk()).andExpect(jsonPath("$.assignee").value(nullValue()));
        tasks.setAssignee(occurrence.taskId(), CaseParticipantEventsTest.BOB);
        mvc.perform(lookup).andExpect(status().isOk()).andExpect(jsonPath("$.assignee").value(CaseParticipantEventsTest.BOB));
        var identity = new DelegationEntraTokens.Identity(CaseParticipantEventsTest.BOB, "");
        mvc.perform(post("/api/v1/tasks/{id}/complete", command.taskId())
                        .requestAttr(DelegationEntraTokens.Identity.class.getName(), identity)
                        .header("X-Actor", "assigned-reviewer").contentType("application/json")
                        .content("""
                                {"variables":{"invoiceDecision":"SUBMIT"}}
                                """))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TASK_SERVICE_BOUND"));

        String path = "/api/v1/internal/task-operations/complete";
        var json = new ObjectMapper();
        String body = json.writeValueAsString(command);
        mvc.perform(post(path).header("X-Actor", SERVICE).contentType("application/json").content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SERVICE_NOT_ALLOWED"));
        mvc.perform(post(path).header(ServiceJwt.HEADER, "Bearer other-fixture")
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COMMAND_NOT_AUTHORIZED"));
        var assigned = completion(c, "reviewInvoice", Map.of("invoiceDecision", "SUBMIT"));
        refuses(mvc, attestedBy(assigned, CaseParticipantEventsTest.CAROL), "TASK_NOT_ASSIGNEE");
        authorizeAsService(mvc, command).andExpect(status().isOk());
        mvc.perform(post(path).header(ServiceJwt.HEADER, "Bearer invoice-fixture")
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("COMPLETED"));

        var next = completion(c, "resolveInvoice", Map.of("invoiceOutcome", "CANCEL"));
        assertThat(next.taskDefinitionKey()).isEqualTo("resolveInvoice");
        assertThat(waitingAt(c, "resolveInvoice")).isTrue();
    }
}
