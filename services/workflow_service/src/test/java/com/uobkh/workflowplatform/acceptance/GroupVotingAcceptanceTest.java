package com.uobkh.workflowplatform.acceptance;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.workflowplatform.groupvoting.*;
import com.uobkh.workflowplatform.directory.*;
import com.uobkh.workflowplatform.delegation.DelegationAuthorization;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import org.flowable.engine.*;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={"spring.flyway.enabled=true","workflow.dependency-review.delay-ms=3600000","notification-service.outcomes.enabled=false","flowable.async-executor-activate=false"})
@Testcontainers(disabledWithoutDocker=true)
@org.springframework.test.annotation.DirtiesContext
class GroupVotingAcceptanceTest {
    private static final String PIF = "service:pif-service";
    private static final String PIF_LIST = "[\"" + PIF + "\"]";
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();
    private static final AtomicLong CASE_REFERENCES = new AtomicLong();
    private static final Pattern CASE_ROUTE = Pattern.compile("/api/v1/internal/cases/([1-9][0-9]{0,18})(/origin)?");
    @TempDir static Path configDirectory;
    private static HttpServer caseApi;
    private static volatile String creator;
    private static volatile String caseNumber;
    private static volatile int caseStatus;
    @Container static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine3.23")
            .withDatabaseName("voting_test").withUsername("workflow").withPassword("workflow_test");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        UserProofFixture.configure(r);
        r.add("spring.datasource.url",postgres::getJdbcUrl); r.add("spring.datasource.username",postgres::getUsername);
        r.add("spring.datasource.password",postgres::getPassword); r.add("flowable.database-schema",()->"flowable");
        r.add("case-api.base-url", () -> "http://127.0.0.1:" + caseApi.getAddress().getPort());
        r.add("execution-recovery.case-key-file", () -> caseKeyFile().toString());
        r.add("trusted-case-creators.file", () -> listFile().toUri().toString());
    }
    @BeforeAll static void startCaseApi() throws IOException {
        Files.writeString(listFile(), "[]");
        Files.writeString(caseKeyFile(), CASE_SERVICE_KEY);
        caseApi = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        caseApi.createContext("/api/v1/internal/cases/", exchange -> {
            try (exchange) {
                var route = CASE_ROUTE.matcher(exchange.getRequestURI().getPath());
                if (!route.matches()) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                if (!CASE_SERVICE_KEY.equals(exchange.getRequestHeaders().getFirst("X-Case-Service-Key"))) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                if (caseStatus != 200) {
                    exchange.sendResponseHeaders(caseStatus, -1);
                    return;
                }
                Map<String, ?> payload = route.group(2) != null
                        ? Map.of("caseNumber", caseNumber, "source", "pif-service",
                                "reference", route.group(1))
                        : Map.of("caseNumber", caseNumber, "createdBy", creator,
                                "payload", Map.of("createdBy", "spoof"));
                byte[] body = JSON.writeValueAsBytes(payload);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        caseApi.start();
    }
    @AfterAll static void stopCaseApi() {
        if (caseApi != null) caseApi.stop(0);
    }
    private static final String CASE_SERVICE_KEY = "voting-test-synthetic-case-service-key-01";
    private static Path listFile() { return configDirectory.resolve("creators.json"); }
    private static Path caseKeyFile() { return configDirectory.resolve("case-api.key"); }
    @MockitoBean ApprovalGroups groups;
    @MockitoBean UserDirectory directory;
    @Autowired CaseCreatorClient creators;
    @MockitoBean DelegationAuthorization auth;
    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired WorkflowTaskService commands;
    @Autowired com.uobkh.workflowplatform.serviceoperation.DelegatedTaskService delegated;
    @Autowired TaskService tasks;
    @Autowired RuntimeService runtime;
    @Autowired HistoryService history;
    @Autowired GroupVotingService voting;
    @Autowired JdbcTemplate db;
    @Autowired GroupVotingRecovery recovery;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    com.uobkh.workflowplatform.executionhistory.ExecutionAuditService audit;
    List<String> users;
    @BeforeEach void setup() throws IOException {
        Files.writeString(listFile(), "[]");
        caseNumber = "FIXTURE-CASE";
        caseStatus = 200;
        users = java.util.stream.IntStream.range(0,5).mapToObj(i -> "entra-11111111-1111-1111-1111-111111111111-"+UUID.randomUUID()).toList();
        creator = "entra-11111111-1111-1111-1111-111111111111-"+UUID.randomUUID();
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture","Fixture voters", users));
        when(directory.requireAvailable(anyString())).thenAnswer(call -> new DirectoryUser(call.getArgument(0),"Fixture voter",null,true));
        when(auth.entra()).thenReturn(true);
        when(auth.require(isNull(),anyString())).thenAnswer(call -> call.getArgument(1));
    }
    String start(int approvals,int rejections) {
        return start(approvals, rejections, false);
    }
    String start(int approvals,int rejections,boolean failing) {
        return start(approvals, rejections, failing, "");
    }
    private String start(int approvals, int rejections, boolean failing, String extraAttributes) {
        return start(approvals, rejections, failing, extraAttributes, Map.of());
    }

    private String start(int approvals, int rejections, boolean failing, String extraAttributes, Map<String, Object> variables) {
        String key="vote"+UUID.randomUUID().toString().replace("-", "");
        var draft=definitions.create(new CreateWorkflowRequest("Fixture voting",key,WorkflowType.MAIN,null),creator);
        String xml=(failing ? BpmnFixtures.userTaskWithFailingGateway(key,"Finance voting") : BpmnFixtures.reusableUserTask(key,"Finance voting")).replace("<bpmn:userTask ",
                "<bpmn:userTask app:approvalMode=\"GROUP_VOTING\" app:approvalGroupId=\"local-fixture\" app:approvalsRequired=\""+approvals+"\" app:rejectionsRequired=\""+rejections+"\" " + extraAttributes);
        definitions.saveDraft(draft.definition().id(),new SaveDraftRequest(xml,draft.draft().lockVersion()));
        definitions.publish(draft.definition().id(),creator);
        return executions.start(new StartProcessRequest(key,null,"FIXTURE-CASE",variables,ExecutionOrigin.CASE,nextReference()),creator,null).processInstanceId();
    }
    private static final Map<String, Object> EXTERNAL = Map.of("caseSource", "pif-service", "caseApplication", "PIF");

    @Test void casesVoteOnExternalCaseIsRefused() throws Exception {
        String process = start(2, 2, false, "", EXTERNAL);
        Task task = task(process, users.getFirst());
        var mvc = externalMvc();
        var identity = new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity(users.getFirst(), "");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/tasks/{id}", task.getId())
                        .requestAttr(identity.getClass().getName(), identity))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.groupVoting.canVote").value(false));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/tasks/{id}/complete", task.getId())
                        .requestAttr(identity.getClass().getName(), identity).contentType("application/json")
                        .content("{\"variables\":{\"approved\":true}}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("CASE_HANDLED_EXTERNALLY"));
        assertThat(task(process, users.getFirst()).getId()).isEqualTo(task.getId());
        assertThat(voting.taskVoting(task).approvals()).isZero();
    }

    @Test void approvalGroupChangeOnExternalCaseIsRefused() throws Exception {
        creator = users.getFirst();
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture", "Original", users.subList(0, 2)));
        String process = start(2, 1, false, "", EXTERNAL);
        Task task = tasks.createTaskQuery().processInstanceId(process).singleResult();
        var stage = voting.taskVoting(task);
        assertThat(stage.status()).isEqualTo("BLOCKED");
        var identity = new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity(creator, "sup");
        externalMvc().perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/tasks/{id}/approval-group", task.getId())
                        .requestAttr(identity.getClass().getName(), identity).header("X-Actor", creator).contentType("application/json")
                        .content(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                                Map.of("stageId", stage.stageId(), "groupId", "local-replacement", "reason", "Review"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("CASE_HANDLED_EXTERNALLY"));
        assertThat(voting.taskVoting(task).status()).isEqualTo("BLOCKED");
    }

    @Test void owningServiceCanSubmitAuthorizedExternalVote() throws IOException {
        creator = PIF;
        Files.writeString(listFile(), PIF_LIST);
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture", "Fixture voters", users.subList(0, 2)));
        String processId = start(2, 1, false, "", EXTERNAL);
        Task task = tasks.createTaskQuery().processInstanceId(processId).list().getFirst();
        var process = history.createHistoricProcessInstanceQuery().processInstanceId(processId).singleResult();
        var trust = new com.uobkh.workflowplatform.serviceoperation.ServiceOperationTrust(
                mock(com.uobkh.workflowplatform.access.ServiceJwt.class));
        var occurrence = delegated.occurrence(processId, task.getTaskDefinitionKey(), process.getReferenceId(),
                process.getBusinessKey(), task.getId(), "pif-service", trust);
        var command = new com.uobkh.workflowplatform.serviceoperation.DelegatedTaskDtos.CompletionRequest(
                task.getId(), processId, task.getTaskDefinitionKey(), process.getReferenceId(), process.getBusinessKey(),
                occurrence.revision(), UUID.randomUUID().toString(), task.getAssignee(), Map.of("approved", true));
        assertThat(delegated.authorize(command.authorization(), "pif-service", trust,
                UserProofFixture.proof(task.getAssignee(), process.getReferenceId()))
                .authorized()).isTrue();
        assertThat(delegated.complete(command, "pif-service", trust, null).outcome()).isEqualTo("COMPLETED");
        assertThat(db.queryForObject("SELECT count(*) FROM application.approval_vote WHERE task_id=? AND approved=TRUE",
                Long.class, task.getId())).isEqualTo(1);
        assertThat(tasks.createTaskQuery().processInstanceId(processId).count()).isEqualTo(1);
        assertThatThrownBy(() -> delegated.occurrence(processId, task.getTaskDefinitionKey(), process.getReferenceId(),
                process.getBusinessKey(), task.getId(), "pif-service", trust))
                .isInstanceOfSatisfying(com.uobkh.workflowplatform.common.api.ApiException.class,
                        error -> assertThat(error.getCode()).isEqualTo("TASK_OCCURRENCE_CONFLICT"));
    }

    private org.springframework.test.web.servlet.MockMvc externalMvc() {
        return org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                new com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController(commands),
                new GroupVotingRecoveryController(recovery))
                .setControllerAdvice(new com.uobkh.workflowplatform.common.api.GlobalExceptionHandler()).build();
    }

    private static String nextReference() { return Long.toString(CASE_REFERENCES.incrementAndGet()); }
    Task task(String process,String user) { return tasks.createTaskQuery().processInstanceId(process).taskAssignee(user).singleResult(); }
    void vote(String process,int user,boolean approve) { commands.complete(task(process,users.get(user)).getId(),Map.of("approved",approve),users.get(user),null); }
    String blocked() {
        creator=users.getFirst();
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture","Original group",users.subList(0,2)));
        when(groups.require("local-replacement")).thenReturn(new ApprovalGroups.Group("local-replacement","Replacement group",users));
        return start(2,1);
    }
    void change(String taskId,String stageId,String group,String role) {
        change(taskId, stageId, group, role, creator);
    }
    void change(String taskId,String stageId,String group,String role,String actor) {
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute(com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity.class.getName(),
                new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity(actor,role));
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));
        try { recovery.changeGroup(taskId,new GroupVotingRecovery.ChangeGroup(stageId,group,"Correct insufficient group"),actor,"fixture-recovery"); }
        finally {org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();}
    }
    @Test void serviceBoundVoteKeepsStageDetailsWithoutAdvertisingUserActions() {
        String process = start(2, 1, false, "app:delegatedService=\"invoice-service\" ");
        db.update("UPDATE application.case_start_identity SET origin_classified=FALSE WHERE process_instance_id=?", process);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute(com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity.class.getName(),
                new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity(users.getFirst(), ""));
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));
        try {
            var response = commands.get(task(process, users.getFirst()).getId());
            assertThat(response.canApprove()).isFalse();
            assertThat(response.groupVoting().status()).isEqualTo("PENDING");
            assertThat(response.groupVoting().canVote()).isFalse();
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }
    @Test void publishingRejectsThresholdsAboveMembershipAndLeavesTheDraftUnpublished() {
        String key="bounds"+UUID.randomUUID().toString().replace("-", "");
        var draft=definitions.create(new CreateWorkflowRequest("Threshold bounds",key,WorkflowType.MAIN,null),creator);
        String xml=BpmnFixtures.reusableUserTask(key,"Approval bounds").replace("<bpmn:userTask ",
                "<bpmn:userTask app:approvalMode=\"GROUP_VOTING\" app:approvalGroupId=\"local-fixture\" app:approvalsRequired=\"6\" app:rejectionsRequired=\"1\" ");
        definitions.saveDraft(draft.definition().id(),new SaveDraftRequest(xml,draft.draft().lockVersion()));
        assertThatThrownBy(()->definitions.publish(draft.definition().id(),creator))
                .isInstanceOf(com.uobkh.workflowplatform.common.api.ApiException.class)
                .hasMessageContaining("Approvals required cannot exceed the selected group's 5 members");
        assertThat(definitions.versions(draft.definition().id())).allSatisfy(version ->
                assertThat(version.status()).isEqualTo(com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus.DRAFT));
    }
    @Test void supervisorReplacesPausedGroupWithNativeVotersAndAuditsBothSnapshots() {
        String process=blocked(); var stage=voting.stages(process).getFirst();
        Task waiting=tasks.createTaskQuery().processInstanceId(process).singleResult();
        change(waiting.getId(),(String)stage.get("id"),"local-replacement","sup");
        assertThat(tasks.createTaskQuery().taskId(waiting.getId()).count()).isZero();
        assertThat(tasks.createTaskQuery().processInstanceId(process).count()).isEqualTo(4);
        assertThat(task(process,creator)).isNull();
        assertThat(runtime.getVariableLocal((String)stage.get("id"),"nrOfInstances")).isEqualTo(4);
        assertThat(runtime.getVariableLocal((String)stage.get("id"),"nrOfActiveInstances")).isEqualTo(4);
        assertThat(runtime.getVariableLocal((String)stage.get("id"),"nrOfCompletedInstances")).isEqualTo(0);
        assertThat(voting.stages(process)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("status","PENDING").containsEntry("groupName","Replacement group")
                .containsEntry("approvalsRequired",2).containsEntry("rejectionsRequired",1));
        var evidence=db.queryForMap("SELECT details::jsonb AS details FROM application.execution_audit_event WHERE process_instance_id=? AND event_type='GROUP_VOTING_GROUP_CHANGED'",process).get("details").toString();
        assertThat(evidence).contains("Original group","Replacement group","Correct insufficient group",waiting.getId(),"before","after");
        assertThatThrownBy(() -> change(waiting.getId(),(String)stage.get("id"),"local-replacement","sup")).hasMessageContaining("paused");
        vote(process,1,true); vote(process,2,true);
        assertThat(voting.stages(process).getFirst()).containsEntry("status","APPROVED").containsEntry("approvals",2L);
        assertThat(history.createHistoricProcessInstanceQuery().processInstanceId(process).finished().count()).isOne();
    }
    @Test void recoveryRejectsInsufficientGroupsAndUnverifiedOrNonSupervisorActors() {
        String process=blocked(); var stage=voting.stages(process).getFirst();
        Task waiting=tasks.createTaskQuery().processInstanceId(process).singleResult();
        assertThatThrownBy(() -> recovery.changeGroup(waiting.getId(),new GroupVotingRecovery.ChangeGroup((String)stage.get("id"),"local-replacement","Fixture reason"),creator,null)).hasMessageContaining("verified supervisor");
        assertThatThrownBy(() -> change(waiting.getId(),(String)stage.get("id"),"local-replacement","ta")).hasMessageContaining("verified supervisor");
        assertThatThrownBy(() -> change(waiting.getId(),(String)stage.get("id"),"local-fixture","sup")).hasMessageContaining("Insufficient");
        assertThat(voting.stages(process).getFirst()).containsEntry("status","BLOCKED").containsEntry("groupName","Original group");
        assertThat(tasks.createTaskQuery().taskId(waiting.getId()).count()).isOne();
    }
    @Test void recoveryCannotReplaceAnActiveOrDecidedStageOrASuspendedTask() {
        String process=start(2,1); var stage=voting.stages(process).getFirst();
        Task voter=task(process,users.getFirst());
        assertThatThrownBy(() -> change(voter.getId(),(String)stage.get("id"),"local-fixture","sup")).hasMessageContaining("paused");
        vote(process,0,true);
        assertThatThrownBy(() -> change(voter.getId(),(String)stage.get("id"),"local-fixture","sup")).hasMessageContaining("paused");
        String paused=blocked(); var pausedStage=voting.stages(paused).getFirst();
        Task waiting=tasks.createTaskQuery().processInstanceId(paused).singleResult();
        runtime.suspendProcessInstanceById(paused);
        assertThatThrownBy(() -> change(waiting.getId(),(String)pausedStage.get("id"),"local-replacement","sup")).hasMessageContaining("no longer active");
        assertThat(voting.stages(paused).getFirst()).containsEntry("status","BLOCKED");
    }
    @Test void auditFailureRollsBackRecoverySnapshotAndNativeTasks() {
        String process=blocked(); var stage=voting.stages(process).getFirst();
        Task waiting=tasks.createTaskQuery().processInstanceId(process).singleResult();
        doThrow(new IllegalStateException("Fixture audit unavailable")).when(audit).record(any(),eq("GROUP_VOTING_GROUP_CHANGED"),
                anyString(),anyString(),anyString(),eq("API"),eq("PENDING"),nullable(String.class),anyString(),anyMap());
        assertThatThrownBy(() -> change(waiting.getId(),(String)stage.get("id"),"local-replacement","sup")).hasMessageContaining("audit unavailable");
        assertThat(tasks.createTaskQuery().processInstanceId(process).list()).singleElement().satisfies(t -> assertThat(t.getId()).isEqualTo(waiting.getId()));
        assertThat(voting.stages(process).getFirst()).containsEntry("status","BLOCKED").containsEntry("groupName","Original group");
        assertThat(runtime.getVariableLocal((String)stage.get("id"),"nrOfInstances")).isEqualTo(1);
    }
    @Test void recoveryDirectoryOrCreatorFailureLeavesTheOriginalPausedSnapshotUntouched() {
        String process=blocked(); var stage=voting.stages(process).getFirst();
        String taskId=tasks.createTaskQuery().processInstanceId(process).singleResult().getId();
        when(directory.requireAvailable(anyString())).thenThrow(new IllegalStateException("Fixture directory unavailable"));
        assertThatThrownBy(() -> change(taskId,(String)stage.get("id"),"local-replacement","sup")).hasMessageContaining("could not be verified");
        assertThat(voting.stages(process).getFirst()).containsEntry("status","BLOCKED").containsEntry("groupName","Original group");
        assertThat(tasks.createTaskQuery().taskId(taskId).count()).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM application.execution_audit_event WHERE process_instance_id=? AND event_type='GROUP_VOTING_GROUP_CHANGED'",Long.class,process)).isZero();
    }
    @Test void concurrentRecoveryCommandsResumeOnlyOnce() throws Exception {
        String process=blocked(); var stage=voting.stages(process).getFirst();
        String taskId=tasks.createTaskQuery().processInstanceId(process).singleResult().getId();
        var start=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var jobs=new ArrayList<java.util.concurrent.Future<Boolean>>();
            for(int index=0;index<2;index++) jobs.add(pool.submit(() -> {
                start.await();
                try {change(taskId,(String)stage.get("id"),"local-replacement","sup");return true;}
                catch(RuntimeException rejected){return false;}
            }));
            start.countDown();int successes=0;
            for(var job:jobs) if(job.get(30,java.util.concurrent.TimeUnit.SECONDS))successes++;
            assertThat(successes).isOne();
        }
        assertThat(tasks.createTaskQuery().processInstanceId(process).count()).isEqualTo(4);
        assertThat(db.queryForObject("SELECT count(*) FROM application.execution_audit_event WHERE process_instance_id=? AND event_type='GROUP_VOTING_GROUP_CHANGED'",Long.class,process)).isOne();
    }
    @Test void mixedVotesWaitUntilApprovalThresholdThenCancelRemainingTasks() {
        String process=start(2,2);
        assertThat(voting.stages(process)).hasSize(1);
        assertThat(tasks.createTaskQuery().processInstanceId(process).count()).isEqualTo(5);
        vote(process,0,true); vote(process,1,false);
        assertThat(runtime.getVariable(process,"approved")).isNull();
        vote(process,2,true);
        assertThat(tasks.createTaskQuery().processInstanceId(process).count()).isZero();
        assertThat(voting.stages(process).getFirst()).containsEntry("status","APPROVED").containsEntry("approvals",2L).containsEntry("rejections",1L);
        assertThat(history.createHistoricVariableInstanceQuery().processInstanceId(process).variableName("approved").singleResult().getValue()).isEqualTo(true);
    }
    @Test void rejectionThresholdWinsAndAnotherPersonCannotVote() {
        String process=start(2,2);
        String id=task(process,users.getFirst()).getId();
        assertThatThrownBy(() -> commands.complete(id,Map.of("approved",true),users.get(1),null)).hasMessageContaining("assigned voter");
        assertThatThrownBy(() -> commands.claim(id,users.get(1))).hasMessageContaining("cannot be claimed");
        vote(process,0,false); vote(process,1,false);
        assertThat(voting.stages(process).getFirst()).containsEntry("status","REJECTED");
        assertThatThrownBy(() -> commands.complete(id,Map.of("approved",true),users.getFirst(),null)).hasMessageContaining("not found");
    }
    @Test void creatorExclusionBlocksAnInsufficientGroupWithoutAdvancing() {
        creator=users.getFirst();
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture","Two voters",users.subList(0,2)));
        String process=start(2,1);
        assertThat(tasks.createTaskQuery().processInstanceId(process).list()).singleElement().satisfies(task -> {
            assertThat(task.getAssignee()).isNull();
            assertThatThrownBy(() -> commands.complete(task.getId(),Map.of("approved",true),creator,null)).hasMessageContaining("blocked");
        });
        assertThat(voting.stages(process).getFirst()).containsEntry("status","BLOCKED");
        assertThat(db.queryForObject("SELECT count(*) FROM application.approval_vote WHERE stage_id=?",Integer.class,voting.stages(process).getFirst().get("id"))).isZero();
    }
    @Test void impossibleSplitThresholdsBlockBeforeAnyVotes() {
        String process=start(4,4);
        assertThat(voting.stages(process).getFirst()).containsEntry("status","BLOCKED");
    }
    @Test void duplicateVoteCannotIncreaseTheCountAndVotesAreAppendOnly() {
        String process=start(3,3);
        String task=task(process,users.getFirst()).getId();
        vote(process,0,true);
        assertThatThrownBy(() -> commands.complete(task,Map.of("approved",true),users.getFirst(),null)).hasMessageContaining("not found");
        assertThat(voting.stages(process).getFirst()).containsEntry("approvals",1L);
        assertThatThrownBy(() -> db.update("UPDATE application.approval_vote SET approved=false WHERE task_id=?",task)).hasMessageContaining("append-only");
    }
    @Test void downstreamEngineFailureRollsBackTheVoteAndStageOutcome() {
        String process=start(1,1,true);
        Task task=task(process,users.getFirst());
        assertThatThrownBy(() -> vote(process,0,true)).isInstanceOf(RuntimeException.class);
        assertThat(tasks.createTaskQuery().taskId(task.getId()).count()).isOne();
        assertThat(voting.stages(process).getFirst()).containsEntry("status","PENDING").containsEntry("approvals",0L);
        assertThat(runtime.getVariable(process,"approved")).isNull();
    }
    @Test void concurrentOppositeThresholdVotesHaveOneOutcome() throws Exception {
        String process=start(2,2);
        vote(process,0,true); vote(process,1,false);
        var first=task(process,users.get(2)); var second=task(process,users.get(3));
        var ready=new java.util.concurrent.CountDownLatch(2);
        var go=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var results=new ArrayList<java.util.concurrent.Future<Boolean>>();
            for(var entry:List.of(Map.entry(first,true),Map.entry(second,false))) results.add(pool.submit(() -> {
                ready.countDown(); go.await();
                try { commands.complete(entry.getKey().getId(),Map.of("approved",entry.getValue()),entry.getKey().getAssignee(),null); return true; }
                catch(RuntimeException closed) { return false; }
            }));
            assertThat(ready.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue(); go.countDown();
            int successful=0;
            for(var result:results) if(result.get(30,java.util.concurrent.TimeUnit.SECONDS)) successful++;
            assertThat(successful).isEqualTo(1);
        }
        assertThat(voting.stages(process).getFirst().get("status")).isIn("APPROVED","REJECTED");
        assertThat(tasks.createTaskQuery().processInstanceId(process).count()).isZero();
        var stage=voting.stages(process).getFirst();
        assertThat(((Number)stage.get("approvals")).longValue()+((Number)stage.get("rejections")).longValue()).isEqualTo(3);
    }
    @Test void recoveredReusableChildUsesOriginalRootCreatorAndReturnsOneAggregateOutcome() {
        creator=users.getFirst();
        String childKey="child"+UUID.randomUUID().toString().replace("-", "");
        var child=definitions.create(new CreateWorkflowRequest("Fixture child voting",childKey,WorkflowType.REUSABLE,null),creator);
        String xml=BpmnFixtures.reusableUserTask(childKey,"Child voting").replace("<bpmn:userTask ",
                "<bpmn:userTask app:approvalMode=\"GROUP_VOTING\" app:approvalGroupId=\"local-fixture\" app:approvalsRequired=\"2\" app:rejectionsRequired=\"1\" ");
        definitions.saveDraft(child.definition().id(),new SaveDraftRequest(xml,child.draft().lockVersion())); definitions.publish(child.definition().id(),creator);
        String parentKey="parent"+UUID.randomUUID().toString().replace("-", "");
        var parent=definitions.create(new CreateWorkflowRequest("Fixture parent",parentKey,WorkflowType.MAIN,null),creator);
        definitions.saveDraft(parent.definition().id(),new SaveDraftRequest(BpmnFixtures.parent(parentKey,"childCall",child.definition().id(),1),parent.draft().lockVersion()));
        definitions.publish(parent.definition().id(),creator);
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture","Small group",users.subList(0,2)));
        String process=executions.start(new StartProcessRequest(parentKey,null,"FIXTURE-CASE",Map.of("requestId","fixture"),ExecutionOrigin.CASE,nextReference()),creator,null).processInstanceId();
        var stage=voting.stages(process).getFirst();
        String childProcess=(String)stage.get("processInstanceId");
        assertThat(stage).containsEntry("status","BLOCKED");
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture","Corrected group",users));
        change(tasks.createTaskQuery().processInstanceId(childProcess).singleResult().getId(),(String)stage.get("id"),"local-fixture","sup");
        assertThat((List<?>)voting.stages(process).getFirst().get("members")).hasSize(4);
        assertThat(task(childProcess,creator)).isNull();
        vote(childProcess,1,true); vote(childProcess,2,true);
        assertThat(history.createHistoricProcessInstanceQuery().processInstanceId(process).finished().count()).isOne();
        assertThat(voting.stages(process).getFirst()).containsEntry("status","APPROVED");
    }
    @Test void repeatedVotingActivityCreatesANewIndependentSnapshot() {
        String key="loop"+UUID.randomUUID().toString().replace("-", "");
        var draft=definitions.create(new CreateWorkflowRequest("Fixture loop voting",key,WorkflowType.MAIN,null),creator);
        String xml=BpmnFixtures.definitions(key,"""
            <bpmn:startEvent id="start"/><bpmn:userTask id="approvalTask" name="Voting" app:approvalMode="GROUP_VOTING" app:approvalGroupId="local-fixture" app:approvalsRequired="1" app:rejectionsRequired="1"/>
            <bpmn:exclusiveGateway id="again" default="finish"/><bpmn:endEvent id="end"/>
            <bpmn:sequenceFlow id="startVote" sourceRef="start" targetRef="approvalTask"/>
            <bpmn:sequenceFlow id="voteAgain" sourceRef="approvalTask" targetRef="again"/>
            <bpmn:sequenceFlow id="loop" sourceRef="again" targetRef="approvalTask"><bpmn:conditionExpression xsi:type="bpmn:tFormalExpression">${repeat}</bpmn:conditionExpression></bpmn:sequenceFlow>
            <bpmn:sequenceFlow id="finish" sourceRef="again" targetRef="end"/>
            """);
        definitions.saveDraft(draft.definition().id(),new SaveDraftRequest(xml,draft.draft().lockVersion())); definitions.publish(draft.definition().id(),creator);
        String process=executions.start(new StartProcessRequest(key,null,"FIXTURE-CASE",Map.of("repeat",true),ExecutionOrigin.CASE,nextReference()),creator,null).processInstanceId();
        vote(process,0,true);
        assertThat(voting.stages(process)).hasSize(2);
        assertThat(voting.stages(process).get(1)).containsEntry("status","PENDING").containsEntry("approvals",0L);
        runtime.setVariable(process,"repeat",false); vote(process,1,true);
        assertThat(history.createHistoricProcessInstanceQuery().processInstanceId(process).finished().count()).isOne();
    }
    @Test void caseCreatorReadUsesTheOriginalFieldAndRejectsMismatchedCaseNumbers() {
        assertThat(creators.creator("123","FIXTURE-CASE")).isEqualTo(creator);
        assertThatThrownBy(() -> creators.creator("123","OTHER-CASE")).hasMessageContaining("could not be verified");
    }

    @ParameterizedTest
    @ValueSource(strings = {"service:unlisted", "local-alice"})
    void unlistedServiceAndLocalCreatorsLeaveTheStageBlocked(String unlisted) throws IOException {
        Files.writeString(listFile(), PIF_LIST);
        creator = unlisted;
        assertBlocked(start(2, 2));
    }

    @Test void editsTakeEffectAtStageEntryWithoutRestart() throws IOException {
        creator = PIF;
        assertBlocked(start(2, 2));

        Files.writeString(listFile(), PIF_LIST);
        String pending = start(2, 2);
        assertVoters(pending, PIF, users);

        Files.writeString(listFile(), "[]");
        assertBlocked(start(2, 2));
        assertVoters(pending, PIF, users);

        Files.writeString(listFile(), PIF_LIST);
        assertVoters(start(2, 2), PIF, users);
        Files.writeString(listFile(), "[");
        assertBlocked(start(2, 2));

        Files.writeString(listFile(), PIF_LIST);
        assertVoters(start(2, 2), PIF, users);
        Files.writeString(listFile(), "[\"" + PIF + "\",\"" + users.getFirst() + "\"]");
        assertBlocked(start(2, 2));
    }

    @Test void supervisorCanRecoverExistingStageAfterListingItsCreator() throws IOException {
        creator = PIF;
        String process = start(2, 2);
        assertBlocked(process);
        String stageId = (String) voting.stages(process).getFirst().get("id");
        String taskId = tasks.createTaskQuery().processInstanceId(process).singleResult().getId();
        String supervisor = users.getFirst();
        assertThatThrownBy(() -> change(taskId, stageId, "local-fixture", "sup", supervisor))
                .hasMessageContaining("could not be verified");

        Files.writeString(listFile(), PIF_LIST);
        assertBlocked(process);
        change(taskId, stageId, "local-fixture", "sup", supervisor);
        assertVoters(process, PIF, users);
        assertThat(tasks.createTaskQuery().taskId(taskId).count()).isZero();
    }

    @Test void verifiedPersonCreatorIsExcludedWithAServiceListed() throws IOException {
        Files.writeString(listFile(), PIF_LIST);
        creator = users.getFirst();
        assertVoters(start(2, 2), creator, users.subList(1, users.size()));
    }

    @Test void listingDoesNotOverrideCaseNumberMismatchOrCaseApiFailure() throws IOException {
        Files.writeString(listFile(), PIF_LIST);
        creator = PIF;
        caseNumber = "UNRELATED-CASE";
        assertBlocked(start(2, 2));

        caseNumber = "FIXTURE-CASE";
        caseStatus = 503;
        assertBlocked(start(2, 2));
    }

    private void assertBlocked(String process) {
        assertThat(voting.stages(process).getFirst()).containsEntry("status", "BLOCKED")
                .containsEntry("blockedReason", "Approval group or original case creator could not be verified; operator review is required");
        assertThat(storedCreator(process)).isNull();
        assertThat(tasks.createTaskQuery().processInstanceId(process).list()).singleElement()
                .satisfies(task -> assertThat(task.getAssignee()).isNull());
    }

    private void assertVoters(String process, String expectedCreator, List<String> eligible) {
        assertThat(voting.stages(process).getFirst()).containsEntry("status", "PENDING");
        assertThat(storedCreator(process)).isEqualTo(expectedCreator);
        assertThat(tasks.createTaskQuery().processInstanceId(process).list()).extracting(Task::getAssignee)
                .containsExactlyInAnyOrderElementsOf(eligible);
    }

    private String storedCreator(String process) {
        return db.queryForObject("SELECT creator_id FROM application.approval_vote_stage WHERE root_process_id=?",
                String.class, process);
    }

}
