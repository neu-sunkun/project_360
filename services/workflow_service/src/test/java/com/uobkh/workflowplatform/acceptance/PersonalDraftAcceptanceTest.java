package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.authoring.*;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.*;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.decisiondefinition.api.*;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.assertj.core.api.Assertions.*;
import static com.uobkh.workflowplatform.authoring.PersonalDraftService.Kind.*;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:personalDraftRoles;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class PersonalDraftAcceptanceTest {
    private AuthoringAccess.Actor decisionActor(AuthoringAccess.Actor actor){return new AuthoringAccess.Actor(actor.id(),actor.editor(),actor.publisher(),DECISION);}
    @Test void wrongAuthoringScopeCannotWriteReadOrPublishEvenForTheSameOwner() {
        var workflow=workflow();UUID wid=workflow.definition().id();
        var decision=decisions.create(new CreateDecisionRequest("Separate roles",null,null),"initial-author");UUID did=decision.definition().id();
        var own=drafts.open(DECISION,did,decisionActor(alice));
        assertThatThrownBy(()->drafts.open(DECISION,did,alice)).hasMessageContaining("Authoring permission");
        assertThatThrownBy(()->drafts.open(WORKFLOW,wid,decisionActor(alice))).hasMessageContaining("Authoring permission");
        assertThatThrownBy(()->drafts.save(DECISION,did,alice,DmnFixtures.approvalRouting(),own.draft().revision())).hasMessageContaining("Authoring permission");
        assertThatThrownBy(()->drafts.preview(DECISION,did,own.draft().id(),own.draft().revision(),alice)).hasMessageContaining("Authoring permission");
        assertThatThrownBy(()->drafts.history(DECISION,did,own.draft().id(),alice,0,25)).hasMessageContaining("Authoring permission");
        assertThatThrownBy(()->drafts.exportPublished(DECISION,did,1,publisher)).hasMessageContaining("Authoring permission");
        assertThatThrownBy(()->drafts.publish(DECISION,did,own.draft().id(),publisher,own.draft().revision(),own.contentSha256(),0,"Wrong role")).hasMessageContaining("Authoring permission");
        assertThat(drafts.mine(DECISION,did,decisionActor(alice)).draft()).isEqualTo(own.draft());
    }
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.uobkh.workflowplatform.access.WorkbenchRbac rbac;
    @Autowired PersonalDraftService drafts;

    @Test void saveAcceptsTickedTaskWithoutRole() {
        var definition = workflow();
        var saved = save(definition.definition().id(), alice, roleCheckedXml(definition, ""));
        assertThat(saved.draft().state()).isEqualTo("DRAFT");
    }

    @Test void submitRefusesTickedTaskWithoutRole() {
        var definition = workflow();
        UUID id = definition.definition().id();
        var saved = save(id, alice, roleCheckedXml(definition, ""));
        assertThatThrownBy(() -> drafts.submit(WORKFLOW, id, alice,
                new PersonalDraftService.Command(saved.draft().revision(), "Ready")))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getCode()).isEqualTo("REQUIRED_ROLE_MISSING"));
        assertThat(drafts.mine(WORKFLOW, id, alice).draft().state()).isEqualTo("DRAFT");
    }

    @Test void publishDoesNotRecheckRole() {
        var definition = workflow();
        UUID id = definition.definition().id();
        var saved = save(id, alice, roleCheckedXml(definition, "app:requiredRole='pif_ops'"));
        when(rbac.taskRoles()).thenReturn(List.of(new com.uobkh.workflowplatform.access.WorkbenchRbac.TaskRole("pif_ops", "PIF Ops")));
        var submitted = drafts.submit(WORKFLOW, id, alice,
                new PersonalDraftService.Command(saved.draft().revision(), "Ready"));
        org.mockito.Mockito.clearInvocations(rbac);
        drafts.publish(WORKFLOW, id, submitted.draft().id(), publisher, submitted.draft().revision(),
                submitted.contentSha256(), submitted.draft().baseVersion(), "Publish");
        org.mockito.Mockito.verifyNoInteractions(rbac);
    }

    private String roleCheckedXml(WorkflowDetailResponse definition, String role) {
        return xml(definition, "Review order").replace("<bpmn:userTask ", "<bpmn:userTask app:checkRequiredRole='true' " + role + " ");
    }
    @Autowired WorkflowDefinitionService workflows;
    @Autowired DecisionDefinitionService decisions;
    @Autowired WorkflowDependencyReview review;
    @Autowired DependencyBindings bindings;
    @Autowired JdbcClient jdbc;
    @Autowired javax.sql.DataSource dataSource;
    final AuthoringAccess.Actor alice=new AuthoringAccess.Actor("alice",true,true);
    final AuthoringAccess.Actor bob=new AuthoringAccess.Actor("bob",true,true);
    final AuthoringAccess.Actor publisher=new AuthoringAccess.Actor("publisher",false,true);
    private WorkflowDetailResponse workflow(){return workflows.create(new CreateWorkflowRequest("Personal draft test",null,WorkflowType.MAIN,null),"initial-author");}
    private PersonalDraftService.Snapshot save(UUID id,AuthoringAccess.Actor actor,String xml){var opened=drafts.open(WORKFLOW,id,actor);return drafts.save(WORKFLOW,id,actor,xml,opened.draft().revision());}
    private String xml(WorkflowDetailResponse w,String name){return BpmnFixtures.reusableUserTask(w.definition().key(),name);}

    @Test void submitWithDeliveryDisabledDoesNotCreateAnIntent() {
        var definition = workflow();
        UUID definitionId = definition.definition().id();
        var saved = save(definitionId, alice, xml(definition, "Submit without alerts"));
        var submitted = drafts.submit(WORKFLOW, definitionId, alice,
                new PersonalDraftService.Command(saved.draft().revision(), "Ready"));
        assertThat(submitted.draft().state()).isEqualTo("SUBMITTED");
        assertThat(jdbc.sql("SELECT count(*) FROM application.authoring_submission_alert WHERE draft_id=:id")
                .param("id", submitted.draft().id()).query(Long.class).single()).isZero();
    }

    @Test void awaitingPublicationMatchesCandidateVisibilityAndIsolatesKinds() throws Exception {
        var main = workflow();
        UUID mainId = main.definition().id();
        var own = save(mainId, alice, xml(main, "Own workflow"));
        drafts.submit(WORKFLOW, mainId, alice, new PersonalDraftService.Command(own.draft().revision(), "Ready"));
        var contributed = save(mainId, bob, xml(main, "Contributed workflow"));
        jdbc.sql("INSERT INTO application.authoring_contributor(draft_id,actor) VALUES(:draft,:actor)")
                .param("draft", contributed.draft().id()).param("actor", alice.id()).update();
        var latest = drafts.submit(WORKFLOW, mainId, bob, new PersonalDraftService.Command(contributed.draft().revision(), "Ready"));
        workflows.update(mainId, new UpdateWorkflowRequest("Renamed awaiting workflow", null), alice.id());

        var reusable = workflows.create(new CreateWorkflowRequest("Awaiting reusable", null, WorkflowType.REUSABLE, null), "initial-author");
        var reusableDraft = save(reusable.definition().id(), bob, xml(reusable, "Reusable task"));
        drafts.submit(WORKFLOW, reusable.definition().id(), bob, new PersonalDraftService.Command(reusableDraft.draft().revision(), "Ready"));
        var empty = workflow();
        save(empty.definition().id(), bob, xml(empty, "Still editing"));

        var decision = decisions.create(new CreateDecisionRequest("Awaiting decision", null, null), "initial-author");
        UUID decisionId = decision.definition().id();
        var decisionOwner = decisionActor(alice);
        var initial = drafts.open(DECISION, decisionId, decisionOwner);
        var saved = drafts.save(DECISION, decisionId, decisionOwner, DmnFixtures.approvalRouting(), initial.draft().revision());
        drafts.submit(DECISION, decisionId, decisionOwner, new PersonalDraftService.Command(saved.draft().revision(), "Ready"));

        var access = mock(AuthoringAccess.class);
        when(access.current(any(), eq(WORKFLOW))).thenReturn(alice);
        when(access.current(any(), eq(DECISION))).thenReturn(decisionOwner);
        var mvc = MockMvcBuilders.standaloneSetup(new PersonalDraftController(drafts, access, null))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/api/v1/authoring/WORKFLOW/{definition}/drafts", mainId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2)));
        mvc.perform(get("/api/v1/authoring/DECISION/{definition}/drafts", decisionId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)));

        String mainItem = "$.items[?(@.definitionId == '" + mainId + "')]";
        String reusableItem = "$.items[?(@.definitionId == '" + reusable.definition().id() + "')]";
        String decisionItem = "$.items[?(@.definitionId == '" + decisionId + "')]";
        mvc.perform(get("/api/v1/authoring/WORKFLOW/awaiting-publication"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(mainItem + ".count", contains(2)))
                .andExpect(jsonPath(mainItem + ".type", contains("MAIN")))
                .andExpect(jsonPath(mainItem + ".definitionName", contains("Renamed awaiting workflow")))
                .andExpect(jsonPath(mainItem + ".latestSubmittedAt", contains(latest.draft().updatedAt().toString())))
                .andExpect(jsonPath(reusableItem + ".count", contains(1)))
                .andExpect(jsonPath(reusableItem + ".type", contains("REUSABLE")))
                .andExpect(jsonPath("$.items[?(@.definitionId == '" + empty.definition().id() + "')]").isEmpty())
                .andExpect(jsonPath(decisionItem).isEmpty())
                .andExpect(jsonPath("$.items..owner").isEmpty())
                .andExpect(jsonPath("$.items..note").isEmpty())
                .andExpect(jsonPath("$.items..content").isEmpty());
        mvc.perform(get("/api/v1/authoring/DECISION/awaiting-publication"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(decisionItem + ".count", contains(1)))
                .andExpect(jsonPath(decisionItem + ".type", contains("DECISION")))
                .andExpect(jsonPath(mainItem).isEmpty());

        when(access.current(any(), eq(WORKFLOW))).thenReturn(new AuthoringAccess.Actor("editor", true, false));
        when(access.current(any(), eq(DECISION))).thenReturn(decisionActor(new AuthoringAccess.Actor("editor", true, false)));
        mvc.perform(get("/api/v1/authoring/WORKFLOW/awaiting-publication")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/authoring/DECISION/awaiting-publication")).andExpect(status().isForbidden());
    }

    @Test void concurrentOpeningReturnsOnePersonalDraft() throws Exception {
        var definition=workflow();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->drafts.open(WORKFLOW,definition.definition().id(),alice));
            var second=pool.submit(()->drafts.open(WORKFLOW,definition.definition().id(),alice));
            assertThat(first.get(20,TimeUnit.SECONDS).draft().id()).isEqualTo(second.get(20,TimeUnit.SECONDS).draft().id());
        }
        assertThat(jdbc.sql("SELECT count(*) FROM application.authoring_draft WHERE definition_id=:id AND owner_actor='alice'")
                .param("id",definition.definition().id()).query(Long.class).single()).isEqualTo(1);
    }
    @Test void postgresHistoryCannotBeUpdatedOrDeleted() throws Exception {
        try(var connection=dataSource.getConnection()) {
            org.junit.jupiter.api.Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName().equals("PostgreSQL"));
        }
        var definition=workflow();var opened=drafts.open(WORKFLOW,definition.definition().id(),alice);
        assertThatThrownBy(()->jdbc.sql("UPDATE application.authoring_revision SET content='tampered' WHERE draft_id=:id").param("id",opened.draft().id()).update())
                .isInstanceOf(org.springframework.dao.DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(()->jdbc.sql("DELETE FROM application.authoring_contributor WHERE draft_id=:id").param("id",opened.draft().id()).update())
                .isInstanceOf(org.springframework.dao.DataAccessException.class).hasMessageContaining("append-only");
        assertThat(drafts.preview(WORKFLOW,definition.definition().id(),opened.draft().id(),1,alice).draft().content()).isEqualTo(opened.draft().content());
    }

    @Test void isolatesOwnersReopensIdempotentlyAndRejectsStaleTabs() {
        var w=workflow();UUID id=w.definition().id();var a=drafts.open(WORKFLOW,id,alice);var b=drafts.open(WORKFLOW,id,bob);
        assertThat(a.draft().id()).isNotEqualTo(b.draft().id());assertThat(drafts.open(WORKFLOW,id,alice).draft().id()).isEqualTo(a.draft().id());
        var saved=drafts.save(WORKFLOW,id,alice,xml(w,"Alice work"),a.draft().revision());
        assertThat(drafts.mine(WORKFLOW,id,bob).draft().content()).isEqualTo(b.draft().content());
        assertThatThrownBy(()->drafts.save(WORKFLOW,id,alice,xml(w,"Stale tab"),a.draft().revision())).isInstanceOf(ApiException.class).hasMessageContaining("another session");
        assertThat(drafts.mine(WORKFLOW,id,alice).draft().content()).isEqualTo(saved.draft().content());
        assertThatThrownBy(()->drafts.save(WORKFLOW,id,publisher,xml(w,"Forbidden"),1)).isInstanceOf(ApiException.class).hasMessageContaining("Editor role");
        assertThatThrownBy(()->drafts.preview(WORKFLOW,id,a.draft().id(),1,new AuthoringAccess.Actor("outsider",true,false))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->drafts.preview(WORKFLOW,id,a.draft().id(),1,publisher)).isInstanceOf(ApiException.class);
    }
    @Test void preservesEveryRevisionAndAuditsExactXmlExports() {
        var w=workflow();UUID id=w.definition().id();var a=drafts.open(WORKFLOW,id,alice);
        var first=drafts.save(WORKFLOW,id,alice,xml(w,"First change"),a.draft().revision());
        var second=drafts.save(WORKFLOW,id,alice,xml(w,"Second change"),first.draft().revision());
        assertThat(drafts.history(WORKFLOW,id,a.draft().id(),alice,0,25).totalElements()).isEqualTo(3);
        var exported=drafts.export(WORKFLOW,id,a.draft().id(),first.draft().revision(),alice);
        assertThat(exported.content()).contains("First change").doesNotContain("Second change");
        assertThat(exported.contentSha256()).isEqualTo(DefinitionAuditService.contentSha256(exported.content()));
        drafts.transition(WORKFLOW,id,alice,new PersonalDraftService.Command(second.draft().revision(),"Archive unfinished work"),"DISCARDED");
        assertThat(drafts.preview(WORKFLOW,id,a.draft().id(),first.draft().revision(),alice).draft().content()).isEqualTo(first.draft().content());
    }
    @Test void freezesSubmissionRejectsSelfAndPublishesOnlyTheReviewedRevision() {
        var w=workflow();UUID id=w.definition().id();var a=save(id,alice,xml(w,"Reviewed"));
        var submitted=drafts.submit(WORKFLOW,id,alice,new PersonalDraftService.Command(a.draft().revision(),"Ready for peer review"));
        assertThatThrownBy(()->drafts.save(WORKFLOW,id,alice,xml(w,"Unreviewed"),submitted.draft().revision())).hasMessageContaining("Withdraw");
        assertThatThrownBy(()->drafts.publish(WORKFLOW,id,submitted.draft().id(),alice,submitted.draft().revision(),submitted.contentSha256(),0,"Self publication"))
                .isInstanceOf(ApiException.class).hasMessageContaining("cannot publish their own");
        assertThatThrownBy(()->drafts.publish(WORKFLOW,id,submitted.draft().id(),publisher,submitted.draft().revision(),"0".repeat(64),0,"Mismatched preview"))
                .isInstanceOf(ApiException.class).hasMessageContaining("preview changed");
        int version=drafts.publish(WORKFLOW,id,submitted.draft().id(),publisher,submitted.draft().revision(),submitted.contentSha256(),0,"Reviewed independently");
        assertThat(version).isEqualTo(1);assertThat(workflows.versionResponse(id,1).bpmnXml()).isEqualTo(a.draft().content());
        assertThat(workflows.versionResponse(id,1).createdBy()).isEqualTo(alice.id());
        assertThat(drafts.exportPublished(WORKFLOW,id,1,publisher).content()).isEqualTo(a.draft().content());
        assertThatThrownBy(()->drafts.publish(WORKFLOW,id,submitted.draft().id(),publisher,submitted.draft().revision(),submitted.contentSha256(),0,"Repeated request"))
                .isInstanceOf(ApiException.class);
    }
    @Test void publicationRetainsOtherOwnersAndRequiresRestartFromPublishedXml() {
        var w=workflow();UUID id=w.definition().id();var a=save(id,alice,xml(w,"Alice"));var b=save(id,bob,xml(w,"Bob"));
        var submitted=drafts.submit(WORKFLOW,id,alice,new PersonalDraftService.Command(a.draft().revision(),"Ready"));
        drafts.publish(WORKFLOW,id,submitted.draft().id(),publisher,submitted.draft().revision(),submitted.contentSha256(),0,"Independent publication");
        var retained=drafts.mine(WORKFLOW,id,bob);assertThat(retained.staleBase()).isTrue();assertThat(retained.draft().content()).isEqualTo(b.draft().content());
        assertThat(retained.latestPublishedVersion()).isEqualTo(1);
        assertThat(drafts.owned(WORKFLOW,bob,0,25,true,id).items()).singleElement().satisfies(s->assertThat(s.staleBase()).isTrue());
        assertThatThrownBy(()->drafts.submit(WORKFLOW,id,bob,new PersonalDraftService.Command(b.draft().revision(),"Stale"))).hasMessageContaining("Update to the latest version");
        assertThatThrownBy(()->drafts.rebase(WORKFLOW,id,bob,new PersonalDraftService.Command(b.draft().revision(),"Keep old content"),1)).hasMessageContaining("no longer supported");
        var canonical=workflows.createDraft(id,"initial-author");
        workflows.saveDraft(id,new SaveDraftRequest(xml(w,"Unpublished system draft"),canonical.lockVersion()));
        var restarted=drafts.restartLatest(WORKFLOW,id,bob,b.draft().revision(),1);
        assertThat(restarted.draft().content()).isEqualTo(a.draft().content());assertThat(restarted.staleBase()).isFalse();
        assertThat(restarted.draft().baseVersion()).isEqualTo(1);
        assertThat(restarted.draft().id()).isEqualTo(b.draft().id());
        assertThat(restarted.draft().sourceVersionId()).isEqualTo(workflows.versionResponse(id,1).id());
        assertThat(drafts.preview(WORKFLOW,id,b.draft().id(),b.draft().revision(),bob).draft().content()).isEqualTo(b.draft().content());
        assertThat(drafts.history(WORKFLOW,id,b.draft().id(),bob,0,25).items()).anyMatch(r->r.action().equals("RESTARTED_FROM_PUBLISHED"));
        assertThat(drafts.owned(WORKFLOW,bob,0,25,true,id).items()).singleElement().satisfies(s->assertThat(s.staleBase()).isFalse());
        var edited=drafts.save(WORKFLOW,id,bob,xml(w,"Alice plus Bob manually reapplied"),restarted.draft().revision());
        var next=drafts.submit(WORKFLOW,id,bob,new PersonalDraftService.Command(edited.draft().revision(),"Ready from latest version"));
        assertThat(drafts.publish(WORKFLOW,id,next.draft().id(),alice,next.draft().revision(),next.contentSha256(),1,"Peer review")).isEqualTo(2);
    }
    @Test void outdatedSubmittedRevisionCannotPublishAndOwnerCanRestartWithoutWithdrawing() {
        var w=workflow();UUID id=w.definition().id();var a=save(id,alice,xml(w,"Latest approved node"));var b=save(id,bob,xml(w,"Old competing node"));
        var sa=drafts.submit(WORKFLOW,id,alice,new PersonalDraftService.Command(a.draft().revision(),"Ready A"));
        var sb=drafts.submit(WORKFLOW,id,bob,new PersonalDraftService.Command(b.draft().revision(),"Ready B"));
        drafts.publish(WORKFLOW,id,sa.draft().id(),publisher,sa.draft().revision(),sa.contentSha256(),0,"Publish A");
        assertThat(drafts.candidates(WORKFLOW,id,publisher,0,25).items()).singleElement().satisfies(c->assertThat(c.staleBase()).isTrue());
        assertThatThrownBy(()->drafts.publish(WORKFLOW,id,sb.draft().id(),publisher,sb.draft().revision(),sb.contentSha256(),0,"Publish obsolete B"))
                .hasMessageContaining("Update to the latest version");
        var restarted=drafts.restartLatest(WORKFLOW,id,bob,sb.draft().revision(),1);
        assertThat(restarted.draft().state()).isEqualTo("DRAFT");assertThat(restarted.draft().content()).isEqualTo(a.draft().content());
        assertThat(drafts.candidates(WORKFLOW,id,publisher,0,25).items()).isEmpty();
        assertThat(drafts.preview(WORKFLOW,id,sb.draft().id(),sb.draft().revision(),bob).draft().content()).isEqualTo(b.draft().content());
        assertThat(workflows.versionResponse(id,1).bpmnXml()).isEqualTo(a.draft().content());
        assertThatThrownBy(()->drafts.publish(WORKFLOW,id,sb.draft().id(),publisher,sb.draft().revision(),sb.contentSha256(),0,"Old preview"))
                .isInstanceOf(ApiException.class);
    }
    @Test void restartRejectsChangedPublicationStaleTabsAndNonOwnersWithoutMutation() {
        var w=workflow();UUID id=w.definition().id();var a=save(id,alice,xml(w,"Published A"));var b=save(id,bob,xml(w,"Private B"));
        var sa=drafts.submit(WORKFLOW,id,alice,new PersonalDraftService.Command(a.draft().revision(),"Ready"));
        drafts.publish(WORKFLOW,id,sa.draft().id(),publisher,sa.draft().revision(),sa.contentSha256(),0,"Reviewed");
        assertThatThrownBy(()->drafts.restartLatest(WORKFLOW,id,bob,b.draft().revision(),2)).hasMessageContaining("Published version changed again");
        assertThatThrownBy(()->drafts.restartLatest(WORKFLOW,id,bob,b.draft().revision()-1,1)).hasMessageContaining("another session");
        assertThatThrownBy(()->drafts.restartLatest(WORKFLOW,id,publisher,b.draft().revision(),1)).hasMessageContaining("Editor role");
        assertThatThrownBy(()->drafts.restartLatest(WORKFLOW,id,new AuthoringAccess.Actor("outsider",true,false),b.draft().revision(),1)).isInstanceOf(ApiException.class);
        assertThat(drafts.mine(WORKFLOW,id,bob).draft()).isEqualTo(b.draft());
        var restarted=drafts.restartLatest(WORKFLOW,id,bob,b.draft().revision(),1);
        assertThatThrownBy(()->drafts.restartLatest(WORKFLOW,id,bob,b.draft().revision(),1)).hasMessageContaining("another session");
        assertThatThrownBy(()->drafts.restartLatest(WORKFLOW,id,bob,restarted.draft().revision(),1)).hasMessageContaining("already based");
        assertThatThrownBy(()->drafts.save(WORKFLOW,id,bob,b.draft().content(),b.draft().revision())).hasMessageContaining("another session");
        assertThat(drafts.mine(WORKFLOW,id,bob).draft()).isEqualTo(restarted.draft());
    }
    @Test void reusableAndDecisionDraftsAlsoRestartFromExactPublishedContent() {
        var w=workflows.create(new CreateWorkflowRequest("Reusable restart",null,WorkflowType.REUSABLE,null),"initial-author");UUID id=w.definition().id();
        var b=save(id,bob,xml(w,"Old reusable"));var a=save(id,alice,xml(w,"Published reusable"));
        var sa=drafts.submit(WORKFLOW,id,alice,new PersonalDraftService.Command(a.draft().revision(),"Ready"));
        drafts.publish(WORKFLOW,id,sa.draft().id(),publisher,sa.draft().revision(),sa.contentSha256(),0,"Reviewed reusable");
        assertThat(drafts.restartLatest(WORKFLOW,id,bob,b.draft().revision(),1).draft().content()).isEqualTo(a.draft().content());
        var decision=decisions.create(new CreateDecisionRequest("Decision restart",null,null),"initial-author");UUID did=decision.definition().id();
        var db=drafts.open(DECISION,did,decisionActor(bob));var da=drafts.open(DECISION,did,decisionActor(alice));
        var saved=drafts.save(DECISION,did,decisionActor(alice),DmnFixtures.approvalRouting(),da.draft().revision());
        var ds=drafts.submit(DECISION,did,decisionActor(alice),new PersonalDraftService.Command(saved.draft().revision(),"Ready decision"));
        drafts.publish(DECISION,did,ds.draft().id(),decisionActor(publisher),ds.draft().revision(),ds.contentSha256(),0,"Reviewed decision");
        assertThatThrownBy(()->drafts.submit(DECISION,did,decisionActor(bob),new PersonalDraftService.Command(db.draft().revision(),"Old decision"))).hasMessageContaining("Update to the latest version");
        var restarted=drafts.restartLatest(DECISION,did,decisionActor(bob),db.draft().revision(),1);
        assertThat(restarted.draft().content()).isEqualTo(DmnFixtures.approvalRouting());assertThat(restarted.staleBase()).isFalse();
        assertThat(drafts.preview(DECISION,did,db.draft().id(),db.draft().revision(),decisionActor(bob)).draft().content()).isEqualTo(db.draft().content());
        assertThat(drafts.owned(DECISION,decisionActor(bob),0,25,true,did).items()).singleElement().satisfies(s->assertThat(s.staleBase()).isFalse());
    }
    @Test void decisionsUseTheSameIndependentPublicationAndExportRules() {
        var decision=decisions.create(new CreateDecisionRequest("Personal decision",null,null),"initial-author");UUID id=decision.definition().id();
        var opened=drafts.open(DECISION,id,decisionActor(alice));var saved=drafts.save(DECISION,id,decisionActor(alice),DmnFixtures.approvalRouting(),opened.draft().revision());
        var submitted=drafts.submit(DECISION,id,decisionActor(alice),new PersonalDraftService.Command(saved.draft().revision(),"Decision ready"));
        assertThatThrownBy(()->drafts.publish(DECISION,id,submitted.draft().id(),decisionActor(alice),submitted.draft().revision(),submitted.contentSha256(),0,"Own decision"))
                .hasMessageContaining("cannot publish their own");
        assertThat(drafts.publish(DECISION,id,submitted.draft().id(),decisionActor(publisher),submitted.draft().revision(),submitted.contentSha256(),0,"Reviewed decision")).isEqualTo(1);
        assertThat(drafts.exportPublished(DECISION,id,1,decisionActor(publisher)).content()).isEqualTo(DmnFixtures.approvalRouting());
    }
    @Test void twoPublishersCanReviewEachOthersIndependentWorkFromUntouchedStartingTemplates() {
        var creator=new AuthoringAccess.Actor("entra-template-creator",true,true);
        var workflow=workflows.create(new CreateWorkflowRequest("Starting template",null,WorkflowType.MAIN,null),creator.id());
        UUID workflowId=workflow.definition().id();
        var opened=drafts.open(WORKFLOW,workflowId,bob);
        var saved=drafts.save(WORKFLOW,workflowId,bob,xml(workflow,"Bob independently authored this"),opened.draft().revision());
        assertThat(saved.authors()).containsExactly(bob.id());
        var submitted=drafts.submit(WORKFLOW,workflowId,bob,new PersonalDraftService.Command(saved.draft().revision(),"Independent peer draft"));
        assertThat(drafts.publish(WORKFLOW,workflowId,submitted.draft().id(),creator,submitted.draft().revision(),submitted.contentSha256(),0,"Reviewed Bob's draft")).isEqualTo(1);
        var decision=decisions.create(new CreateDecisionRequest("Starting decision template",null,null),creator.id());
        UUID decisionId=decision.definition().id();
        var openedDecision=drafts.open(DECISION,decisionId,decisionActor(bob));
        var savedDecision=drafts.save(DECISION,decisionId,decisionActor(bob),DmnFixtures.approvalRouting(),openedDecision.draft().revision());
        assertThat(savedDecision.authors()).containsExactly(bob.id());
        var submittedDecision=drafts.submit(DECISION,decisionId,decisionActor(bob),new PersonalDraftService.Command(savedDecision.draft().revision(),"Peer decision"));
        assertThat(drafts.publish(DECISION,decisionId,submittedDecision.draft().id(),decisionActor(creator),submittedDecision.draft().revision(),submittedDecision.contentSha256(),0,"Reviewed Bob's decision")).isEqualTo(1);
    }
    @Test void dependencyReviewBelongsToEachOwnerAndOnlyOneSystemDraftExists() {
        var child=workflows.create(new CreateWorkflowRequest("Child",null,WorkflowType.REUSABLE,null),"initial-author");
        workflows.saveDraft(child.definition().id(),new SaveDraftRequest(xml(child,"Child v1"),child.draft().lockVersion()));workflows.publish(child.definition().id(),"initial-author");
        var parent=workflow();UUID id=parent.definition().id();
        workflows.saveDraft(id,new SaveDraftRequest(BpmnFixtures.parent(parent.definition().key(),"callChild",child.definition().id(),1),parent.draft().lockVersion()));workflows.publish(id,"initial-author");
        var a=drafts.open(WORKFLOW,id,alice);var b=drafts.open(WORKFLOW,id,bob);
        var childDraft=workflows.createDraft(child.definition().id(),"initial-author");
        workflows.saveDraft(child.definition().id(),new SaveDraftRequest(xml(child,"Child v2"),childDraft.lockVersion()));workflows.publish(child.definition().id(),"initial-author");
        review.reconcile(id);drafts.reconcilePublication(id,"REUSABLE",child.definition().id(),2);
        var update=drafts.mine(WORKFLOW,id,alice);assertThat(update.updates()).hasSize(1);
        var applied=drafts.review(WORKFLOW,id,alice,a.draft().content(),a.draft().revision(),update.reviewRevision(),true);
        assertThat(applied.updates()).isEmpty();assertThat(bindings.read(applied.draft().content())).extracting(DependencyBindings.Binding::version).containsExactly(2);
        assertThat(drafts.mine(WORKFLOW,id,bob).updates()).hasSize(1);assertThat(drafts.mine(WORKFLOW,id,bob).draft().content()).isEqualTo(b.draft().content());
        assertThat(jdbc.sql("SELECT count(*) FROM application.workflow_version WHERE workflow_definition_id=:id AND status='DRAFT'").param("id",id).query(Long.class).single()).isEqualTo(1);
        assertThat(drafts.hasPending(id)).isTrue();
    }
    @Test void personalOnlyReferencesNotifyAndKeepAcknowledgementSurvivesPublicationReplay() {
        var child=workflows.create(new CreateWorkflowRequest("Personal child",null,WorkflowType.REUSABLE,null),"initial-author");
        workflows.saveDraft(child.definition().id(),new SaveDraftRequest(xml(child,"Child v1"),child.draft().lockVersion()));workflows.publish(child.definition().id(),"initial-author");
        var parent=workflow();UUID id=parent.definition().id();
        workflows.saveDraft(id,new SaveDraftRequest(xml(parent,"No child yet"),parent.draft().lockVersion()));workflows.publish(id,"initial-author");
        var opened=drafts.open(WORKFLOW,id,alice);
        var saved=drafts.save(WORKFLOW,id,alice,BpmnFixtures.parent(parent.definition().key(),"newChild",child.definition().id(),1),opened.draft().revision());
        var nextChild=workflows.createDraft(child.definition().id(),"initial-author");
        workflows.saveDraft(child.definition().id(),new SaveDraftRequest(xml(child,"Child v2"),nextChild.lockVersion()));workflows.publish(child.definition().id(),"initial-author");
        drafts.reconcilePublication(id,"REUSABLE",child.definition().id(),2);
        assertThat(jdbc.sql("SELECT count(*) FROM application.workflow_review_alert WHERE workflow_definition_id=:id AND personal_signal=TRUE").param("id",id).query(Long.class).single()).isEqualTo(1);
        var pending=drafts.mine(WORKFLOW,id,alice);
        var kept=drafts.review(WORKFLOW,id,alice,saved.draft().content(),saved.draft().revision(),pending.reviewRevision(),false);
        var submitted=drafts.submit(WORKFLOW,id,alice,new PersonalDraftService.Command(kept.draft().revision(),"Keep existing child for compatibility"));
        drafts.publish(WORKFLOW,id,submitted.draft().id(),publisher,submitted.draft().revision(),submitted.contentSha256(),1,"Reviewed pinned child" );
        review.reconcilePublication(id,"REUSABLE",child.definition().id(),2,java.time.Instant.now());
        assertThat(jdbc.sql("SELECT count(*) FROM application.workflow_version WHERE workflow_definition_id=:id AND status='DRAFT'").param("id",id).query(Long.class).single()).isZero();
        assertThat(bindings.read(workflows.versionResponse(id,2).bpmnXml())).extracting(DependencyBindings.Binding::version).containsExactly(1);
    }
}
