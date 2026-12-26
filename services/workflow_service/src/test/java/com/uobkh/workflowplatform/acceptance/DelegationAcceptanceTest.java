package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.delegation.*;
import com.uobkh.workflowplatform.delegation.DelegationModels.*;
import com.uobkh.workflowplatform.directory.*;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import org.flowable.engine.*;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.uobkh.workflowplatform.delegation.DelegationModels.ZONE;

@SpringBootTest(properties={"spring.flyway.enabled=true","delegation.enabled=true","delegation.period-times-enabled=true","delegation.wake-enabled=false","delegation.delay-ms=3600000","delegation.alert-delay-ms=3600000","workflow.dependency-review.delay-ms=3600000","notification-service.outcomes.enabled=false","flowable.async-executor-activate=false"})
@Testcontainers(disabledWithoutDocker=true)
@org.springframework.test.annotation.DirtiesContext
@Import(DelegationAcceptanceTest.TimeConfiguration.class)
class DelegationAcceptanceTest {
    static final Instant BASE=Instant.parse("2026-10-16T04:00:00Z");
    static final LocalDate DAY=LocalDate.of(2026,10,16);
    static final UUID GROUP=UUID.fromString("10000000-0000-0000-0000-000000000001");
    static final String KEY="synthetic_delegation_fixture_credential_123456789";
    static final Path KEY_FILE=key();
    static Path key(){try{Path p=Files.createTempFile("delegation-fixture-",".key");Files.writeString(p,KEY);return p;}catch(Exception e){throw new IllegalStateException(e);}}
    @Container static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:18.6-alpine3.23").withDatabaseName("delegation_test").withUsername("workflow").withPassword("workflow_test");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);r.add("spring.datasource.password",postgres::getPassword);r.add("flowable.database-schema",()->"flowable");r.add("flowable.database-schema-update",()->"true");r.add("delegation.gateway-key-file",KEY_FILE::toString);}
    @TestConfiguration static class TimeConfiguration {@Bean @Primary MutableClock delegationClock(){return new MutableClock();}}
    static class MutableClock extends Clock {Instant now=BASE;public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return this;}public Instant instant(){return now;}}
    @Autowired MutableClock clock;
    @MockitoBean UserDirectory directory;
    @MockitoBean com.uobkh.workflowplatform.access.WorkbenchRbac rbac;
    @MockitoBean com.uobkh.workflowplatform.groupvoting.CaseCreatorClient caseCreator;
    @Autowired DelegationService service;
    @Autowired DelegationRepository repository;
    @Autowired com.uobkh.workflowplatform.caseinteraction.CaseParticipantProjection participantProjection;
    @Autowired DelegationWorker worker;
    @Autowired DelegationAuthorization authorization;
    @Autowired DelegationController controller;
    @Autowired WorkflowDefinitionService definitions;
    @Autowired com.uobkh.workflowplatform.authoring.PersonalDraftService personalDrafts;
    @Autowired com.uobkh.workflowplatform.authoring.PersonalDraftTests personalTests;
    @Autowired WorkflowExecutionService executions;
    @Autowired WorkflowTaskService commands;
    @Autowired TaskService tasks;
    @Autowired RuntimeService runtime;
    @Autowired HistoryService history;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager contextTransactions;
    String owner,delegate,other;
    Map<String,DirectoryProfile> profiles;
    @BeforeEach void setup(){
        clock.now=BASE;
        for(var process:runtime.createProcessInstanceQuery().list())if(history.createHistoricProcessInstanceQuery().processInstanceId(process.getId()).singleResult().getSuperProcessInstanceId()==null)runtime.deleteProcessInstance(process.getId(),"disposable test cleanup");
        for(String table:List.of("delegation_work","delegation_task_transfer","delegation_rule","unavailable_period","delegation_user_lock","delegation_alert_outbox"))jdbc.update("DELETE FROM application."+table);
        owner=id();delegate=id();other=id();profiles=new HashMap<>();
        for(String user:List.of(owner,delegate,other))profiles.put(user,new DirectoryProfile(user,user.equals(owner)?"Fixture original user":user.equals(delegate)?"Fixture delegate":"Fixture supervisor",null,true,"Singapore","Fixture Finance","Member"));
        when(rbac.context(anyString())).thenAnswer(call->new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(call.getArgument(0),List.of(),List.of()));
        when(directory.profile(anyString())).thenAnswer(call->Objects.requireNonNull(profiles.get(call.getArgument(0))));
        when(directory.groups(anyString())).thenReturn(List.of(new DirectoryGroup(GROUP.toString(),"Fixture group")));
        when(directory.departmentUsers(anyString(),anyString(),nullable(String.class))).thenAnswer(call->new UserDirectory.ProfilePage(
                profiles.values().stream().filter(p->p.department().equals(call.getArgument(0))).toList(),null));
    }
    @AfterAll static void cleanup()throws Exception{Files.deleteIfExists(KEY_FILE);}
    String id(){return "entra-11111111-1111-1111-1111-111111111111-"+UUID.randomUUID();}
    SavePeriod input(LocalDate from,LocalDate to,boolean cover){return new SavePeriod(from,to,null,cover?List.of(new CoverInput(GROUP,delegate)):List.of(),null);}
    com.uobkh.workflowplatform.delegation.DelegationModels.Period save(boolean cover){return service.save(owner,owner,"",null,input(DAY,DAY.plusDays(2),cover),"fixture-trace");}
    String workflow(String action,boolean group){
        return workflow(action,group,false);
    }
    String workflow(String action,boolean group,boolean serviceCompleted){
        String key="delegation"+UUID.randomUUID().toString().replace("-","");
        var definition=definitions.create(new CreateWorkflowRequest("Fixture cover",key,WorkflowType.MAIN,null),owner);
        String xml=BpmnFixtures.reusableUserTask(key,"Fixture decision").replace("<bpmn:userTask ","<bpmn:userTask app:userTaskAction=\""+action+"\" "+(group?"app:candidateGroup=\"${approverGroup}\" ":"app:assignee=\"${approverUser}\" "));
        if(serviceCompleted)xml=xml.replace("<bpmn:userTask ","<bpmn:userTask app:delegatedService=\"pif-service\" ");
        definitions.saveDraft(definition.definition().id(),new SaveDraftRequest(xml,definition.draft().lockVersion()));definitions.publish(definition.definition().id(),owner);return key;
    }
    Task start(String action,boolean group){return start(action,group,ExecutionOrigin.API);}
    String personalTest(String key,Map<String,Object> variables) {
        var definition=definitions.list(WorkflowType.MAIN,null).stream().filter(item->item.key().equals(key)).findFirst().orElseThrow();
        var actor=new com.uobkh.workflowplatform.authoring.AuthoringAccess.Actor(owner,true,true);
        var kind=com.uobkh.workflowplatform.authoring.PersonalDraftService.Kind.WORKFLOW;
        var opened=personalDrafts.open(kind,definition.id(),actor);
        var submitted=personalDrafts.submit(kind,definition.id(),actor,new com.uobkh.workflowplatform.authoring.PersonalDraftService.Command(opened.draft().revision(),"Submitted fixture test"));
        return personalTests.start(definition.id(),submitted.draft().id(),submitted.draft().revision(),submitted.contentSha256(),actor,"FIXTURE-CASE",variables);
    }
    Task start(String action,boolean group,ExecutionOrigin origin) {
        String key=workflow(action,group);var variables=Map.<String,Object>of("approverUser",owner,"approverGroup",GROUP.toString());
        String process=origin==ExecutionOrigin.TEST?personalTest(key,variables):executions.start(new StartProcessRequest(key,1,"FIXTURE-CASE",variables,origin,origin==ExecutionOrigin.CASE?UUID.randomUUID().toString():null),owner,"start-fixture").processInstanceId();
        return tasks.createTaskQuery().processInstanceId(process).singleResult();
    }
    void drain(){for(int i=0;i<4;i++){worker.tick();clock.now=clock.now.plusSeconds(5);}}
    @Test void crossDepartmentCoverRequiresCurrentRbacSuperadminAndRetainsOtherChecks(){
        var original=profiles.get(delegate);profiles.put(delegate,new DirectoryProfile(delegate,original.name(),null,true,"Singapore","Fixture Operations","Member"));
        assertThatThrownBy(()->service.save(owner,owner,"sup",null,input(DAY,DAY,true),null)).isInstanceOf(ApiException.class);
        when(rbac.context(owner)).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(owner,List.of("superadmin"),List.of()));
        var period=service.save(owner,owner,"sup",null,input(DAY,DAY,true),null);
        assertThat(period.covers().getFirst().departmentOverrideActor()).isEqualTo(owner);
        service.validateRule(period.covers().getFirst(),period);
        when(rbac.context(owner)).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(owner,List.of(),List.of()));
        assertThatThrownBy(()->service.validateRule(period.covers().getFirst(),period)).isInstanceOf(ApiException.class);
    }
    @Test void recordsUnavailableDatesWithoutCoverOrPendingWorkAndAllowsMissingDepartment(){
        var current=profiles.get(owner);profiles.put(owner,new DirectoryProfile(owner,current.name(),null,true,"Singapore","","Member"));
        var p=save(false);assertThat(p.covers()).isEmpty();assertThat(p.status()).isEqualTo("ACTIVE");
        assertThatThrownBy(()->save(true)).isInstanceOf(ApiException.class).hasMessageContaining("department");
    }
    @Test void onlyThePersistedOwnerCanCreateUpdateOrCancelEvenThroughDirectHttp()throws Exception{
        var period=save(false);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new com.uobkh.workflowplatform.common.api.GlobalExceptionHandler()).build();
        String body="{\"fromDate\":\"2026-10-16\",\"toDate\":\"2026-10-18\",\"revision\":1,\"covers\":[],\"reason\":\"Fixture reason\"}";
        for(String role:List.of("","sup","hod","superadmin")){
            for(String selected:List.of(owner,other)){
                var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/delegation/periods/"+period.id())
                        .param("ownerId",selected).header("X-Actor",other).header("X-Delegation-Key",KEY).header("X-User-Roles",role)
                        .contentType("application/json").content(body)).andReturn().getResponse();
                assertThat(response.getStatus()).isEqualTo(403);
            }
            assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/delegation/periods").param("ownerId",owner)
                    .header("X-Actor",other).header("X-Delegation-Key",KEY).header("X-User-Roles",role).contentType("application/json").content(body)).andReturn().getResponse().getStatus()).isEqualTo(403);
            assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/delegation/periods/"+period.id()+"/cancel")
                    .header("X-Actor",other).header("X-Delegation-Key",KEY).header("X-User-Roles",role).contentType("application/json").content("{\"revision\":1,\"reason\":\"Fixture reason\"}")).andReturn().getResponse().getStatus()).isEqualTo(403);
        }
        assertThat(repository.find(period.id()).orElseThrow().revision()).isOne();
        assertThat(service.save(owner,owner,"",period.id(),new SavePeriod(DAY,DAY.plusDays(3),1L,List.of(),null),"owner-update").revision()).isEqualTo(2);
        assertThat(service.cancel(owner,"",period.id(),new CancelPeriod(2,null),"owner-cancel").cancelled()).isTrue();
    }
    @Test void publicReadsAuditAndCoveringApplyOwnerScopeBeforeCountsAndPaging()throws Exception{
        var period=save(true);Task task=start("APPROVAL",false);drain();
        var filter=new AuditFilter(null,null,period.id(),null,null,null,null,null,null,null,null);
        assertThat(repository.scopedPendingAuditPage(Set.of(other),filter,0,1).totalElements()).isZero();
        assertThat(repository.scopedPendingAuditPage(Set.of(owner),filter,0,1).totalElements()).isPositive();
        assertThat(repository.covering(delegate,Set.of(delegate),0,1).totalElements()).isZero();
        assertThat(repository.covering(delegate,Set.of(owner,delegate),0,1).items()).extracting(DelegationModels.Period::id).containsExactly(period.id());
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new com.uobkh.workflowplatform.common.api.GlobalExceptionHandler()).build();
        for(String endpoint:List.of("periods","metadata","attention")){
            var request=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/"+endpoint).param("ownerId",owner)
                    .header("X-Actor",other).header("X-Delegation-Key",KEY);
            assertThat(mvc.perform(request).andReturn().getResponse().getStatus()).isEqualTo(403);
            assertThat(mvc.perform(request.header("X-User-Roles","hod")).andReturn().getResponse().getStatus()).isEqualTo(200);
            var old=profiles.get(other);profiles.put(other,new DirectoryProfile(other,old.name(),null,true,"Singapore","Other department","Member"));
            assertThat(mvc.perform(request).andReturn().getResponse().getStatus()).isEqualTo(403);
            profiles.put(other,old);
        }
        var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/audit/export").param("ownerId",owner)
                .header("X-Actor",delegate).header("X-Delegation-Key",KEY)).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult()).isNotNull();
    }
    @Test void testExecutionSkipsCoverBeforeDirectoryReadsAndRecordsOnlyOneAudit() {
        var period=save(true);Task task=start("APPROVAL",false,ExecutionOrigin.TEST);
        doThrow(new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"DIRECTORY_UNAVAILABLE","Fixture outage")).when(directory).profile(anyString());
        clearInvocations(directory);
        drain();drain();verifyNoInteractions(directory);
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        assertThat(repository.transfer(task.getId())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event WHERE task_id=? AND action='TASK_COVER_SKIPPED_TEST'",Long.class,task.getId())).isOne();
        var event=repository.auditPage(owner,false,new AuditFilter(null,null,period.id(),task.getId(),null,null,null,null,null,null,null),0,25).items().getFirst();
        assertThat(event.executionOrigin()).isEqualTo("TEST");assertThat(event.caseNumber()).isNull();assertThat(event.reason()).isEqualTo("TEST_EXECUTION");
        assertThat(event.businessKey()).isEqualTo("FIXTURE-CASE");
        assertThat(event.summary()).contains("Not delegated because this is a workflow test execution");
        commands.complete(task.getId(),Map.of("approved",true),owner,"test-action",KEY,"");
        assertThat(tasks.createTaskQuery().taskId(task.getId()).count()).isZero();
    }
    @Test void existingAutomaticTestCoverReturnsToOriginalOwnerAndRemainsAuditable() {
        var period=save(true);Task task=start("APPROVAL",false,ExecutionOrigin.TEST);var rule=period.covers().getFirst();
        tasks.setAssignee(task.getId(),delegate);
        repository.putTransfer(new Transfer(task.getId(),rule.id(),period.id(),owner,delegate,task.getName(),"APPROVAL",task.getProcessInstanceId(),task.getProcessInstanceId(),"FIXTURE-CASE","ACTIVE"));
        assertThatThrownBy(()->commands.complete(task.getId(),Map.of("approved",true),delegate,"pending",KEY,"")).hasMessageContaining("being removed");
        clearInvocations(directory);drain();drain();verifyNoInteractions(directory);
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("RETURNED");
        var event=repository.auditPage(owner,false,new AuditFilter(null,null,period.id(),task.getId(),null,null,"TASK_COVER_SKIPPED_TEST",null,null,null,null),0,25).items().getFirst();
        assertThat(event.beforeValues()).containsEntry("effectiveAssignee",delegate);
        assertThat(event.afterValues()).containsEntry("effectiveAssignee",owner).containsEntry("automaticCoverRemoved",true);
    }
    @Test void delegationStatusAloneRefreshesCaseParticipants() {
        var period=save(true);var rule=period.covers().getFirst();
        String process=executions.start(new StartProcessRequest(workflow("APPROVAL",false),1,"STATUS-ONLY",
                Map.of("approverUser",owner),ExecutionOrigin.CASE,"987654")).processInstanceId();
        var task=tasks.createTaskQuery().processInstanceId(process).singleResult();
        tasks.setAssignee(task.getId(),delegate);
        long assigned=participantProjection.read(987654,process,task.getId()).sequence();
        repository.putTransfer(new Transfer(task.getId(),rule.id(),period.id(),owner,delegate,task.getName(),"APPROVAL",process,process,"STATUS-ONLY","ACTIVE"));
        var covered=participantProjection.read(987654,process,task.getId());
        assertThat(covered.sequence()).isGreaterThan(assigned);
        assertThat(covered.participants()).extracting(com.uobkh.workflowplatform.caseinteraction.CaseParticipantProjection.Principal::role)
                .contains("DELEGATOR","DELEGATE");
        repository.transferState(task.getId(),"SUPERSEDED");
        var ended=participantProjection.read(987654,process,task.getId());
        assertThat(ended.sequence()).isGreaterThan(covered.sequence());
        assertThat(ended.participants()).extracting(com.uobkh.workflowplatform.caseinteraction.CaseParticipantProjection.Principal::role)
                .doesNotContain("DELEGATOR","DELEGATE");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void verifiedDelegateRemainsACompleterOnBothTaskServicePaths(boolean recordProcess) {
        save(true);
        long caseId = recordProcess ? 987655 : 987656;
        when(caseCreator.creator(Long.toString(caseId),"COVER-COMPLETION")).thenReturn(other);
        String process=executions.start(new StartProcessRequest(workflow("APPROVAL",false),1,"COVER-COMPLETION",
                Map.of("approverUser",owner),ExecutionOrigin.CASE,Long.toString(caseId))).processInstanceId();
        drain();
        var task=tasks.createTaskQuery().processInstanceId(process).singleResult();
        assertThat(task.getAssignee()).isEqualTo(delegate);
        assertThat(participantProjection.read(caseId,process,task.getId()).participants())
                .anyMatch(principal -> principal.role().equals("DELEGATOR") && principal.principalId().equals(owner));
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity(delegate,""));
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));
        try {
            if (recordProcess) commands.complete(task.getId(),Map.of("approved",true),delegate,"fixture");
            else commands.complete(task.getId(),Map.of("approved",true),delegate,"fixture",KEY,"");
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
        var snapshot=participantProjection.read(caseId,process,task.getId());
        assertThat(snapshot.ended()).isTrue();
        assertThat(snapshot.participants()).containsExactlyInAnyOrder(
                new com.uobkh.workflowplatform.caseinteraction.CaseParticipantProjection.Principal("USER",owner,"DELEGATOR",null,null),
                new com.uobkh.workflowplatform.caseinteraction.CaseParticipantProjection.Principal("USER",delegate,"COMPLETED_BY",null,null));
    }
    @Test void testCoverExclusionPreservesIndependentReassignment() {
        var period=save(true);Task task=start("REVIEW",false,ExecutionOrigin.TEST);var rule=period.covers().getFirst();
        repository.putTransfer(new Transfer(task.getId(),rule.id(),period.id(),owner,delegate,task.getName(),"REVIEW",task.getProcessInstanceId(),task.getProcessInstanceId(),null,"ACTIVE"));
        tasks.setAssignee(task.getId(),other);drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(other);
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("SUPERSEDED");
    }
    @Test void rootTestOriginAlsoExcludesReusableChildTasks() {
        save(true);
        String childKey="child"+UUID.randomUUID().toString().replace("-","");
        var child=definitions.create(new CreateWorkflowRequest("Fixture reusable test",childKey,WorkflowType.REUSABLE,null),owner);
        String xml=BpmnFixtures.reusableUserTask(childKey,"Fixture child approval").replace("<bpmn:userTask ","<bpmn:userTask app:assignee=\""+owner+"\" ");
        definitions.saveDraft(child.definition().id(),new SaveDraftRequest(xml,child.draft().lockVersion()));definitions.publish(child.definition().id(),owner);
        String parentKey="parent"+UUID.randomUUID().toString().replace("-","");
        var parent=definitions.create(new CreateWorkflowRequest("Fixture test parent",parentKey,WorkflowType.MAIN,null),owner);
        definitions.saveDraft(parent.definition().id(),new SaveDraftRequest(BpmnFixtures.parent(parentKey,"childCall",child.definition().id(),1),parent.draft().lockVersion()));definitions.publish(parent.definition().id(),owner);
        String root=personalTest(parentKey,Map.of("requestId","fixture"));
        Task task=tasks.createTaskQuery().taskAssignee(owner).singleResult();drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        var event=repository.auditPage(owner,false,new AuditFilter(null,null,null,task.getId(),null,null,"TASK_COVER_SKIPPED_TEST",null,null,null,null),0,25).items().getFirst();
        assertThat(event.rootProcessInstanceId()).isEqualTo(root);assertThat(event.executionOrigin()).isEqualTo("TEST");assertThat(event.caseNumber()).isNull();
    }
    @Test void caseNumberIsProjectedOnlyFromExplicitNativeCaseOriginAndExported() throws Exception {
        save(true);Task real=start("APPROVAL",false,ExecutionOrigin.CASE);Task api=start("APPROVAL",false);drain();
        assertThat(tasks.createTaskQuery().taskId(real.getId()).singleResult().getAssignee()).isEqualTo(delegate);
        var realEvent=repository.auditPage(owner,false,new AuditFilter(null,null,null,real.getId(),null,null,"TASK_COVER_APPLIED",null,null,null,null),0,25).items().getFirst();
        var apiEvent=repository.auditPage(owner,false,new AuditFilter(null,null,null,api.getId(),null,null,"TASK_COVER_APPLIED",null,null,null,null),0,25).items().getFirst();
        assertThat(realEvent.caseNumber()).isEqualTo("FIXTURE-CASE");assertThat(realEvent.executionOrigin()).isEqualTo("CASE");
        assertThat(apiEvent.businessKey()).isEqualTo("FIXTURE-CASE");assertThat(apiEvent.caseNumber()).isNull();
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        var csv=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/audit/export")
                .header("X-Actor",owner).header("X-Delegation-Key",KEY).param("taskId",real.getId())).andReturn().getResponse();
        assertThat(csv.getStatus()).isEqualTo(200);assertThat(csv.getContentAsString()).contains("Execution origin,Case number","\"CASE\",\"FIXTURE-CASE\"");
    }
    @Test void verifiedDelegateHintsWorkInGatewayKeyModeAndExpireWithoutWrites() {
        Task task=start("REVIEW",false);var period=save(true);drain();
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity(delegate,""));
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));
        try {
            String before=auditFingerprint(period.id());
            assertThat(service.canActTask(task.getId(),delegate,"",false)).isTrue();
            assertThat(service.canActTask(task.getId(),delegate,"",true)).isFalse();
            assertThat(service.canActTask(task.getId(),owner,"",false)).isFalse();
            clock.now=period.endsAt();
            assertThat(service.canActTask(task.getId(),delegate,"",false)).isFalse();
            assertThat(auditFingerprint(period.id())).isEqualTo(before);
        } finally { org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes(); }
    }
    @Test void coversExistingApprovalAndFutureReviewWithClearOriginalAndActualActorAudit(){
        Task existing=start("APPROVAL",false);var p=save(true);drain();
        assertThat(tasks.createTaskQuery().taskId(existing.getId()).singleResult().getAssignee()).isEqualTo(delegate);
        assertThatThrownBy(()->commands.complete(existing.getId(),Map.of("approved",true),owner,"denied",KEY,"")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->commands.complete(existing.getId(),Map.of("approved",true),delegate,"spoof",null,"sup")).isInstanceOf(ApiException.class);
        commands.complete(existing.getId(),Map.of("approved",true),delegate,"decision-trace",KEY,"");
        assertThat(repository.transfer(existing.getId()).orElseThrow().status()).isEqualTo("COMPLETED");
        var event=jdbc.queryForMap("SELECT actor_id,owner_id,delegate_id,summary,trace_id FROM application.delegation_audit_event WHERE period_id=? AND action='DELEGATED_TASK_APPROVED'",p.id());
        assertThat(event).containsEntry("actor_id",delegate).containsEntry("owner_id",owner).containsEntry("delegate_id",delegate).containsEntry("trace_id","decision-trace");
        assertThat(event.get("summary").toString()).contains("on behalf of","Fixture original user");
        Task review=start("REVIEW",false);drain();assertThat(tasks.createTaskQuery().taskId(review.getId()).singleResult().getAssignee()).isEqualTo(delegate);
    }
    @Test void activeCoverSkipsServiceBoundTasksAndSupervisorsCannotReassignThem() {
        Task ordinary = start("APPROVAL", false);
        save(true);
        for (String action : List.of("REVIEW", "APPROVAL")) {
            String key = workflow(action, false, true);
            String process = executions.start(new StartProcessRequest(key, 1, "SERVICE-COVER", Map.of("approverUser", owner)))
                    .processInstanceId();
            Task serviceTask = tasks.createTaskQuery().processInstanceId(process).singleResult();
            drain();
            assertThat(tasks.createTaskQuery().taskId(serviceTask.getId()).singleResult().getAssignee()).isEqualTo(owner);
            assertThat(repository.transfer(serviceTask.getId())).isEmpty();
            var request = new org.springframework.mock.web.MockHttpServletRequest();
            request.setAttribute(DelegationEntraTokens.Identity.class.getName(), new DelegationEntraTokens.Identity(other, "sup"));
            org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                    new org.springframework.web.context.request.ServletRequestAttributes(request));
            try {
                assertThatThrownBy(() -> commands.assign(serviceTask.getId(), delegate, other, "manual-assignment", KEY, ""))
                        .isInstanceOfSatisfying(ApiException.class, error -> {
                            assertThat(error.getStatus().value()).isEqualTo(403);
                            assertThat(error.getCode()).isEqualTo("TASK_SERVICE_BOUND");
                        });
            } finally {
                org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
            }
            drain();
            assertThat(tasks.createTaskQuery().taskId(serviceTask.getId()).singleResult().getAssignee()).isEqualTo(owner);
            assertThat(repository.transfer(serviceTask.getId())).isEmpty();
        }
        assertThat(tasks.createTaskQuery().taskId(ordinary.getId()).singleResult().getAssignee()).isEqualTo(delegate);
    }
    @Test void activationIsAutomaticAndExpiredAuthorityIsDeniedBeforeWorkerReturnsTask(){
        var p=service.save(owner,owner,"",null,input(DAY.plusDays(1),DAY.plusDays(1),true),"scheduled");Task task=start("APPROVAL",false);drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        clock.now=BASE.plus(Duration.ofDays(1));drain();assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(delegate);
        clock.now=BASE.plus(Duration.ofDays(2));
        assertThatThrownBy(()->commands.complete(task.getId(),Map.of("approved",true),delegate,"expired",KEY,"")).isInstanceOf(ApiException.class).hasMessageContaining("no longer active");
        drain();assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("RETURNED");
    }
    @Test void cancellationReturnsWorkAndRejectsOtherUsersIncludingSupervisors(){
        var p=save(true);Task task=start("APPROVAL",false);drain();
        assertThatThrownBy(()->service.cancel(other,"",p.id(),new CancelPeriod(p.revision(),"fixture reason"),"cancel")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->service.cancel(other,"sup",p.id(),new CancelPeriod(p.revision(),null),"cancel")).isInstanceOf(ApiException.class).hasMessageContaining("owner");
        service.cancel(owner,"",p.id(),new CancelPeriod(p.revision(),"Fixture cover withdrawn"),"cancel");drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        assertThat(jdbc.queryForObject("SELECT actor_id FROM application.delegation_audit_event WHERE period_id=? AND action='PERIOD_CANCELLED'",String.class,p.id())).isEqualTo(owner);
    }
    @Test void rechecksNewAbsenceAndMembershipAndNeverDelegatesUnclaimedGroupQueues(){
        save(true);Task task=start("APPROVAL",false);Task group=start("APPROVAL",true);drain();
        assertThat(tasks.createTaskQuery().taskId(group.getId()).singleResult().getAssignee()).isNull();
        service.save(delegate,delegate,"",null,input(DAY,DAY.plusDays(1),false),"new-absence");clock.now=clock.now.plusSeconds(30);drain();
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("NEEDS_ATTENTION");
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(delegate);
        assertThatThrownBy(()->commands.complete(task.getId(),Map.of("approved",true),delegate,"blocked",KEY,"")).isInstanceOf(ApiException.class);
    }
    @Test void exactDepartmentCountryAndMembershipAreEnforcedAndLookupFailureIsNotEmptyEligibility(){
        var p=profiles.get(delegate);profiles.put(delegate,new DirectoryProfile(delegate,p.name(),null,true,"Malaysia",p.department(),"Member"));
        assertThatThrownBy(()->save(true)).isInstanceOf(ApiException.class);
        profiles.put(delegate,new DirectoryProfile(delegate,p.name(),null,true,"Singapore","Other department","Member"));assertThatThrownBy(()->save(true)).isInstanceOf(ApiException.class).hasMessageContaining("same exact department");
        profiles.put(delegate,p);when(directory.groups(delegate)).thenReturn(List.of());assertThatThrownBy(()->save(true)).isInstanceOf(ApiException.class).hasMessageContaining("selected Entra group");
        when(directory.groups(owner)).thenThrow(new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"DIRECTORY_UNAVAILABLE","Fixture directory outage"));
        assertThat(service.metadata(owner,"")).containsKey("groupError");assertThat(save(false).covers()).isEmpty();
    }
    @Test void detectsOverlapsStaleEditsAndPreservesAppendOnlySearchableAudit(){
        var p=save(false);assertThatThrownBy(()->save(false)).isInstanceOf(ApiException.class).hasMessageContaining("overlap");
        assertThatThrownBy(()->service.save(owner,owner,"",p.id(),new SavePeriod(DAY,DAY.plusDays(3),999L,List.of(),null),"stale")).isInstanceOf(ApiException.class).hasMessageContaining("changed");
        assertThatThrownBy(()->jdbc.update("UPDATE application.delegation_audit_event SET summary='altered' WHERE period_id=?",p.id())).hasMessageContaining("append-only");
        assertThatThrownBy(()->jdbc.update("DELETE FROM application.delegation_audit_event WHERE period_id=?",p.id())).hasMessageContaining("append-only");
        var filter=new AuditFilter(null,null,p.id(),null,null,null,null,null,null,null,"Fixture original user");
        assertThat(repository.auditPage(other,false,filter,0,25).items()).isEmpty();assertThat(repository.auditPage(owner,false,filter,0,25).items()).isNotEmpty();assertThat(repository.auditPage(other,true,filter,0,25).items()).isNotEmpty();
        assertThatThrownBy(()->authorization.require("forged",owner)).isInstanceOf(ApiException.class);assertThat(authorization.require(KEY,owner)).isEqualTo(owner);
    }
    @Test void preservesExplicitReassignmentAndDoesNotDuplicateTransferAudit(){
        var p=save(true);Task task=start("APPROVAL",false);drain();drain();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event WHERE period_id=? AND task_id=? AND action='TASK_COVER_APPLIED'",Long.class,p.id(),task.getId())).isEqualTo(1);
        tasks.setAssignee(task.getId(),other);drain();service.cancel(owner,"",p.id(),new CancelPeriod(p.revision(),null),"cancel");drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(other);
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("SUPERSEDED");
    }
    long taskAuditCount(String task,String action){
        return jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event WHERE task_id=? AND action=?",Long.class,task,action);
    }
    long assignmentAlertCount(String task){
        return jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_alert_outbox o JOIN application.delegation_audit_event e ON e.event_id=o.event_id WHERE e.task_id=? AND o.title='Task assigned for cover'",Long.class,task);
    }
    void directoryOutage(){
        doThrow(new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"DIRECTORY_UNAVAILABLE","Fixture outage")).when(directory).groups(anyString());
    }
    void directoryRecovered(){
        doReturn(List.of(new DirectoryGroup(GROUP.toString(),"Fixture group"))).when(directory).groups(anyString());
    }
    void changeCoverBeforeRevalidation(String task){
        var transfer=repository.transfer(task).orElseThrow();var p=service.required(transfer.periodId());
        service.save(owner,owner,"",p.id(),new SavePeriod(p.fromDate(),p.toDate(),p.revision(),List.of(new CoverInput(GROUP,delegate)),null,p.startsAt(),p.endsAt(),p.allDay()),"fixture-change");
    }
    @Test void successfulChecksAcrossSingaporeDaysDoNotRepeatAssignmentHistoryOrAlerts(){
        save(true);Task task=start("APPROVAL",false);drain();
        long auditCount=jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event WHERE task_id=?",Long.class,task.getId());
        for(int day=1;day<=2;day++){
            clock.now=BASE.plus(Duration.ofDays(day));drain();drain();
            assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(delegate);
            assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("ACTIVE");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event WHERE task_id=?",Long.class,task.getId())).isEqualTo(auditCount);
        }
        assertThat(taskAuditCount(task.getId(),"TASK_COVER_APPLIED")).isOne();
        assertThat(assignmentAlertCount(task.getId())).isOne();
    }
    @Test void repeatedOutagesRecoverExistingCoverWithoutApplyingOrNotifyingAssignmentAgain(){
        save(true);Task task=start("APPROVAL",false);drain();
        for(int cycle=1;cycle<=2;cycle++){
            changeCoverBeforeRevalidation(task.getId());
            directoryOutage();clock.now=clock.now.plusSeconds(60);drain();drain();
            assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("NEEDS_ATTENTION");
            assertThat(taskAuditCount(task.getId(),"TASK_COVER_BLOCKED")).isEqualTo(cycle);
            assertThatThrownBy(()->commands.complete(task.getId(),Map.of("approved",true),delegate,"blocked",KEY,"")).isInstanceOf(ApiException.class);
            directoryRecovered();clock.now=clock.now.plusSeconds(60);drain();drain();
            assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("ACTIVE");
            assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(delegate);
            assertThat(taskAuditCount(task.getId(),"TASK_COVER_VERIFIED")).isEqualTo(cycle);
            assertThat(taskAuditCount(task.getId(),"TASK_COVER_APPLIED")).isOne();
            assertThat(assignmentAlertCount(task.getId())).isOne();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_audit_event WHERE task_id=? AND event_type='TASK_DELEGATED'",Long.class,task.getId())).isOne();
        var verified=repository.auditPage(owner,false,new AuditFilter(null,null,null,task.getId(),null,null,"TASK_COVER_VERIFIED",null,null,null,null),0,25);
        assertThat(verified.items()).hasSize(2).allSatisfy(event->{
            assertThat(event.outcome()).isEqualTo("SUCCEEDED");
            assertThat(event.summary()).contains("verified again","assignment was unchanged");
            assertThat(event.beforeValues()).containsEntry("status","NEEDS_ATTENTION").containsEntry("effectiveAssignee",delegate);
            assertThat(event.afterValues()).containsEntry("status","ACTIVE").containsEntry("effectiveAssignee",delegate);
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_alert_outbox o JOIN application.delegation_audit_event e ON e.event_id=o.event_id WHERE e.task_id=? AND e.action='TASK_COVER_VERIFIED'",Long.class,task.getId())).isZero();
        commands.complete(task.getId(),Map.of("approved",true),delegate,"recovered-decision",KEY,"");
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("COMPLETED");
    }
    @Test void firstAssignmentBlockedByOutageStillAppliesOnceAfterRecovery(){
        save(true);directoryOutage();Task task=start("APPROVAL",false);drain();drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        assertThat(taskAuditCount(task.getId(),"TASK_COVER_APPLIED")).isZero();
        assertThat(taskAuditCount(task.getId(),"TASK_COVER_BLOCKED")).isOne();
        directoryRecovered();clock.now=clock.now.plusSeconds(60);drain();drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(delegate);
        assertThat(taskAuditCount(task.getId(),"TASK_COVER_APPLIED")).isOne();
        assertThat(taskAuditCount(task.getId(),"TASK_COVER_VERIFIED")).isZero();
        assertThat(assignmentAlertCount(task.getId())).isOne();
    }
    @Test void outageRecoveryPreservesExplicitReassignmentInsteadOfRestoringCover(){
        save(true);Task task=start("APPROVAL",false);drain();
        changeCoverBeforeRevalidation(task.getId());
        directoryOutage();clock.now=clock.now.plusSeconds(60);drain();
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("NEEDS_ATTENTION");
        tasks.setAssignee(task.getId(),other);directoryRecovered();clock.now=clock.now.plusSeconds(60);drain();drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(other);
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("SUPERSEDED");
        assertThat(taskAuditCount(task.getId(),"TASK_COVER_VERIFIED")).isZero();
        assertThat(taskAuditCount(task.getId(),"TASK_COVER_APPLIED")).isOne();
        assertThat(assignmentAlertCount(task.getId())).isOne();
    }
    SavePeriod timed(Instant start,Instant end,boolean cover){
        return new SavePeriod(null,null,null,cover?List.of(new CoverInput(GROUP,delegate)):List.of(),null,start,end,false);
    }
    @Test void timedPeriodsPermitAdjacentWindowsAndRejectRealOverlap(){
        Instant start=BASE.plusSeconds(60),end=BASE.plusSeconds(3600);
        var first=service.save(owner,owner,"",null,timed(start,end,false),"timed");
        assertThat(first.startsAt()).isEqualTo(start);assertThat(first.endsAt()).isEqualTo(end);assertThat(first.allDay()).isFalse();
        assertThatThrownBy(()->service.save(owner,owner,"",null,timed(end.minusSeconds(60),end.plusSeconds(60),false),"overlap")).hasMessageContaining("overlap");
        assertThat(service.save(owner,owner,"",null,timed(end,end.plusSeconds(60),false),"adjacent").startsAt()).isEqualTo(end);
        assertThatThrownBy(()->service.save(other,other,"",null,timed(end,start,false),"invalid")).isInstanceOf(ApiException.class);
    }
    @Test void currentMinuteStartIsAcceptedButPreviousMinutesAreRejected(){
        clock.now=BASE.plusSeconds(59).plusNanos(900000000);
        var period=service.save(owner,owner,"",null,timed(BASE,BASE.plusSeconds(60),false),"current-minute");
        assertThat(period.startsAt()).isEqualTo(BASE);assertThat(period.status()).isEqualTo("ACTIVE");
        assertThatThrownBy(()->service.save(other,other,"",null,timed(BASE.minusSeconds(60),BASE.plusSeconds(60),false),"past-minute"))
                .isInstanceOf(ApiException.class).hasMessageContaining("current minute or later");
        clock.now=BASE.plusSeconds(60);
        assertThatThrownBy(()->service.save(other,other,"",null,timed(BASE,BASE.plusSeconds(60),false),"expired-minute"))
                .isInstanceOf(ApiException.class).hasMessageContaining("current minute or later");
    }
    @Test void currentMinuteStartIsRecheckedAfterDirectoryValidation(){
        clock.now=BASE.plusSeconds(59);
        when(directory.groups(anyString())).thenAnswer(call->{clock.now=BASE.plusSeconds(60);return List.of(new DirectoryGroup(GROUP.toString(),"Fixture group"));});
        assertThatThrownBy(()->service.save(owner,owner,"",null,timed(BASE,BASE.plusSeconds(60),true),"minute-crossed"))
                .isInstanceOf(ApiException.class).hasMessageContaining("current minute or later");
        assertThat(repository.periods(owner,0,25).totalElements()).isZero();
    }
    @Test void databaseSessionsDisplaySingaporeTimeWithoutShiftingTheInstant(){
        assertThat(jdbc.queryForObject("SHOW TIME ZONE",String.class)).isEqualTo("Asia/Singapore");
        var p=save(false);
        assertThat(jdbc.queryForObject("SELECT starts_at::text FROM application.unavailable_period WHERE id=?",String.class,p.id())).endsWith("+08");
        assertThat(p.startsAt()).isEqualTo(DAY.atStartOfDay(ZONE).toInstant());
    }
    @Test void nomineeAbsenceUsesExactTimesAndAllowsAdjacentCover(){
        Instant boundary=BASE.plusSeconds(600);
        service.save(delegate,delegate,"",null,timed(BASE.plusSeconds(60),boundary,false),"nominee-absence");
        assertThat(service.save(owner,owner,"",null,timed(boundary,boundary.plusSeconds(600),true),"adjacent-cover").covers()).hasSize(1);
    }
    @Test void timedHttpRequestAcceptsExplicitSingaporeOffset()throws Exception{
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        String body="{\"startsAt\":\"2026-10-16T12:01:00+08:00\",\"endsAt\":\"2026-10-16T13:00:00+08:00\",\"allDay\":false,\"covers\":[]}";
        var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/delegation/periods").header("X-Actor",owner).header("X-Delegation-Key",KEY).contentType("application/json").content(body)).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        var p=repository.periods(owner,0,25).items().getFirst();assertThat(p.startsAt()).isEqualTo(BASE.plusSeconds(60));assertThat(p.allDay()).isFalse();
    }
    @Test void expiryUsesExactTimeAndReturnsWithoutCallingDirectory(){
        Instant start=BASE.plusSeconds(60),end=start.plusSeconds(120);
        var p=service.save(owner,owner,"",null,timed(start,end,true),"timed");Task task=start("APPROVAL",false);drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        clock.now=start;drain();assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(delegate);
        clock.now=end;
        assertThatThrownBy(()->commands.complete(task.getId(),Map.of("approved",true),delegate,"expired",KEY,"")).hasMessageContaining("no longer active");
        directoryOutage();clearInvocations(directory);drain();drain();verifyNoInteractions(directory);
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        assertThat(taskAuditCount(task.getId(),"TASK_RETURNED")).isOne();
        var event=repository.auditPage(owner,false,new AuditFilter(null,null,p.id(),task.getId(),null,null,"TASK_RETURNED",null,null,null,null),0,25).items().getFirst();
        assertThat(event.periodStartsAt()).isEqualTo(start);assertThat(event.periodEndsAt()).isEqualTo(end);
    }
    @Test void stableChecksDoNotWriteWorkOrCallDirectory(){
        var p=save(true);Task task=start("APPROVAL",false);drain();
        long work=jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_work",Long.class);
        var next=jdbc.queryForObject("SELECT next_scan_at FROM application.unavailable_period WHERE id=?",java.sql.Timestamp.class,p.id());
        clearInvocations(directory);clock.now=clock.now.plusSeconds(120);drain();drain();verifyNoInteractions(directory);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_work",Long.class)).isEqualTo(work);
        assertThat(jdbc.queryForObject("SELECT next_scan_at FROM application.unavailable_period WHERE id=?",java.sql.Timestamp.class,p.id())).isEqualTo(next);
        assertThat(taskAuditCount(task.getId(),"TASK_COVER_APPLIED")).isOne();
    }
    @Test void activationEnumeratesMultiplePagesBeforeChangingAssignments(){
        Instant activation=BASE.plusSeconds(3600);
        service.save(owner,owner,"",null,timed(activation,activation.plusSeconds(3600),true),"paged-activation");
        String key=workflow("APPROVAL",false);
        for(int index=0;index<55;index++)executions.start(new StartProcessRequest(key,1,"FIXTURE-PAGED",Map.of("approverUser",owner,"approverGroup",GROUP.toString()),ExecutionOrigin.API,null),owner,"fixture");
        drain();assertThat(tasks.createTaskQuery().taskAssignee(owner).count()).isEqualTo(55);
        clock.now=activation;drain();
        assertThat(tasks.createTaskQuery().taskAssignee(delegate).count()).isEqualTo(55);
        assertThat(tasks.createTaskQuery().taskAssignee(owner).count()).isZero();
    }
    @Test void actionCrossingExpiryDuringDirectoryValidationIsRejected(){
        Instant start=BASE.plusSeconds(60),end=start.plusSeconds(120);
        service.save(owner,owner,"",null,timed(start,end,true),"timed");Task task=start("APPROVAL",false);clock.now=start;drain();
        clock.now=end.minusSeconds(1);
        doAnswer(call->{clock.now=end;return List.of(new DirectoryGroup(GROUP.toString(),"Fixture group"));}).when(directory).groups(anyString());
        assertThatThrownBy(()->commands.complete(task.getId(),Map.of("approved",true),delegate,"crossed-end",KEY,"")).hasMessageContaining("no longer active");
        assertThat(tasks.createTaskQuery().taskId(task.getId()).count()).isOne();
    }
    @Test void eventArrivingDuringProcessingCannotBeLost(){
        Task task=start("APPROVAL",false);
        repository.queue(task.getId());
        var transactions=new org.springframework.transaction.support.TransactionTemplate(contextTransactions);
        Work first=transactions.execute(status->repository.claim()).getFirst();
        assertThat(first.taskId()).isEqualTo(task.getId());repository.queue(task.getId());
        transactions.executeWithoutResult(status->repository.settle(first,null));
        Work second=transactions.execute(status->repository.claim()).getFirst();
        assertThat(second.id()).isEqualTo(first.id());assertThat(second.generation()).isGreaterThan(first.generation());
        transactions.executeWithoutResult(status->repository.settle(second,null));
        assertThat(jdbc.queryForObject("SELECT status FROM application.delegation_work WHERE id=?",String.class,first.id())).isEqualTo("DONE");
    }
    @Test void concurrentWorkersClaimOnceAndExpiredLeaseCannotSettleItsReplacement()throws Exception{
        Task task=start("APPROVAL",false);var transactions=new org.springframework.transaction.support.TransactionTemplate(contextTransactions);
        repository.queue(task.getId());
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var start=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<List<Work>> claim=()->{start.await();return transactions.execute(status->repository.claim());};
            var first=pool.submit(claim);var second=pool.submit(claim);start.countDown();
            List<Work> claimed=new ArrayList<>(first.get());claimed.addAll(second.get());assertThat(claimed).hasSize(1);
            Work stale=claimed.getFirst();assertThat(stale.taskId()).isEqualTo(task.getId());
            clock.now=clock.now.plusSeconds(121);Work replacement=transactions.execute(status->repository.claim()).getFirst();
            assertThat(replacement.leaseToken()).isNotEqualTo(stale.leaseToken());
            transactions.executeWithoutResult(status->repository.settle(stale,null));assertThat(repository.owns(replacement)).isTrue();
            transactions.executeWithoutResult(status->repository.settle(replacement,null));
        }
    }
    @Test void receiptCleanupUsesCompletionTimeAndPreservesPendingWorkAndAudit(){
        save(false);repository.queue("fixture-missing-task");drain();
        long audits=jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event",Long.class);
        jdbc.update("UPDATE application.delegation_work SET completed_at=? WHERE status='DONE'",java.sql.Timestamp.from(clock.now.minus(Duration.ofHours(25))));
        repository.queue("fixture-still-pending");worker.cleanup();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_work WHERE status='DONE'",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_work WHERE status='PENDING'",Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event",Long.class)).isEqualTo(audits);
    }
    @Test void serializesConcurrentOverlappingSaves() throws Exception {
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<Boolean> save=()->{start.await();try{save(false);return true;}catch(ApiException conflict){return false;}};
            var first=pool.submit(save);var second=pool.submit(save);start.countDown();
            assertThat(List.of(first.get(),second.get())).containsExactlyInAnyOrder(true,false);
            assertThat(repository.periods(owner,0,25).totalElements()).isEqualTo(1);
        }
    }
    @Test void conflictingGroupScopesPauseUntilSupervisorChoosesConsistentCover(){
        UUID second=UUID.randomUUID();
        when(directory.groups(anyString())).thenReturn(List.of(new DirectoryGroup(GROUP.toString(),"Fixture group"),new DirectoryGroup(second.toString(),"Fixture second group")));
        var period=service.save(owner,owner,"",null,new SavePeriod(DAY,DAY.plusDays(2),null,List.of(new CoverInput(GROUP,delegate),new CoverInput(second,other)),null),"conflicting-scopes");
        Task task=start("APPROVAL",false);drain();
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("NEEDS_ATTENTION");
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(owner);
        service.save(owner,owner,"",period.id(),new SavePeriod(DAY,DAY.plusDays(2),period.revision(),List.of(new CoverInput(GROUP,delegate)),"Resolve ambiguous cover"),"owner-fix");
        clock.now=clock.now.plusSeconds(30);drain();
        assertThat(tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee()).isEqualTo(delegate);
    }
    @Test void assignedTaskGroupDisambiguatesSavedScopesWithoutClaimingTheQueue(){
        UUID second=UUID.randomUUID();
        when(directory.groups(anyString())).thenReturn(List.of(new DirectoryGroup(GROUP.toString(),"Fixture group"),new DirectoryGroup(second.toString(),"Fixture second group")));
        service.save(owner,owner,"",null,new SavePeriod(DAY,DAY.plusDays(2),null,List.of(new CoverInput(GROUP,delegate),new CoverInput(second,other)),null),"group-scopes");
        Task first=start("APPROVAL",true),secondTask=start("REVIEW",true);
        tasks.deleteCandidateGroup(secondTask.getId(),GROUP.toString());tasks.addCandidateGroup(secondTask.getId(),"entra-group-11111111-1111-1111-1111-111111111111-"+second);
        tasks.setAssignee(first.getId(),owner);tasks.setAssignee(secondTask.getId(),owner);drain();
        assertThat(tasks.createTaskQuery().taskId(first.getId()).singleResult().getAssignee()).isEqualTo(delegate);
        assertThat(tasks.createTaskQuery().taskId(secondTask.getId()).singleResult().getAssignee()).isEqualTo(other);
    }
    @Test void auditSortsSingaporeDaysThenNativeCasePresenceAndStatusBeforePaging()throws Exception{
        var period=save(false);Task caseTask=start("APPROVAL",false,ExecutionOrigin.CASE),apiTask=start("APPROVAL",false,ExecutionOrigin.API);
        var caseTransfer=new Transfer(caseTask.getId(),null,period.id(),owner,owner,caseTask.getName(),"APPROVAL",caseTask.getProcessInstanceId(),caseTask.getProcessInstanceId(),"FIXTURE-CASE","ACTIVE");
        var apiTransfer=new Transfer(apiTask.getId(),null,period.id(),owner,owner,apiTask.getName(),"APPROVAL",apiTask.getProcessInstanceId(),apiTask.getProcessInstanceId(),"FIXTURE-CASE","ACTIVE");
        List<String> statuses=List.of("ACTIVE","NEEDS_ATTENTION","SUCCEEDED","RETURNED","SUPERSEDED","APPROVED","REJECTED","REVIEWED","CLOSED","SKIPPED");
        List<UUID> cases=new ArrayList<>(),nonCases=new ArrayList<>();
        for(int i=0;i<statuses.size();i++){
            clock.now=BASE.plusSeconds(i*10L);
            cases.add(repository.audit(owner,"Fixture original user",period,null,"SORT_FIXTURE",statuses.get(i),null,null,caseTransfer,"Fixture sort",Map.of(),Map.of()));
            clock.now=clock.now.plusSeconds(1);
            nonCases.add(repository.audit(owner,"Fixture original user",period,null,"SORT_FIXTURE",statuses.get(i),null,null,apiTransfer,"Fixture sort",Map.of(),Map.of()));
        }
        clock.now=BASE.plusSeconds(5);
        UUID firstTie=repository.audit(owner,"Fixture original user",period,null,"SORT_FIXTURE","ACTIVE",null,null,caseTransfer,"Fixture tie",Map.of(),Map.of());
        UUID lastTie=repository.audit(owner,"Fixture original user",period,null,"SORT_FIXTURE","ACTIVE",null,null,caseTransfer,"Fixture tie",Map.of(),Map.of());
        UUID unknownStatus=repository.audit(owner,"Fixture original user",period,null,"SORT_FIXTURE","FUTURE_STATUS",null,null,caseTransfer,"Fixture future status",Map.of(),Map.of());
        var missingTransfer=new Transfer("fixture-missing-task",null,period.id(),owner,owner,"Fixture missing history","APPROVAL","missing-process","missing-process","FIXTURE-CASE","ACTIVE");
        UUID missing=repository.audit(owner,"Fixture original user",period,null,"SORT_FIXTURE","ACTIVE",null,null,missingTransfer,"Fixture missing",Map.of(),Map.of());
        // Same UTC date as BASE, but the next Singapore calendar day.
        clock.now=Instant.parse("2026-10-16T16:00:00Z");
        UUID newestDay=repository.audit(owner,"Fixture original user",period,null,"SORT_FIXTURE","CLOSED",null,null,apiTransfer,"Fixture next day",Map.of(),Map.of());
        List<UUID> expected=new ArrayList<>(List.of(newestDay,lastTie,firstTie));expected.addAll(cases);expected.add(unknownStatus);expected.add(missing);expected.addAll(nonCases);
        var filter=new AuditFilter(null,null,period.id(),null,null,null,"SORT_FIXTURE",null,null,null,null);
        var all=repository.auditPage(owner,false,filter,0,100);
        assertThat(all.items()).extracting(Audit::eventId).containsExactlyElementsOf(expected);
        assertThat(all.items().stream().filter(a->a.eventId().equals(missing)).findFirst().orElseThrow().caseNumber()).isNull();
        List<UUID> paged=new ArrayList<>();for(int page=0;page*4<expected.size();page++){
            var result=repository.auditPage(owner,false,filter,page,4);assertThat(result.totalElements()).isEqualTo(expected.size());
            paged.addAll(result.items().stream().map(Audit::eventId).toList());
        }
        assertThat(paged).containsExactlyElementsOf(expected).doesNotHaveDuplicates();
        var active=repository.auditPage(owner,false,new AuditFilter(null,null,period.id(),null,null,null,"SORT_FIXTURE","ACTIVE",null,null,null),0,100);
        assertThat(active.items()).extracting(Audit::eventId).containsExactly(lastTie,firstTie,cases.getFirst(),missing,nonCases.getFirst());
        assertThat(repository.auditPage(other,false,filter,0,100).items()).isEmpty();
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        var csv=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/audit/export")
                .header("X-Actor",owner).header("X-Delegation-Key",KEY).param("periodId",period.id().toString()).param("action","SORT_FIXTURE")).andReturn().getResponse();
        assertThat(csv.getStatus()).isEqualTo(200);String body=csv.getContentAsString();assertThat(body).contains(",Action,Status,Task ID,");
        int previous=-1;for(UUID id:expected){if(id.equals(missing))continue;int index=body.indexOf(id.toString());assertThat(index).isGreaterThan(previous);previous=index;}
        assertThat(body).doesNotContain(missing.toString());
    }
    @Test void pendingAuditFiltersRuntimeTasksBeforeCountOrderAndPagingWithoutChangingEvidence(){
        var period=save(false);
        Task pending=start("APPROVAL",false,ExecutionOrigin.CASE),attention=start("APPROVAL",false),completed=start("APPROVAL",false),cancelled=start("APPROVAL",false),suspended=start("APPROVAL",false);
        UUID activeEvent=auditTaskEvent(period,pending,"ACTIVE"),attentionEvent=auditTaskEvent(period,attention,"NEEDS_ATTENTION");
        UUID completedEvent=auditTaskEvent(period,completed,"ACTIVE"),cancelledEvent=auditTaskEvent(period,cancelled,"ACTIVE"),suspendedEvent=auditTaskEvent(period,suspended,"ACTIVE");
        tasks.complete(completed.getId(),Map.of("approved",true));
        runtime.deleteProcessInstance(cancelled.getProcessInstanceId(),"Fixture cancelled");runtime.suspendProcessInstanceById(suspended.getProcessInstanceId());
        for(int index=0;index<205;index++){
            var missing=new Transfer("fixture-missing-"+index,null,period.id(),owner,owner,"Fixture missing","APPROVAL",null,null,null,"ACTIVE");
            repository.audit(owner,"Fixture original user",period,null,"PENDING_FIXTURE","ACTIVE",null,null,missing,"Fixture historical noise",Map.of(),Map.of());
        }
        var filter=new AuditFilter(null,null,period.id(),null,null,null,null,null,null,null,null);
        String before=auditFingerprint(period.id());
        var first=repository.pendingAuditPage(owner,false,filter,0,1);
        var second=repository.pendingAuditPage(owner,false,filter,1,1);
        assertThat(first.totalElements()).isEqualTo(2);assertThat(second.totalElements()).isEqualTo(2);
        assertThat(first.items()).extracting(Audit::eventId).containsExactly(activeEvent);
        assertThat(second.items()).extracting(Audit::eventId).containsExactly(attentionEvent);
        assertThat(repository.pendingAuditPage(owner,false,filter,2,1).items()).isEmpty();
        assertThat(repository.pendingAuditPage(other,false,filter,0,25).totalElements()).isZero();
        assertThat(repository.pendingAuditPage(other,true,filter,0,25).items()).extracting(Audit::eventId).containsExactly(activeEvent,attentionEvent);
        assertThat(repository.pendingAuditPage(owner,false,new AuditFilter(null,null,period.id(),null,null,null,null,"NEEDS_ATTENTION",null,null,null),0,25).items()).extracting(Audit::eventId).containsExactly(attentionEvent);
        assertThat(repository.auditPage(owner,false,filter,0,500).items()).extracting(Audit::eventId).contains(completedEvent,cancelledEvent,suspendedEvent);
        assertThat(auditFingerprint(period.id())).isEqualTo(before);
    }
    @Test void pendingAuditAndCsvDropCompletedTasksImmediatelyEvenWithAnActiveTransfer()throws Exception{
        var period=save(true);Task task=start("APPROVAL",false);var rule=period.covers().getFirst();
        repository.putTransfer(new Transfer(task.getId(),rule.id(),period.id(),owner,delegate,task.getName(),"APPROVAL",task.getProcessInstanceId(),task.getProcessInstanceId(),"FIXTURE-CASE","ACTIVE"));
        UUID event=auditTaskEvent(period,task,"NEEDS_ATTENTION");
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        var get=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/audit").header("X-Actor",owner).header("X-Delegation-Key",KEY).param("periodId",period.id().toString());
        String before=mvc.perform(get).andReturn().getResponse().getContentAsString();
        assertThat(before).contains(event.toString(),"NEEDS_ATTENTION","\"totalElements\":1").doesNotContain("PERIOD_CREATED","COVER_RULE_SAVED");
        var csv=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/audit/export").header("X-Actor",owner).header("X-Delegation-Key",KEY).param("periodId",period.id().toString());
        assertThat(mvc.perform(csv).andReturn().getResponse().getContentAsString()).contains(event.toString()).doesNotContain("PERIOD_CREATED");
        tasks.complete(task.getId(),Map.of("approved",true));String fingerprint=auditFingerprint(period.id());
        assertThat(repository.transfer(task.getId()).orElseThrow().status()).isEqualTo("ACTIVE");
        assertThat(mvc.perform(get).andReturn().getResponse().getContentAsString()).contains("\"totalElements\":0").doesNotContain(event.toString());
        assertThat(mvc.perform(csv).andReturn().getResponse().getContentAsString()).doesNotContain(event.toString());
        assertThat(auditFingerprint(period.id())).isEqualTo(fingerprint);
    }
    UUID auditTaskEvent(com.uobkh.workflowplatform.delegation.DelegationModels.Period period,Task task,String status){
        var transfer=new Transfer(task.getId(),null,period.id(),owner,delegate,task.getName(),"APPROVAL",task.getProcessInstanceId(),task.getProcessInstanceId(),"FIXTURE-CASE",status);
        return repository.audit(owner,"Fixture original user",period,null,"PENDING_FIXTURE",status,null,null,transfer,"Fixture pending task",Map.of(),Map.of());
    }
    String auditFingerprint(UUID period){
        return jdbc.queryForObject("SELECT md5(COALESCE(string_agg(row_to_json(e)::text,'' ORDER BY id),'')) FROM application.delegation_audit_event e WHERE period_id=?",String.class,period);
    }
    @Test void taskAuditShowsThePeriodAtTheEventEvenAfterScheduleEdits(){
        var period=save(true);Task task=start("APPROVAL",false);drain();
        var filter=new AuditFilter(null,null,period.id(),task.getId(),null,null,null,null,null,null,null);
        var original=repository.auditPage(delegate,false,filter,0,25).items().stream().filter(a->a.action().equals("TASK_COVER_APPLIED")).findFirst().orElseThrow();
        assertThat(original.periodFromDate()).isEqualTo(DAY);assertThat(original.periodToDate()).isEqualTo(DAY.plusDays(2));
        clock.now=clock.now.plusSeconds(30);
        service.save(owner,owner,"",period.id(),new SavePeriod(DAY,DAY.plusDays(5),period.revision(),List.of(new CoverInput(GROUP,delegate)),null),"schedule-edit");
        var historical=repository.auditPage(delegate,false,filter,0,25).items().stream().filter(a->a.eventId().equals(original.eventId())).findFirst().orElseThrow();
        assertThat(historical.periodFromDate()).isEqualTo(DAY);assertThat(historical.periodToDate()).isEqualTo(DAY.plusDays(2));
        assertThat(historical.beforeValues()).isEqualTo(original.beforeValues());assertThat(historical.afterValues()).isEqualTo(original.afterValues());
        assertThat(historical.ownerId()).isEqualTo(owner);assertThat(historical.delegateId()).isEqualTo(delegate);assertThat(historical.taskId()).isEqualTo(task.getId());
        var updated=repository.auditPage(owner,false,new AuditFilter(null,null,period.id(),null,null,null,"PERIOD_UPDATED",null,null,null,null),0,25).items().getFirst();
        assertThat(updated.periodToDate()).isEqualTo(DAY.plusDays(5));
        assertThat(repository.auditPage(other,false,filter,0,25).items()).isEmpty();
    }
    @Test void auditHttpFiltersAndCsvExportSharePersonalAuthorization()throws Exception{
        var period=save(false);Task task=start("APPROVAL",false);UUID event=auditTaskEvent(period,task,"NEEDS_ATTENTION");
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        var own=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/audit")
                .header("X-Actor",owner).header("X-Delegation-Key",KEY).param("periodId",period.id().toString())
                .param("search","Fixture original user").param("fromDate",DAY.toString()).param("toDate",DAY.toString())).andReturn().getResponse();
        assertThat(own.getStatus()).isEqualTo(200);assertThat(own.getContentAsString()).contains(owner,event.toString(),"\"periodFromDate\":\"2026-10-16\"","\"periodToDate\":\"2026-10-18\"").doesNotContain("PERIOD_CREATED");
        var stranger=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/audit")
                .header("X-Actor",other).header("X-Delegation-Key",KEY).param("periodId",period.id().toString())).andReturn().getResponse();
        assertThat(stranger.getStatus()).isEqualTo(200);assertThat(stranger.getContentAsString()).contains("\"totalElements\":0");
        var csv=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/audit/export")
                .header("X-Actor",owner).header("X-Delegation-Key",KEY).param("periodId",period.id().toString())).andReturn().getResponse();
        assertThat(csv.getStatus()).isEqualTo(200);assertThat(csv.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(csv.getContentAsString()).contains("Actor ID,Actor name,Original user ID",period.id().toString(),owner);
    }
}
