package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.decisiondefinition.api.*;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.*;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.springframework.jdbc.core.simple.JdbcClient;
import java.util.*;
import java.util.concurrent.*;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.enabled=true","workflow.dependency-review.delay-ms=3600000","notification-service.outcomes.enabled=false","flowable.async-executor-activate=false"})
@Testcontainers(disabledWithoutDocker=true)
@org.springframework.test.annotation.DirtiesContext
class WorkflowDependencyReviewAcceptanceTest {
    @Container static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:18.6-alpine3.23")
            .withDatabaseName("review_test").withUsername("workflow").withPassword("workflow_test");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);r.add("spring.datasource.password",postgres::getPassword);
        r.add("flowable.database-schema",()->"flowable");r.add("flowable.database-schema-update",()->"true");
    }
    @Autowired WorkflowDefinitionService workflows;
    @Autowired DecisionDefinitionService decisions;
    @Autowired WorkflowDependencyReview review;
    @Autowired DependencyPublicationWorker worker;
    @Autowired DependencyBindings bindings;
    @Autowired JdbcClient jdbc;
    @Autowired EmailTemplatePublications emailPublications;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.uobkh.workflowplatform.notification.NotificationTemplateClient templateClient;
    @Autowired org.flowable.engine.RuntimeService runtime;
    @Autowired org.flowable.engine.RepositoryService engineRepository;

    @Test void emailPublicationPreparesReviewAndApplyKeepsLiveEditsAndRunningVersion() {
        String key="test.email-"+UUID.randomUUID();
        observe(key,1,java.time.Instant.parse("2000-01-01T00:00:00Z"));
        var parent=workflow(WorkflowType.MAIN);
        String original=emailProcess(parent.definition().key(),key,1);
        save(parent,original); var published=workflows.publish(parent.definition().id(),"test");drain();
        var running=runtime.startProcessInstanceById(published.flowableProcessDefinitionId());
        observe(key,2,java.time.Instant.now());drain();
        assertThat(workflows.get(parent.definition().id()).definition().needsReview()).isTrue();
        var opened=review.open(parent.definition().id());
        assertThat(opened.updates()).hasSize(1);
        assertThat(opened.updates().getFirst().kind()).isEqualTo("EMAIL_TEMPLATE");
        assertThat(opened.updates().getFirst().name()).isEqualTo(key);
        assertThat(workflows.versionResponse(parent.definition().id(),1).bpmnXml()).isEqualTo(published.bpmnXml());
        assertThat(jdbc.sql("SELECT count(*) FROM application.workflow_review_alert WHERE workflow_definition_id=:id")
                .param("id",parent.definition().id()).query(Long.class).single()).isPositive();
        String unsaved=opened.draft().bpmnXml().replace("Manager Approval","My unsaved edit");
        var applied=review.review(parent.definition().id(),new WorkflowDependencyReview.ReviewRequest(unsaved,opened.draft().lockVersion(),opened.revision(),true),"author");
        assertThat(applied.draft().bpmnXml()).contains("My unsaved edit");
        assertThat(bindings.read(applied.draft().bpmnXml())).filteredOn(p->p.kind().startsWith("EMAIL_")).extracting(DependencyBindings.Binding::version).containsOnly(2);
        var next=workflows.publish(parent.definition().id(),"author",new WorkflowDependencyReview.PublishRequest(applied.draft().lockVersion(),applied.revision()));
        assertThat(runtime.createProcessInstanceQuery().processInstanceId(running.getId()).singleResult().getProcessDefinitionId()).isEqualTo(published.flowableProcessDefinitionId());
        assertThat(engineRepository.getBpmnModel(published.flowableProcessDefinitionId()).getMainProcess().getFlowElement("email")
                .getAttributeValue(ReusableOverrides.APP_NS,"notificationTemplateVersion")).isEqualTo("1");
        assertThat(engineRepository.getBpmnModel(next.flowableProcessDefinitionId()).getMainProcess().getFlowElement("email")
                .getAttributeValue(ReusableOverrides.APP_NS,"notificationTemplateVersion")).isEqualTo("2");
    }

    @Test void emailExistingDraftIsPreservedAndKeepRequiresReviewForTheNextPublication() {
        String key="test.keep-"+UUID.randomUUID();observe(key,1,java.time.Instant.parse("2000-01-01T00:00:00Z"));
        var parent=workflow(WorkflowType.MAIN);save(parent,emailProcess(parent.definition().key(),key,1));workflows.publish(parent.definition().id(),"test");drain();
        var draft=workflows.createDraft(parent.definition().id(),"author");
        String live=draft.bpmnXml().replace("Manager Approval","Saved author work");
        workflows.saveDraft(parent.definition().id(),new SaveDraftRequest(live,draft.lockVersion()),"author");
        observe(key,2,java.time.Instant.now());drain();
        assertThat(workflows.getDraft(parent.definition().id()).bpmnXml()).isEqualTo(live);
        var opened=review.open(parent.definition().id());
        assertThatThrownBy(()->workflows.publish(parent.definition().id(),"author")).isInstanceOf(ApiException.class).hasMessageContaining("Review the pending");
        var kept=review.review(parent.definition().id(),new WorkflowDependencyReview.ReviewRequest(live,opened.draft().lockVersion(),opened.revision(),false),"author");
        review.reconcile(parent.definition().id());assertThat(review.snapshot(parent.definition().id()).updates()).isEmpty();
        var oldPin=workflows.publish(parent.definition().id(),"author",new WorkflowDependencyReview.PublishRequest(kept.draft().lockVersion(),kept.revision()));
        assertThat(bindings.read(oldPin.bpmnXml())).filteredOn(p->p.kind().equals("EMAIL_TEMPLATE")).extracting(DependencyBindings.Binding::version).containsOnly(1);
        observe(key,2,java.time.Instant.now());drain();assertThat(workflows.get(parent.definition().id()).draft()).isNull();
        observe(key,3,java.time.Instant.now());drain();
        assertThat(review.snapshot(parent.definition().id()).updates()).hasSize(1);
        assertThat(review.snapshot(parent.definition().id()).updates().getFirst().targetVersion()).isEqualTo(3);
    }

    @Test void emailDiscoveryIsDurableDeduplicatedAndDoesNotAdvanceOnOutageOrRegression() {
        String key="test.observe-"+UUID.randomUUID();observe(key,2,java.time.Instant.now());
        UUID id=DependencyBindings.templateId(key);
        long count=jdbc.sql("SELECT count(*) FROM application.workflow_dependency_publication WHERE dependency_id=:id").param("id",id).query(Long.class).single();
        assertThat(count).isEqualTo(3);
        observe(key,2,java.time.Instant.now());observe(key,1,java.time.Instant.now());
        assertThat(jdbc.sql("SELECT published_version FROM application.workflow_email_template_publication WHERE dependency_id=:id").param("id",id).query(Integer.class).single()).isEqualTo(2);
        org.mockito.Mockito.when(templateClient.publishedPage(org.mockito.ArgumentMatchers.anyString())).thenThrow(new IllegalStateException("offline"));
        discoverAndAwaitScan("test.cursor");
        assertThat(jdbc.sql("SELECT after_key FROM application.workflow_email_template_scan WHERE id=1").query(String.class).single()).isEqualTo("test.cursor");
        org.mockito.Mockito.doReturn(List.of()).when(templateClient).publishedPage(org.mockito.ArgumentMatchers.anyString());
        discoverAndAwaitScan("");
        assertThat(jdbc.sql("SELECT count(*) FROM application.workflow_dependency_publication WHERE dependency_id=:id").param("id",id).query(Long.class).single()).isEqualTo(count);
    }

    @Test void bindingReviewCoversReminderFinalAndLiteralPerCallOverridesWithoutRewritingMappings() {
        String xml=BpmnFixtures.reminderUserTask("reminderBinding").replace("workflow.approval-reminder","test.regular")
                .replace("app:notificationTemplateVersion=\"3\"","app:notificationTemplateVersion=\"1\" app:reminderEndAction=\"FINAL_THEN_REJECT\" app:reminderFinalTemplateKey=\"test.final\" app:reminderFinalTemplateVersion=\"2\"");
        var pins=bindings.read(xml);assertThat(pins).extracting(DependencyBindings.Binding::kind).containsExactlyInAnyOrder("EMAIL_TEMPLATE","EMAIL_FINAL");
        var changes=new LinkedHashMap<DependencyBindings.Binding,Integer>();pins.forEach(pin->changes.put(pin,4));
        String patched=bindings.patch(xml,changes);assertThat(patched).contains("notificationDataMappings");
        assertThat(bindings.read(patched)).extracting(DependencyBindings.Binding::version).containsOnly(4);
        String overrides="[{&quot;elementId&quot;:&quot;send&quot;,&quot;property&quot;:&quot;notificationTemplateKey&quot;,&quot;value&quot;:&quot;test.override&quot;},{&quot;elementId&quot;:&quot;send&quot;,&quot;property&quot;:&quot;notificationTemplateVersion&quot;,&quot;value&quot;:&quot;1&quot;}]";
        String call=BpmnFixtures.parent("overrideBinding","call",UUID.randomUUID(),1).replace("calledElement=\"managerApproval\"","calledElement=\"managerApproval\" app:elementOverrides=\""+overrides+"\"");
        var override=bindings.read(call).stream().filter(pin->pin.kind().equals("EMAIL_OVERRIDE")).findFirst().orElseThrow();
        assertThat(bindings.read(bindings.patch(call,Map.of(override,5)))).filteredOn(pin->pin.kind().equals("EMAIL_OVERRIDE")).extracting(DependencyBindings.Binding::version).containsOnly(5);
    }

    private void observe(String key,int version,java.time.Instant time) {
        org.mockito.Mockito.when(templateClient.publishedPage(org.mockito.ArgumentMatchers.anyString())).thenReturn(List.of(
                new com.uobkh.workflowplatform.notification.NotificationTemplateClient.TemplateSummary(key,version,null,time)));
        discoverAndAwaitScan("");
    }
    private void discoverAndAwaitScan(String afterKey) {
        jdbc.sql("UPDATE application.workflow_email_template_scan SET after_key=:cursor,available_at=TIMESTAMP '2000-01-01 00:00:00',locked_until=NULL,lease_token=NULL")
                .param("cursor",afterKey).update();
        // Post-commit wakeups may win the lease; wait for their scan to commit before checking its effects.
        org.awaitility.Awaitility.await("Email template discovery scan to settle").pollInSameThread().pollDelay(Duration.ZERO)
                .pollInterval(Duration.ofMillis(50)).atMost(Duration.ofSeconds(30)).untilAsserted(()->{
                    emailPublications.discover();
                    var scan=jdbc.sql("SELECT after_key,available_at,available_at>TIMESTAMP '2000-01-01 00:00:00' AS attempted,locked_until,lease_token FROM application.workflow_email_template_scan WHERE id=1")
                            .query().singleRow();
                    assertThat(scan.get("attempted")).as("Discovery scan (cursor/retry/lease): %s",scan).isEqualTo(true);
                    assertThat(scan.get("locked_until")).as("Discovery scan: %s",scan).isNull();
                    assertThat(scan.get("lease_token")).as("Discovery scan: %s",scan).isNull();
                });
    }
    private String emailProcess(String process,String key,int version) {
        return BpmnFixtures.definitions(process,"""
                <bpmn:startEvent id="start"><bpmn:outgoing>a</bpmn:outgoing></bpmn:startEvent>
                <bpmn:userTask id="approvalTask" name="Manager Approval"><bpmn:incoming>a</bpmn:incoming><bpmn:outgoing>b</bpmn:outgoing></bpmn:userTask>
                <bpmn:serviceTask id="email" name="Email" app:activityType="INTERNAL" app:action="SEND_NOTIFICATION" app:notificationTo="person@example.com" app:notificationTemplateKey="%s" app:notificationTemplateVersion="%d">
                  <bpmn:incoming>b</bpmn:incoming><bpmn:outgoing>c</bpmn:outgoing>
                </bpmn:serviceTask>
                <bpmn:endEvent id="end"><bpmn:incoming>c</bpmn:incoming></bpmn:endEvent>
                <bpmn:sequenceFlow id="a" sourceRef="start" targetRef="approvalTask"/>
                <bpmn:sequenceFlow id="b" sourceRef="approvalTask" targetRef="email"/>
                <bpmn:sequenceFlow id="c" sourceRef="email" targetRef="end"/>
                """.formatted(key,version));
    }

    @Test void simultaneousPublicationsReuseOneDraftAndPreserveAnOpenEditorsUnsavedWork() throws Exception {
        var decision=decision(); var child=workflow(WorkflowType.REUSABLE);
        save(child,BpmnFixtures.reusableUserTask(child.definition().key(),"Approve")); workflows.publish(child.definition().id(),"test");
        var parent=workflow(WorkflowType.MAIN);
        save(parent,DmnFixtures.approvalProcess(parent.definition().key(),decision.definition().id(),1,child.definition().id(),1));
        String published=workflows.publish(parent.definition().id(),"test").bpmnXml();
        decisions.createDraft(decision.definition().id(),"test"); workflows.createDraft(child.definition().id(),"test");
        together(()->decisions.publish(decision.definition().id(),"test"),()->workflows.publish(child.definition().id(),"test"));
        jdbc.sql("UPDATE application.workflow_dependency_publication SET created_at=TIMESTAMP '2000-01-01 00:00:00' WHERE published_version=2 AND dependency_id IN (:decision,:child)")
                .param("decision",decision.definition().id()).param("child",child.definition().id()).update();
        drain();
        var draft=workflows.getDraft(parent.definition().id());
        assertThat(draft.version()).isEqualTo(2);
        assertThat(bindings.read(draft.bpmnXml())).extracting(DependencyBindings.Binding::version).containsOnly(2);
        assertThat(workflows.versionResponse(parent.definition().id(),1).bpmnXml()).isEqualTo(published);
        assertThat(workflows.get(parent.definition().id()).definition().needsReview()).isTrue();
        together(()->review.reconcile(parent.definition().id()),()->workflows.createDraft(parent.definition().id(),"other"));
        assertThat(workflows.versions(parent.definition().id()).stream().filter(v->v.status().name().equals("DRAFT"))).hasSize(1);
        var opened=review.open(parent.definition().id());
        assertThat(opened.updates()).hasSize(2);
        decisions.createDraft(decision.definition().id(),"test");decisions.publish(decision.definition().id(),"test");drain();
        var pending=review.snapshot(parent.definition().id());
        assertThat(pending.revision()).isGreaterThan(opened.revision());
        assertThat(pending.draft().bpmnXml()).isEqualTo(opened.draft().bpmnXml());
        String unsaved=opened.draft().bpmnXml().replace("Determine Approval","Author unsaved name");
        assertThatThrownBy(()->review.review(parent.definition().id(),new WorkflowDependencyReview.ReviewRequest(unsaved,opened.draft().lockVersion(),opened.revision(),true),"author"))
                .isInstanceOf(ApiException.class).hasMessageContaining("editor content has been preserved");
        var applied=review.review(parent.definition().id(),new WorkflowDependencyReview.ReviewRequest(unsaved,pending.draft().lockVersion(),pending.revision(),true),"author");
        assertThat(applied.updates()).isEmpty(); assertThat(applied.draft().bpmnXml()).contains("Author unsaved name");
        assertThat(bindings.read(applied.draft().bpmnXml()).stream().filter(p->p.kind().equals("DMN")).findFirst().orElseThrow().version()).isEqualTo(3);
        assertThatThrownBy(()->workflows.saveDraft(parent.definition().id(),new SaveDraftRequest(unsaved,opened.draft().lockVersion()),"stale"))
                .isInstanceOf(ApiException.class).hasMessageContaining("another session");
        assertThat(workflows.get(parent.definition().id()).definition().needsReview()).isFalse();
        decisions.createDraft(decision.definition().id(),"test"); decisions.publish(decision.definition().id(),"test");
        assertThatThrownBy(()->workflows.publish(parent.definition().id(),"author",new WorkflowDependencyReview.PublishRequest(applied.draft().lockVersion(),applied.revision())))
                .isInstanceOf(ApiException.class).hasMessageContaining("dependency review changed");
    }

    @Test void nestedUpdatesPropagateOnlyAfterReusablePublicationAndDeferralIsScopedToTheDraft() {
        var decision=decision(); var leaf=workflow(WorkflowType.REUSABLE);
        save(leaf,BpmnFixtures.reusableUserTask(leaf.definition().key(),"Leaf")); workflows.publish(leaf.definition().id(),"test");
        var reusable=workflow(WorkflowType.REUSABLE);
        save(reusable,DmnFixtures.approvalProcess(reusable.definition().key(),decision.definition().id(),1,leaf.definition().id(),1)); workflows.publish(reusable.definition().id(),"test");
        var parent=workflow(WorkflowType.MAIN);
        save(parent,BpmnFixtures.parent(parent.definition().key(),"call",reusable.definition().id(),1)); workflows.publish(parent.definition().id(),"test");
        decisions.createDraft(decision.definition().id(),"test"); decisions.publish(decision.definition().id(),"test"); drain();
        assertThat(workflows.get(reusable.definition().id()).definition().needsReview()).isTrue();
        assertThat(workflows.get(parent.definition().id()).draft()).isNull();
        var r=review.open(reusable.definition().id());
        review.review(reusable.definition().id(),new WorkflowDependencyReview.ReviewRequest(r.draft().bpmnXml(),r.draft().lockVersion(),r.revision(),true),"test");
        workflows.publish(reusable.definition().id(),"test"); drain();
        assertThat(workflows.get(parent.definition().id()).definition().needsReview()).isTrue();
        var p=review.open(parent.definition().id());
        String oldPin=p.draft().bpmnXml().replace("reusableWorkflowVersion=\"2\"","reusableWorkflowVersion=\"1\"");
        var kept=review.review(parent.definition().id(),new WorkflowDependencyReview.ReviewRequest(oldPin,p.draft().lockVersion(),p.revision(),false),"test");
        review.reconcile(parent.definition().id()); assertThat(review.snapshot(parent.definition().id()).updates()).isEmpty();
        workflows.publish(parent.definition().id(),"test",new WorkflowDependencyReview.PublishRequest(kept.draft().lockVersion(),kept.revision()));
        assertThat(bindings.read(workflows.versionResponse(parent.definition().id(),2).bpmnXml()).getFirst().version()).isEqualTo(1);
        jdbc.sql("UPDATE application.workflow_dependency_publication SET completed=FALSE,cursor_id=NULL,locked_until=NULL,lease_token=NULL WHERE dependency_id=:id AND published_version=2")
                .param("id",reusable.definition().id()).update();
        drain(); assertThat(workflows.get(parent.definition().id()).draft()).isNull();
        workflows.createDraft(parent.definition().id(),"test");
        assertThat(review.open(parent.definition().id()).updates()).hasSize(1);
    }

    @Test void existingHumanDraftIsNotRewrittenAndDraftSavesDoNotCreatePublicationWork() {
        var child=workflow(WorkflowType.REUSABLE); save(child,BpmnFixtures.reusableUserTask(child.definition().key(),"Before")); workflows.publish(child.definition().id(),"test");
        var parent=workflow(WorkflowType.MAIN); save(parent,BpmnFixtures.parent(parent.definition().key(),"call",child.definition().id(),1)); workflows.publish(parent.definition().id(),"test"); drain();
        var draft=workflows.createDraft(parent.definition().id(),"author");
        String edited=draft.bpmnXml().replace("Manager Approval","Author work"); workflows.saveDraft(parent.definition().id(),new SaveDraftRequest(edited,draft.lockVersion()),"author");
        long before=jdbc.sql("SELECT COUNT(*) FROM application.workflow_dependency_publication").query(Long.class).single();
        var childDraft=workflows.createDraft(child.definition().id(),"test"); workflows.saveDraft(child.definition().id(),new SaveDraftRequest(childDraft.bpmnXml(),childDraft.lockVersion()));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM application.workflow_dependency_publication").query(Long.class).single()).isEqualTo(before);
        workflows.publish(child.definition().id(),"test"); drain();
        assertThat(workflows.getDraft(parent.definition().id()).bpmnXml()).isEqualTo(edited);
        assertThat(review.snapshot(parent.definition().id()).updates()).hasSize(1);
        var ranked=workflows.list(null,null); int reviewIndex=-1,ordinaryIndex=-1;
        for(int i=0;i<ranked.size();i++) {if(ranked.get(i).id().equals(parent.definition().id())) reviewIndex=i; if(ranked.get(i).id().equals(child.definition().id())) ordinaryIndex=i;}
        assertThat(reviewIndex).isLessThan(ordinaryIndex);
    }
    @Test void aDeliberatelyHistoricalInitialPinDoesNotReopenForAnAlreadyObservedPublication() {
        var child=workflow(WorkflowType.REUSABLE);
        save(child,BpmnFixtures.reusableUserTask(child.definition().key(),"Initial approval")); workflows.publish(child.definition().id(),"test");
        workflows.createDraft(child.definition().id(),"test"); workflows.publish(child.definition().id(),"test");
        var parent=workflow(WorkflowType.MAIN);
        save(parent,BpmnFixtures.parent(parent.definition().key(),"call",child.definition().id(),1));
        assertThat(review.snapshot(parent.definition().id()).updates()).isEmpty();
        workflows.publish(parent.definition().id(),"test"); drain();
        assertThat(workflows.get(parent.definition().id()).draft()).isNull();
        assertThat(bindings.read(workflows.versionResponse(parent.definition().id(),1).bpmnXml()).getFirst().version()).isEqualTo(1);
        workflows.createDraft(child.definition().id(),"test"); workflows.publish(child.definition().id(),"test"); drain();
        var prepared=review.snapshot(parent.definition().id());
        assertThat(prepared.draft().version()).isEqualTo(2);
        assertThat(prepared.updates()).hasSize(1);
        assertThat(prepared.updates().getFirst().targetVersion()).isEqualTo(3);
    }
    private void together(Runnable first,Runnable second) throws Exception {
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var start=new CountDownLatch(1);
            var a=pool.submit(()->{await(start);first.run();});var b=pool.submit(()->{await(start);second.run();});
            start.countDown();a.get(30,TimeUnit.SECONDS);b.get(30,TimeUnit.SECONDS);
        }
    }
    private void await(CountDownLatch start) {try {start.await();} catch(InterruptedException e) {Thread.currentThread().interrupt();throw new RuntimeException(e);} }
    private void drain() {
        DependencyPublicationTestSupport.drain(worker,jdbc);
    }
    private WorkflowDetailResponse workflow(WorkflowType type) {String key="review"+UUID.randomUUID().toString().replace("-","");return workflows.create(new CreateWorkflowRequest(key,key,type,null),"test");}
    private void save(WorkflowDetailResponse w,String xml) {workflows.saveDraft(w.definition().id(),new SaveDraftRequest(xml,w.draft().lockVersion()),"test");}
    private DecisionDetailResponse decision() {var d=decisions.create(new CreateDecisionRequest("Review decision",null,null),"test");decisions.saveDraft(d.definition().id(),new SaveDecisionDraftRequest(DmnFixtures.approvalRouting(),d.draft().lockVersion()));decisions.publish(d.definition().id(),"test");return d;}
}
