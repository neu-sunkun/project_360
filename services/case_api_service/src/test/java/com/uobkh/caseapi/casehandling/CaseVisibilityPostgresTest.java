package com.uobkh.caseapi.casehandling;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.access.CaseAccess;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.uobkh.caseapi.access.CaseAccessFilter;
import com.uobkh.caseapi.access.WorkbenchRbac;
import com.uobkh.caseapi.common.GlobalExceptionHandler;
import com.uobkh.caseapi.live.CaseChangeStore;
import com.uobkh.caseapi.workflow.CaseRecoveryAuthorization;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers(disabledWithoutDocker=true)
class CaseVisibilityPostgresTest {
    @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:18.6-alpine3.23");

    @Test void requestTypeGrantsAffectReadsAndSnapshotsBeforeCountAndPaging() throws Exception {
        var root=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        new JdbcTemplate(root).execute("CREATE DATABASE request_type_grants");
        String url=postgres.getJdbcUrl().replace("/"+postgres.getDatabaseName(),"/request_type_grants");
        var source=new DriverManagerDataSource(url,postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(source).defaultSchema("case_application").schemas("case_application").load().migrate();
        source.setUrl(url+(url.contains("?")?"&":"?")+"currentSchema=case_application");
        var db=new JdbcTemplate(source);
        var clock=java.time.Clock.fixed(Instant.parse("2026-10-22T00:00:00Z"),java.time.ZoneOffset.UTC);
        var now=Timestamp.from(clock.instant());
        for(String code:List.of("GRANTED","OTHER")) {
            long type=db.queryForObject("INSERT INTO request_type(code,name,workflow_definition_key,created_by,created_at,updated_by,updated_at) VALUES(?,?,'grant','fixture',?,'fixture',?) RETURNING id",
                    Long.class,code,code,now,now);
            long scheme=db.queryForObject("INSERT INTO numbering_scheme(request_type_id,version_number,prefix,effective_from,created_by,created_at) VALUES(?,1,?,DATE '2026-01-01','fixture',?) RETURNING id",
                    Long.class,type,code.substring(0,5),now);
            for (int i=1;i<=2;i++) {
                long id=db.queryForObject("INSERT INTO business_case(case_number,request_type_id,numbering_scheme_id,numbering_scheme_version,status,created_by,created_at,updated_at) VALUES(?,?,?,1,'IN_PROGRESS','owner',?,?) RETURNING id",
                        Long.class,code+"-"+i,type,scheme,now,now);
                db.update("INSERT INTO case_workflow(case_id,workflow_definition_key,workflow_status,workflow_instance_id,updated_at) VALUES(?,'grant','RUNNING',?,?)",
                        id,code+"-process-"+i,now);
            }
        }
        long id=db.queryForObject("SELECT id FROM business_case WHERE case_number='GRANTED-1'",Long.class);
        var rbac=mock(WorkbenchRbac.class);
        var workflows=mock(WorkflowServiceClient.class);
        when(workflows.actionRoots(anyString())).thenReturn(Set.of());
        var access=new CaseAccess(rbac,workflows);
        var service=new CaseService(db,null,workflows,new ObjectMapper(),null,null);
        ReflectionTestUtils.setField(service,"access",access);
        var mvc=MockMvcBuilders.standaloneSetup(new CaseController(service,mock(CaseRecoveryAuthorization.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).addFilters(new CaseAccessFilter(access)).build();
        String detail="/api/v1/cases/"+id;
        for (var grants:List.of(Map.<String,String>of(),Map.of("OTHER","WRITE"))) {
            when(rbac.identity("Bearer viewer")).thenReturn(new WorkbenchRbac.Context("viewer",List.of(),List.of(),grants));
            mvc.perform(get(detail).header("Authorization","Bearer viewer")).andExpect(status().isNotFound());
        }
        for (String level:List.of("READ","WRITE")) {
            when(rbac.identity("Bearer viewer")).thenReturn(new WorkbenchRbac.Context("viewer",List.of(),List.of(),Map.of("GRANTED",level)));
            mvc.perform(get("/api/v1/cases").header("Authorization","Bearer viewer"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
            for (int page=0;page<2;page++) {
                mvc.perform(get("/api/v1/cases/page").param("page",String.valueOf(page)).param("size","1")
                                .header("Authorization","Bearer viewer"))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                        .andExpect(jsonPath("$.items[0].caseNumber").value("GRANTED-"+(2-page)));
            }
            mvc.perform(get(detail).header("Authorization","Bearer viewer"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.requestTypeCode").value("GRANTED"));
            mvc.perform(post(detail+"/workflow/sync").header("Authorization","Bearer viewer"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.requestTypeCode").value("GRANTED"));
            mvc.perform(post(detail+"/workflow/retry").header("Authorization","Bearer viewer"))
                    .andExpect(status().isNotFound());
        }
        when(rbac.identity("Bearer owner")).thenReturn(new WorkbenchRbac.Context("owner",List.of(),List.of()));
        mvc.perform(patch(detail+"/workflow-status").header("Authorization","Bearer owner")
                        .contentType("application/json").content("{\"businessStatus\":\"APPROVED\",\"workflowStatus\":\"COMPLETED\"}"))
                .andExpect(status().isNotFound());
        assertThat(db.queryForObject("SELECT status FROM business_case WHERE id=?",String.class,id)).isEqualTo("IN_PROGRESS");
        when(rbac.identity("Bearer viewer")).thenReturn(new WorkbenchRbac.Context("viewer",List.of("superadmin"),List.of()));
        mvc.perform(get("/api/v1/cases/page").header("Authorization","Bearer viewer"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4));

        var tx=new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        var changes=new CaseChangeStore(db,tx,clock,mock(org.springframework.context.ApplicationEventPublisher.class));
        var scopes=mock(CaseAccess.class);
        var sessions=mock(CaseSnapshotSessions.class);
        when(sessions.current("viewer")).thenReturn(new CaseSnapshotSessions.Session(
                "33333333-3333-4333-8333-333333333333",clock.instant().plusSeconds(600)));
        var snapshots=new CaseBrowseSnapshots(db,tx,scopes,changes,new ObjectMapper().findAndRegisterModules(),clock,sessions);
        var read=access.resolve(new WorkbenchRbac.Context("viewer",List.of(),List.of(),Map.of("GRANTED","READ"))).reading(true);
        var write=access.resolve(new WorkbenchRbac.Context("viewer",List.of(),List.of(),Map.of("GRANTED","WRITE"))).reading(true);
        assertThat(changes.revision(read)).isNotEqualTo(changes.revision(write));
        when(scopes.scope()).thenReturn(read);
        var snapshot=snapshots.page(0,1,"",null,null,null);
        assertThat(snapshot.get("totalElements")).isEqualTo(2L);
        var token=UUID.fromString(snapshot.get("snapshotToken").toString());
        assertThat(snapshots.page(1,1,"",null,null,token).get("totalElements")).isEqualTo(2L);
        when(scopes.scope()).thenReturn(write);
        assertThatThrownBy(()->snapshots.page(1,1,"",null,null,token))
                .isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class,
                        e->assertThat(e.code()).isEqualTo("CASE_SNAPSHOT_FILTER_CHANGED"));
    }
    @Test void visibilityIntersectsSearchBeforeCountsAndStablePaging(){
        var owner=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(owner).defaultSchema("case_application").schemas("case_application").locations("classpath:db/migration").load().migrate();
        var jdbc=new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl()+(postgres.getJdbcUrl().contains("?")?"&":"?")+"currentSchema=case_application",postgres.getUsername(),postgres.getPassword()));
        var now=Timestamp.from(Instant.parse("2026-10-22T00:00:00Z"));
        long type=jdbc.queryForObject("INSERT INTO request_type(code,name,workflow_definition_key,created_by,created_at,updated_by,updated_at) VALUES('SCOPE','Scope fixture','scope','fixture',?,'fixture',?) RETURNING id",Long.class,now,now);
        long scheme=jdbc.queryForObject("INSERT INTO numbering_scheme(request_type_id,version_number,prefix,effective_from,created_by,created_at) VALUES(?,1,'SCOPE',DATE '2026-01-01','fixture',?) RETURNING id",Long.class,type,now);
        var ids=new ArrayList<Long>();
        for(int i=0;i<5;i++){
            long id=jdbc.queryForObject("INSERT INTO business_case(case_number,request_type_id,numbering_scheme_id,numbering_scheme_version,status,created_by,created_at,updated_at) VALUES(?,?,?,1,'COMPLETED',?,?,?) RETURNING id",Long.class,"SCOPE-"+i,type,scheme,i==0?"alice":"bob",now,now);
            jdbc.update("INSERT INTO case_workflow(case_id,workflow_definition_key,workflow_status,workflow_instance_id,updated_at) VALUES(?,'scope','COMPLETED',?,?)",id,"scope-"+i,now);ids.add(id);
        }
        var access=mock(CaseAccess.class);var service=new CaseService(jdbc,null,null,new ObjectMapper(),null,null);ReflectionTestUtils.setField(service,"access",access);
        when(access.scope()).thenReturn(new CaseAccess.Scope("alice",false,Set.of("scope-3")));
        assertThat(service.getVisible(ids.getFirst()).id()).isEqualTo(ids.getFirst());
        assertThat(service.getVisible(ids.get(3)).id()).isEqualTo(ids.get(3));
        assertThatThrownBy(() -> service.getVisible(ids.get(2))).isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class, failure -> {
            assertThat(failure.status().value()).isEqualTo(404);
            assertThat(failure.code()).isEqualTo("CASE_NOT_FOUND");
            assertThat(failure.getMessage()).isEqualTo("Case not found");
        });
        assertThat(service.list(0,1).totalElements()).isEqualTo(2);
        assertThat(service.list(0,1).items()).extracting(CaseDtos.CaseResponse::id).containsExactly(ids.get(3));
        assertThat(service.list(1,1).items()).extracting(CaseDtos.CaseResponse::id).containsExactly(ids.getFirst());
        assertThat(service.listAll()).hasSize(2);
        assertThat(service.list(0,25,"SCOPE-2").totalElements()).isZero();
        when(access.scope()).thenReturn(new CaseAccess.Scope("root",true,Set.of()));assertThat(service.list(0,25,"SCOPE").totalElements()).isEqualTo(5);
        assertThat(service.getVisible(ids.get(2)).id()).isEqualTo(ids.get(2));
        var rbac = mock(com.uobkh.caseapi.access.WorkbenchRbac.class);
        var verifiedAccess = new CaseAccess(rbac, mock(com.uobkh.caseapi.workflow.WorkflowServiceClient.class));
        ReflectionTestUtils.setField(service,"access",verifiedAccess);
        assertThatThrownBy(() -> service.getVisible(ids.getFirst())).isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class, failure -> {
            assertThat(failure.status().value()).isEqualTo(401);
            assertThat(failure.code()).isEqualTo("CASE_IDENTITY_REQUIRED");
        });
    }

    @Test void taskSnapshotsRevokeTransientAccessAndKeepCompletedActors() throws Exception {
        String tenant="11111111-1111-4111-8111-111111111111";
        String alice="entra-"+tenant+"-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
        String bob="entra-"+tenant+"-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
        String group="33333333-3333-4333-8333-333333333333";
        var owner=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(owner).defaultSchema("case_application").schemas("case_application")
                .locations("classpath:db/migration").load().migrate();
        var source=new DriverManagerDataSource(postgres.getJdbcUrl()+(postgres.getJdbcUrl().contains("?")?"&":"?")
                +"currentSchema=case_application",postgres.getUsername(),postgres.getPassword());
        var db = new JdbcTemplate(source);
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        var clock=java.time.Clock.fixed(Instant.parse("2026-10-22T00:00:00Z"),java.time.ZoneOffset.UTC);
        var now=Timestamp.from(clock.instant());
        long type=db.queryForObject("INSERT INTO request_type(code,name,workflow_definition_key,created_by,created_at,updated_by,updated_at) VALUES('PART','Participant fixture','part','fixture',?,'fixture',?) RETURNING id",Long.class,now,now);
        long scheme=db.queryForObject("INSERT INTO numbering_scheme(request_type_id,version_number,prefix,effective_from,created_by,created_at) VALUES(?,1,'PART',DATE '2026-01-01','fixture',?) RETURNING id",Long.class,type,now);
        long id=db.queryForObject("INSERT INTO business_case(case_number,request_type_id,numbering_scheme_id,numbering_scheme_version,status,created_by,created_at,updated_at) VALUES('PART-1',?,?,1,'IN_PROGRESS','creator',?,?) RETURNING id",Long.class,type,scheme,now,now);
        db.update("INSERT INTO case_workflow(case_id,workflow_definition_key,workflow_instance_id,workflow_status,updated_at) VALUES(?,'part','process','RUNNING',?)",id,now);
        var json=new ObjectMapper();
        var changes=new com.uobkh.caseapi.live.CaseChangeStore(db,tx,clock,mock(org.springframework.context.ApplicationEventPublisher.class));
        var participants=new com.uobkh.caseapi.access.CaseParticipants(db,clock,changes);
        var access=mock(CaseAccess.class);
        var workflows=mock(com.uobkh.caseapi.workflow.WorkflowServiceClient.class);
        var service=new CaseService(db,null,workflows,json,clock,tx);
        ReflectionTestUtils.setField(service,"access",access);

        var aliceScope=new CaseAccess.Scope(alice,false,Set.of()).reading(true);
        var bobScope=new CaseAccess.Scope(bob,false,Set.of()).reading(true);
        var members=List.of(Map.<String,Object>of("id",group,"entra_object_id",group));
        var member=new com.uobkh.caseapi.access.WorkbenchRbac.Context(alice,List.of(),members);
        var exMember=new com.uobkh.caseapi.access.WorkbenchRbac.Context(alice,List.of(),List.of());
        var rbac=mock(com.uobkh.caseapi.access.WorkbenchRbac.class);
        var verified=new CaseAccess(rbac,workflows);
        when(workflows.actionRoots(alice)).thenReturn(Set.of());

        var wrongRoot=json.createObjectNode().put("rootProcessId","wrong-root").put("taskId","task-fixture").put("sequence",1);
        wrongRoot.put("bindingVersion",4).put("candidatesHidden",false);
        wrongRoot.putArray("participants");
        assertThatThrownBy(()->tx.executeWithoutResult(status->participants.apply(id,wrongRoot)))
                .isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class,
                        denied->assertThat(denied.status().value()).isEqualTo(409));
        var assign=event(json,1,user("ASSIGNEE",alice),user("CANDIDATE",bob));
        var reassign=event(json,2,user("ASSIGNEE",bob));
        tx.executeWithoutResult(status->participants.apply(id,assign));
        assertThat(service.getVisible(id,aliceScope).id()).isEqualTo(id);
        assertThat(service.getVisible(id,bobScope).id()).isEqualTo(id);
        for (int version : List.of(0,2)) {
            var oldWriter=(com.fasterxml.jackson.databind.node.ObjectNode)event(json,2);
            if (version == 0) oldWriter.remove("bindingVersion");
            else oldWriter.put("bindingVersion",version);
            assertThatThrownBy(()->tx.executeWithoutResult(status->participants.apply(id,oldWriter)))
                    .isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class,
                            denied->assertThat(denied.status().value()).isEqualTo(409));
        }
        assertThat(service.getVisible(id,aliceScope).id()).isEqualTo(id);
        ((com.fasterxml.jackson.databind.node.ObjectNode)reassign).put("sequence",3);
        tx.executeWithoutResult(status->participants.apply(id,reassign));
        tx.executeWithoutResult(status->participants.apply(id,assign));
        assertThatThrownBy(()->service.getVisible(id,aliceScope)).isInstanceOf(com.uobkh.caseapi.common.ApiException.class);
        assertThat(db.queryForObject("SELECT active FROM case_participant WHERE case_id=? AND principal_id=?",Boolean.class,id,alice)).isFalse();

        tx.executeWithoutResult(status->participants.apply(id,event(json,4,user("DELEGATOR",alice),user("DELEGATE",bob))));
        assertThat(service.getVisible(id,aliceScope).id()).isEqualTo(id);
        assertThat(service.getVisible(id,bobScope).id()).isEqualTo(id);
        when(access.scope()).thenReturn(aliceScope);
        assertThat(service.listAll()).extracting(CaseDtos.CaseResponse::id).containsExactly(id);
        assertThat(service.list(0,10).totalElements()).isEqualTo(1);
        when(access.scope()).thenReturn(aliceScope.reading(false));
        long history=db.queryForObject("SELECT count(*) FROM case_status_history WHERE case_id=?",Long.class,id);
        assertThat(service.synchronizeVisibleWorkflow(id,alice).updatedAt()).isEqualTo(now.toInstant());
        assertThat(db.queryForObject("SELECT count(*) FROM case_status_history WHERE case_id=?",Long.class,id)).isEqualTo(history);
        assertThatThrownBy(()->service.requireCommandVisibility(id)).isInstanceOf(com.uobkh.caseapi.common.ApiException.class);
        verify(workflows,never()).runtime(anyString());

        long sequence=5;
        for (String groupId : List.of(group,"rbac-"+group,"entra-group-"+tenant+"-"+group)) {
            long current=sequence++;
            tx.executeWithoutResult(status->participants.apply(id,event(json,current,
                    user("ASSIGNEE",bob),user("COMPLETED_BY",bob),
                    Map.of("principalType","GROUP","principalId",groupId,"role","CANDIDATE_GROUP"))));
            assertThat(service.getVisible(id,verified.resolve(member).reading(true)).id()).isEqualTo(id);
            assertThatThrownBy(()->service.getVisible(id,verified.resolve(exMember).reading(true))).isInstanceOf(com.uobkh.caseapi.common.ApiException.class);
            assertThat(changes.revision(verified.resolve(member).reading(true))).isNotEqualTo(changes.revision(verified.resolve(exMember).reading(true)));
        }
        var done=event(json,8,user("ASSIGNEE",bob));
        tx.executeWithoutResult(status->participants.apply(id,done));
        assertThatThrownBy(()->service.getVisible(id,verified.resolve(member).reading(true)))
                .isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class,
                        denied->assertThat(denied.status().value()).isEqualTo(404));
        String revision=changes.revision(bobScope);
        tx.executeWithoutResult(status->participants.apply(id,done));
        assertThat(changes.revision(bobScope)).isEqualTo(revision);
        assertThat(service.getVisible(id,bobScope).id()).isEqualTo(id);
        assertThatThrownBy(()->service.getVisible(id,aliceScope)).isInstanceOf(com.uobkh.caseapi.common.ApiException.class);
        assertThatThrownBy(()->participants.apply(id,event(json,9,user("ASSIGNEE","Alice Example"))))
                .isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class,
                        denied->assertThat(denied.status().value()).isEqualTo(400));

        tx.executeWithoutResult(status->participants.apply(id,event(json,9,user("ASSIGNEE",alice))));
        assertThat(service.getVisible(id,aliceScope).id()).isEqualTo(id);
        var oldAssignment=new CaseAccess.Scope(alice,false,Set.of("process"));
        assertThat(service.getVisible(id,oldAssignment).id()).isEqualTo(id);
        db.update("INSERT INTO case_workflow(case_id,workflow_definition_key,workflow_instance_id,workflow_status,updated_at) VALUES(?,'part','next-process','RUNNING',?)",id,now);
        assertThatThrownBy(()->service.getVisible(id,oldAssignment)).isInstanceOf(com.uobkh.caseapi.common.ApiException.class);
        assertThat(service.getVisible(id,aliceScope).id()).isEqualTo(id);
        var terminal=(com.fasterxml.jackson.databind.node.ObjectNode)event(json,10,user("ASSIGNEE",alice),user("CANDIDATE",bob));
        terminal.put("ended",true).put("terminalHistory",true);
        tx.executeWithoutResult(status->participants.apply(id,terminal));
        assertThat(db.queryForObject("SELECT event_sequence FROM case_participant_task WHERE case_id=?",Long.class,id)).isEqualTo(10);
        assertThat(service.getVisible(id,aliceScope).id()).isEqualTo(id);
        assertThat(service.getVisible(id,bobScope).id()).isEqualTo(id);

        var controller = new com.uobkh.caseapi.access.InternalCaseController(service,
                mock(com.uobkh.caseapi.workflow.CaseRecoveryAuthorization.class),
                mock(com.uobkh.caseapi.access.InternalServiceTrust.class),mock(jakarta.validation.Validator.class));
        ReflectionTestUtils.setField(controller,"participants",participants);
        ReflectionTestUtils.setField(controller,"rbac",rbac);
        when(rbac.context(bob)).thenReturn(new com.uobkh.caseapi.access.WorkbenchRbac.Context(bob,List.of(),List.of()));
        assertThat((Map<?,?>)controller.creator(id,null,bob,"process")).isEqualTo(
                Map.of("caseNumber","PART-1","createdBy","creator","requestTypeCode","PART","participantView",true,"boundWorkflow",true,"currentWorkflow",false));
        assertThat((Map<?,?>)controller.creator(id,null,bob,"unbound")).isEqualTo(
                Map.of("caseNumber","PART-1","createdBy","creator","requestTypeCode","PART","participantView",false,"boundWorkflow",false,"currentWorkflow",false));

        var delegate = "entra-"+tenant+"-dddddddd-dddd-4ddd-8ddd-dddddddddddd";
        var delegateScope = new CaseAccess.Scope(delegate,false,Set.of()).reading(true);
        for (String task : List.of("delegation-returned","delegation-purged")) {
            var temporary = (com.fasterxml.jackson.databind.node.ObjectNode)event(json,1,
                    user("DELEGATOR",alice),user("ASSIGNEE",delegate),user("DELEGATE",delegate));
            temporary.put("taskId",task);
            tx.executeWithoutResult(status->participants.apply(id,temporary));
            assertThat(service.getVisible(id,delegateScope).id()).isEqualTo(id);
            var finalState = (com.fasterxml.jackson.databind.node.ObjectNode)event(json,2,user("ASSIGNEE",alice));
            finalState.put("taskId",task).put("ended",task.equals("delegation-purged"));
            tx.executeWithoutResult(status->participants.apply(id,finalState));
            assertThatThrownBy(()->service.getVisible(id,delegateScope)).isInstanceOf(com.uobkh.caseapi.common.ApiException.class);
            assertThat(service.getVisible(id,aliceScope).id()).isEqualTo(id);
        }

        var oldGroup = (com.fasterxml.jackson.databind.node.ObjectNode)event(json,11,
                user("ASSIGNEE",alice),Map.of("principalType","GROUP","principalId",group,"role","CANDIDATE_GROUP"));
        oldGroup.put("ended",true).put("terminalHistory",true);
        db.update("UPDATE case_participant SET active=FALSE WHERE case_id=? AND task_id='task-fixture' AND role='ASSIGNEE'",id);
        assertThat(db.queryForObject("SELECT active FROM case_participant WHERE case_id=? AND task_id='task-fixture' AND principal_id=? AND role='ASSIGNEE'",
                Boolean.class,id,alice)).isFalse();
        tx.executeWithoutResult(status->participants.apply(id,oldGroup));
        assertThat(db.queryForObject("SELECT active FROM case_participant WHERE case_id=? AND task_id='task-fixture' AND principal_id=? AND role='ASSIGNEE'",
                Boolean.class,id,alice)).isTrue();
        var groupOnly = "entra-"+tenant+"-eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";
        when(workflows.actionRoots(groupOnly)).thenReturn(Set.of());
        var groupReader=verified.resolve(new com.uobkh.caseapi.access.WorkbenchRbac.Context(groupOnly,List.of(),members)).reading(true);
        assertThat(service.getVisible(id,groupReader).id()).isEqualTo(id);
        assertThatThrownBy(()->service.getVisible(id,verified.resolve(
                new com.uobkh.caseapi.access.WorkbenchRbac.Context(groupOnly,List.of(),List.of())).reading(true)))
                .isInstanceOf(com.uobkh.caseapi.common.ApiException.class);
        for (var reader : List.of(aliceScope, bobScope, groupReader)) {
            when(access.scope()).thenReturn(reader.reading(false));
            assertThatThrownBy(()->service.requireCommandVisibility(id))
                    .isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class,
                            denied->assertThat(denied.status().value()).isEqualTo(404));
            assertThat(service.synchronizeVisibleWorkflow(id,reader.actor()).updatedAt()).isEqualTo(now.toInstant());
        }
        var endedAfterReassignment=(com.fasterxml.jackson.databind.node.ObjectNode)event(json,12,user("ASSIGNEE",delegate));
        endedAfterReassignment.put("ended",true).put("terminalHistory",false).put("candidatesHidden",true);
        tx.executeWithoutResult(status->participants.apply(id,endedAfterReassignment));
        assertThatThrownBy(()->service.getVisible(id,groupReader))
                .isInstanceOfSatisfying(com.uobkh.caseapi.common.ApiException.class,
                        denied->assertThat(denied.status().value()).isEqualTo(404));
        assertThat(db.queryForObject("SELECT active FROM case_participant WHERE case_id=? AND task_id='task-fixture' AND principal_id=? AND role='ASSIGNEE'",
                Boolean.class,id,alice)).isFalse();
    }

    @Test void caseCreateKeepsPendingStartAndSyncReturns503WhenWorkflowCredentialFails() throws Exception {
        var root = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        new JdbcTemplate(root).execute("CREATE DATABASE credential_failures");
        String url = postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/credential_failures");
        var source = new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(source).defaultSchema("case_application").schemas("case_application").load().migrate();
        source.setUrl(url + (url.contains("?") ? "&" : "?") + "currentSchema=case_application");
        var db = new JdbcTemplate(source);
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        var clock = java.time.Clock.fixed(Instant.parse("2026-10-22T00:00:00Z"), java.time.ZoneOffset.UTC);
        var now = Timestamp.from(clock.instant());
        long type = db.queryForObject(
                "INSERT INTO request_type(code,name,workflow_definition_key,created_by,created_at,updated_by,updated_at) VALUES('CRED','Cred fixture','credFlow','fixture',?,'fixture',?) RETURNING id",
                Long.class, now, now);
        db.update("INSERT INTO numbering_scheme(request_type_id,version_number,prefix,effective_from,created_by,created_at) VALUES(?,1,'CRED',DATE '2026-01-01','fixture',?)",
                type, now);

        var client = new WorkflowServiceClient("http://127.0.0.1:1", java.time.Duration.ofSeconds(1), java.time.Duration.ofSeconds(1));
        ReflectionTestUtils.setField(client, "caseKeyFile", "");
        var service = new CaseService(db, new CaseNumberAllocator(db), client, new ObjectMapper(), clock, tx);
        var access = mock(CaseAccess.class);
        when(access.scope()).thenReturn(new CaseAccess.Scope("creator", false, Set.of()));
        ReflectionTestUtils.setField(service, "access", access);
        var mvc = MockMvcBuilders.standaloneSetup(new CaseController(service, mock(CaseRecoveryAuthorization.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        // Missing key file: case create persists SUBMITTED / PENDING_START with safe lastError.
        mvc.perform(post("/api/v1/cases").header("X-Actor", "creator").contentType("application/json")
                        .content("{\"requestTypeCode\":\"CRED\",\"payload\":{}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.workflow.status").value("PENDING_START"))
                .andExpect(jsonPath("$.workflow.lastError").value("Case service credential unavailable"));

        // Failed JWT token exchange: case create also persists SUBMITTED / PENDING_START.
        var jwt = mock(com.uobkh.caseapi.access.ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        doThrow(new IllegalStateException("Service token exchange unavailable"))
                .when(jwt).forward(any(), any(), anyString(), anyString());
        ReflectionTestUtils.setField(client, "serviceJwt", jwt);
        mvc.perform(post("/api/v1/cases").header("X-Actor", "creator").contentType("application/json")
                        .content("{\"requestTypeCode\":\"CRED\",\"payload\":{}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.workflow.status").value("PENDING_START"))
                .andExpect(jsonPath("$.workflow.lastError").value("Case service credential unavailable"));

        assertThat(db.queryForObject("SELECT count(*) FROM case_workflow WHERE workflow_status='PENDING_START'", Long.class))
                .isEqualTo(2L);

        // Sync against a bound process surfaces 503 WORKFLOW_STATUS_UNAVAILABLE instead of 500.
        long boundId = db.queryForObject("SELECT id FROM business_case ORDER BY id ASC LIMIT 1", Long.class);
        db.update("UPDATE case_workflow SET workflow_instance_id='proc-bound', workflow_status='RUNNING' WHERE case_id=?", boundId);
        mvc.perform(post("/api/v1/cases/" + boundId + "/workflow/sync").header("X-Actor", "creator"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("WORKFLOW_STATUS_UNAVAILABLE"));
    }

    private Map<String,String> user(String role,String actor) {
        return Map.of("principalType","USER","principalId",actor,"role",role,"displayName","Same display name");
    }

    @SafeVarargs
    private final com.fasterxml.jackson.databind.JsonNode event(ObjectMapper json,long seq,Map<String,String>... participants) {
        return json.valueToTree(Map.of("rootProcessId","process","taskId","task-fixture","sequence",seq,
                "bindingVersion",4,"candidatesHidden",false,"participants",List.of(participants)));
    }
}
