package com.uobkh.workflowplatform.authoring;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import com.uobkh.workflowplatform.decisiondefinition.api.DecisionDefinitionController;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.notification.NotificationTemplateClient;
import com.uobkh.workflowplatform.notification.NotificationTemplateController;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowDefinitionController;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowDefinitionResponse;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowStatus;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkflowDefinitionReadAccessTest {
    private static final UUID ID = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final String WORKFLOWS = "/api/v1/workflow-definitions";
    private static final String DECISIONS = "/api/v1/decision-definitions";
    private static final String TEMPLATES = "/api/v1/notification-templates";
    private static final String TOKEN = "Bearer verified-user";
    private static final String SESSION = "valid-session";
    private static final List<String> WORKFLOW_READS = List.of(WORKFLOWS + "/" + ID,
            WORKFLOWS + "/" + ID + "/versions", WORKFLOWS + "/" + ID + "/versions/1",
            WORKFLOWS + "/" + ID + "/audit", TEMPLATES, TEMPLATES + "/versions");
    private static final List<String> DECISION_READS = List.of(DECISIONS + "/" + ID,
            DECISIONS + "/" + ID + "/versions", DECISIONS + "/" + ID + "/versions/1",
            DECISIONS + "/" + ID + "/audit");

    private final WorkbenchRbac rbac = mock(WorkbenchRbac.class);
    private final WorkflowDefinitionService workflows = mock(WorkflowDefinitionService.class);
    private final DecisionDefinitionService decisions = mock(DecisionDefinitionService.class);
    private final DefinitionAuditService audit = mock(DefinitionAuditService.class);
    private final NotificationTemplateClient templates = mock(NotificationTemplateClient.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var tokens = mock(DelegationEntraTokens.class);
        when(tokens.verify(TOKEN)).thenReturn(new DelegationEntraTokens.Identity("verified-user", "support-id"));
        when(rbac.caseSession("verified-user", SESSION)).thenReturn(new WorkbenchRbac.CaseSession(SESSION, true, 999));
        setRoles();

        var request = mock(HttpServletRequest.class);
        when(request.getHeader(anyString())).thenAnswer(call ->
                ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes())
                        .getRequest().getHeader(call.getArgument(0)));
        var personal = new LegacyDraftAdapter(null, new AuthoringAccess(rbac, tokens), request);
        var workflowController = new WorkflowDefinitionController(workflows, audit, null);
        var decisionController = new DecisionDefinitionController(decisions, audit);
        ReflectionTestUtils.setField(workflowController, "personal", personal);
        ReflectionTestUtils.setField(decisionController, "personal", personal);
        mvc = MockMvcBuilders.standaloneSetup(workflowController, decisionController, new NotificationTemplateController(templates, personal))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void signedInUserCannotReadDesignsEvenWithSpoofedHeaders() throws Exception {
        assertAllForbidden();
        for (var path : WORKFLOW_READS) assertForbidden(path, true);
        for (var path : DECISION_READS) assertForbidden(path, true);
        verifyNoInteractions(workflows, decisions, audit, templates);
    }

    @Test
    void signedInUserCanStillListWorkflowAndDecisionMetadata() throws Exception {
        when(workflows.list(WorkflowType.MAIN, null)).thenReturn(List.of(new WorkflowDefinitionResponse(
                ID, "approval", "Approval", null, WorkflowType.MAIN, WorkflowStatus.PUBLISHED,
                null, 1, Instant.EPOCH, Instant.EPOCH, 0, false)));
        mvc.perform(get(WORKFLOWS).queryParam("type", "MAIN").header("Authorization", TOKEN)
                        .header("X-Session-Id", SESSION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].key").value("approval"))
                .andExpect(jsonPath("$[0].latestPublishedVersion").value(1))
                .andExpect(jsonPath("$[0].bpmnXml").doesNotExist());
        mvc.perform(get(WORKFLOWS + "/reusable-versions").header("Authorization", TOKEN)
                        .header("X-Session-Id", SESSION))
                .andExpect(status().isOk());
        mvc.perform(get(DECISIONS).header("Authorization", TOKEN).header("X-Session-Id", SESSION))
                .andExpect(status().isOk());
        mvc.perform(get(DECISIONS + "/published-versions").header("Authorization", TOKEN)
                        .header("X-Session-Id", SESSION))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"workflow-editor", "workflow-publisher", "decision-editor", "decision-publisher"})
    void authoringRolesCanOnlyReadTheirOwnScope(String role) throws Exception {
        setRoles(role);
        boolean workflow = role.startsWith("workflow-");
        for (var path : workflow ? WORKFLOW_READS : DECISION_READS) {
            mvc.perform(get(path).header("Authorization", TOKEN).header("X-Session-Id", SESSION))
                    .andExpect(status().isOk());
        }
        for (var path : workflow ? DECISION_READS : WORKFLOW_READS) assertForbidden(path, false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"workflow-editor", "workflow-publisher"})
    void workflowAuthorsCanReadTemplateCatalogueAndContent(String role) throws Exception {
        setRoles(role);
        when(templates.list()).thenReturn(List.of(new NotificationTemplateClient.TemplateSummary(
                "workflow.approval", 1, "Approval reminder", Instant.EPOCH)));
        when(templates.allVersions()).thenReturn(List.of(new NotificationTemplateClient.TemplateVersion(
                "workflow.approval", 1, "EMAIL", "Approval reminder", "Approval needed", "Please approve",
                "<p>Please approve</p>", "template-author", Instant.EPOCH)));

        mvc.perform(get(TEMPLATES).header("Authorization", TOKEN).header("X-Session-Id", SESSION))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].key").value("workflow.approval"));
        mvc.perform(get(TEMPLATES + "/versions").header("Authorization", TOKEN).header("X-Session-Id", SESSION))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].htmlBody").value("<p>Please approve</p>"));
    }

    @Test
    void superadminWithoutAuthoringRolesIsForbidden() throws Exception {
        setRoles("superadmin");
        assertAllForbidden();
    }

    @Test
    void expiredOrInvalidSessionIsForbidden() throws Exception {
        setRoles("workflow-publisher", "decision-publisher");
        when(rbac.caseSession("verified-user", SESSION)).thenReturn(new WorkbenchRbac.CaseSession(SESSION, false, 0));
        assertAllForbidden();
    }

    @Test
    void encodedIdsAndMatrixParametersReachTheSameGuards() throws Exception {
        assertForbidden(WORKFLOWS + "/%63" + ID.toString().substring(1), false);
        assertForbidden(WORKFLOWS + "/" + ID + ";view=history/versions", false);
        assertForbidden(DECISIONS + "/%63" + ID.toString().substring(1) + "/versions/1", false);
        assertForbidden(DECISIONS + "/" + ID + ";view=history/audit", false);
        verifyNoInteractions(workflows, decisions, audit);
    }

    private void setRoles(String... roles) {
        when(rbac.context("verified-user")).thenReturn(new WorkbenchRbac.Context("verified-user", List.of(roles), List.of()));
    }

    private void assertAllForbidden() throws Exception {
        for (var path : WORKFLOW_READS) assertForbidden(path, false);
        for (var path : DECISION_READS) assertForbidden(path, false);
        verifyNoInteractions(workflows, decisions, audit, templates);
    }

    private void assertForbidden(String path, boolean spoofHeaders) throws Exception {
        var request = get(URI.create(path)).header("Authorization", TOKEN).header("X-Session-Id", SESSION);
        if (spoofHeaders) {
            request.header("X-Actor", "spoofed-author")
                    .header("X-User-Roles", "workflow-editor,workflow-publisher,decision-editor,decision-publisher");
        }
        String body = mvc.perform(request).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTHORING_FORBIDDEN"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("bpmnXml", "dmnXml", "subject", "textBody", "htmlBody", "createdBy");
    }
}
