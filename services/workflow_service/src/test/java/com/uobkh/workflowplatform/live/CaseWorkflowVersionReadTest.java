package com.uobkh.workflowplatform.live;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.access.WorkflowCaseAccess;
import com.uobkh.workflowplatform.access.WorkflowCaseAccessFilter;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import com.uobkh.workflowplatform.delegation.DelegationEntraFilter;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import com.uobkh.workflowplatform.groupvoting.CaseCreatorClient;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDependencyEntity;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionEntity;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDependencyRepository;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowVersionRepository;
import com.uobkh.workflowplatform.workflowexecution.api.CaseWorkflowVersionController;
import org.flowable.engine.HistoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.task.api.TaskQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.filter.RequestContextFilter;

import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CaseWorkflowVersionReadTest {
    private static final UUID ROOT = new UUID(0, 1);
    private static final UUID CHILD = new UUID(0, 2);
    private static final UUID GRANDCHILD = new UUID(0, 3);
    private static final UUID DRAFT = new UUID(0, 4);
    private static final UUID UNRELATED = new UUID(0, 5);
    private static final String VIEWER = "viewer";
    private static final String OUTSIDER = "outsider";
    private static final String IDENTITY = DelegationEntraTokens.Identity.class.getName();

    private final WorkbenchRbac rbac = mock(WorkbenchRbac.class);
    private final HistoryService history = mock(HistoryService.class);
    private final CaseCreatorClient cases = mock(CaseCreatorClient.class);
    private final WorkflowVersionRepository versions = mock(WorkflowVersionRepository.class);
    private final WorkflowDependencyRepository dependencies = mock(WorkflowDependencyRepository.class);
    private final Map<String, HistoricProcessInstance> processFixtures = new HashMap<>();
    private CaseWorkflowVersionController controller;
    private DelegationEntraFilter authFilter;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var tokens = mock(DelegationEntraTokens.class);
        for (String actor : List.of(VIEWER, OUTSIDER)) {
            when(rbac.context(actor)).thenReturn(new WorkbenchRbac.Context(actor, List.of(), List.of()));
            when(tokens.verify("Bearer " + actor)).thenReturn(new DelegationEntraTokens.Identity(actor, ""));
        }
        when(tokens.verify(null)).thenThrow(new ApiException(HttpStatus.UNAUTHORIZED, "DELEGATION_TOKEN_REQUIRED", "User token required"));

        var tasks = mock(TaskService.class);
        var taskQuery = mock(TaskQuery.class, RETURNS_SELF);
        when(tasks.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.listPage(0, 200)).thenReturn(List.of());
        var historyQuery = mock(HistoricProcessInstanceQuery.class);
        when(history.createHistoricProcessInstanceQuery()).thenReturn(historyQuery);
        when(historyQuery.processInstanceId(anyString())).thenAnswer(call -> {
            var selected = mock(HistoricProcessInstanceQuery.class);
            when(selected.singleResult()).thenReturn(processFixtures.get(call.getArgument(0)));
            return selected;
        });
        process("case-root", null, "CASE", "42", "pinned-root-deployment");
        process("case-child", "case-root", null, null, "child-deployment");
        process("test-root", null, "TEST", "43", "pinned-root-deployment");
        when(cases.owner("42", "CASE-42", VIEWER, "case-root"))
                .thenReturn(new CaseCreatorClient.Owner(null, VIEWER, true, true, true));
        when(cases.owner("42", "CASE-42", OUTSIDER, "case-root"))
                .thenReturn(new CaseCreatorClient.Owner(null, VIEWER, false, true, true));

        authFilter = new DelegationEntraFilter(tokens);
        ReflectionTestUtils.setField(authFilter, "rbac", rbac);
        var reads = new WorkflowDefinitionService(null, versions, dependencies, null, null, null, null, null, null, null);
        var access = new WorkflowCaseAccess(tasks, history, rbac, cases, mock(com.uobkh.workflowplatform.executionhistory.ExecutionAuditService.class));
        controller = new CaseWorkflowVersionController(access, reads);
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new RequestContextFilter(), authFilter, new WorkflowCaseAccessFilter(rbac, access, tasks, history))
                .build();
    }

    @Test
    void visibleCaseReturnsExactRootAndNestedPublishedVersionsFromRootOrChild() throws Exception {
        var root = published(ROOT, 2, "pinned-root-deployment", new Pin(CHILD, 3));
        published(CHILD, 3, "child-deployment", new Pin(GRANDCHILD, 1));
        var nested = published(GRANDCHILD, 1, "grandchild-deployment");

        mvc.perform(get(uri("case-root", ROOT, 2)).header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bpmnXml").value(root.getBpmnXml()));
        mvc.perform(get(uri("case-child", GRANDCHILD, 1)).header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isOk())
                .andExpect(content().json(new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(Map.of("bpmnXml", nested.getBpmnXml())),
                        org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void unreachableVersionsAndPinnedDraftsAreHiddenEvenWithACycle() throws Exception {
        published(ROOT, 2, "pinned-root-deployment", new Pin(CHILD, 3), new Pin(DRAFT, 1));
        published(CHILD, 3, "child-deployment", new Pin(ROOT, 2));
        published(CHILD, 4, "later-child-deployment");
        var draft = new WorkflowVersionEntity(UUID.randomUUID(), DRAFT, 1, bpmn(""), "author", Instant.EPOCH);
        when(versions.findByWorkflowDefinitionIdAndVersion(DRAFT, 1)).thenReturn(Optional.of(draft));

        for (URI path : List.of(uri("case-root", CHILD, 4), uri("case-root", DRAFT, 1), uri("case-root", UNRELATED, 1))) {
            mvc.perform(get(path).header("Authorization", "Bearer " + VIEWER))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("WORKFLOW_VERSION_NOT_FOUND"))
                    .andExpect(jsonPath("$.bpmnXml").doesNotExist());
        }
        verify(versions, never()).findByWorkflowDefinitionIdAndVersion(CHILD, 4);
        verify(versions, never()).findByWorkflowDefinitionIdAndVersion(UNRELATED, 1);
    }

    @Test
    void traversalAllowsDepth64AndDoesNotLoadDeeperVersions() throws Exception {
        published(ROOT, 2, "pinned-root-deployment", new Pin(new UUID(0, 101), 1));
        for (int depth = 1; depth <= 65; depth++) {
            published(new UUID(0, 100 + depth), 1, "deployment-" + depth, new Pin(new UUID(0, 101 + depth), 1));
        }
        mvc.perform(get(uri("case-root", new UUID(0, 164), 1)).header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isOk());
        mvc.perform(get(uri("case-root", new UUID(0, 165), 1)).header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isNotFound());
        verify(versions, never()).findByWorkflowDefinitionIdAndVersion(new UUID(0, 165), 1);
    }

    @Test
    void callerHeadersAndProcessQueryParameterCannotGrantCaseVisibility() throws Exception {
        for (String processPath : List.of("case-root", "%63ase-root;view=case")) {
            mvc.perform(get(uri(processPath, CHILD, 3)).queryParam("processInstanceId", "test-root")
                            .header("Authorization", "Bearer " + OUTSIDER)
                            .header("X-Actor", VIEWER).header("X-User-Roles", "superadmin,workflow-editor"))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROCESS_NOT_FOUND"))
                    .andExpect(jsonPath("$.traceId").doesNotExist());
        }
        mvc.perform(get(uri("case-root", CHILD, 3)).header("X-Actor", VIEWER))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(versions);
    }

    @Test
    void encodedProcessAndMatrixParametersStillWorkForCaseViewer() throws Exception {
        published(ROOT, 2, "pinned-root-deployment", new Pin(CHILD, 3));
        var child = published(CHILD, 3, "child-deployment");
        mvc.perform(get(URI.create(uri("%63ase-root;view=case", CHILD, 3) + ";view=case"))
                        .header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bpmnXml").value(child.getBpmnXml()));
    }

    @Test
    void handlerIndependentlyChecksBoundProcessAndRejectsNonCaseExecutions() throws Exception {
        var handlerOnly = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
        handlerOnly.perform(get(uri("case-root", CHILD, 3)).requestAttr(IDENTITY, new DelegationEntraTokens.Identity(OUTSIDER, "")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROCESS_NOT_FOUND"));
        mvc.perform(get(uri("test-root", CHILD, 3)).header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROCESS_NOT_FOUND"));
        verifyNoInteractions(versions);
    }

    @Test
    void rbacAndCaseApiOutagesSurfaceAsServiceUnavailableBeforeTraversal() throws Exception {
        when(rbac.context(VIEWER)).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "RBAC_UNAVAILABLE", "Unavailable"));
        mvc.perform(get(uri("case-root", CHILD, 3)).header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("RBAC_UNAVAILABLE"));

        doReturn(new WorkbenchRbac.Context(VIEWER, List.of(), List.of())).when(rbac).context(VIEWER);
        when(cases.owner("42", "CASE-42", VIEWER, "case-root")).thenThrow(new ResourceAccessException("Unavailable"));
        mvc.perform(get(uri("%63ase-root;view=case", CHILD, 3)).header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("CASE_ACCESS_UNAVAILABLE"));
        verifyNoInteractions(versions, dependencies);
    }

    @Test
    void missingExecutionOrCaseStillReturnsNotFound() throws Exception {
        when(cases.owner("42", "CASE-42", VIEWER, "case-root")).thenThrow(new HttpClientErrorException(HttpStatus.NOT_FOUND));
        for (String process : List.of("missing", "case-root")) {
            mvc.perform(get(uri(process, CHILD, 3)).header("Authorization", "Bearer " + VIEWER))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROCESS_NOT_FOUND"));
        }
        verifyNoInteractions(versions, dependencies);
    }

    @Test
    void serviceJwtModeRequiresAValidWorkbenchSession() throws Exception {
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        ReflectionTestUtils.setField(authFilter, "serviceJwt", jwt);
        when(rbac.caseSession(VIEWER, "expired")).thenReturn(new WorkbenchRbac.CaseSession("expired", false, 0));
        var path = uri("case-root", ROOT, 2);
        mvc.perform(get(path).header("Authorization", "Bearer " + VIEWER))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("WORKFLOW_SESSION_REQUIRED"));
        mvc.perform(get(path).header("Authorization", "Bearer " + VIEWER).header("X-Session-Id", "expired"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("WORKFLOW_SESSION_REQUIRED"));
        verifyNoInteractions(versions);

        when(rbac.caseSession(VIEWER, "active")).thenReturn(new WorkbenchRbac.CaseSession("active", true, 999));
        published(ROOT, 2, "pinned-root-deployment");
        mvc.perform(get(path).header("Authorization", "Bearer " + VIEWER).header("X-Session-Id", "active"))
                .andExpect(status().isOk());
    }

    @Test
    void malformedVersionParamsDoNotStartTraversal() throws Exception {
        for (String suffix : List.of("0-0-0-0-2/3", CHILD + "/0", CHILD + "/-3", CHILD + "/2147483648")) {
            mvc.perform(get("/api/v1/process-instances/case-root/workflow-versions/" + suffix)
                            .header("Authorization", "Bearer " + VIEWER))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(versions, dependencies);
    }

    private void process(String id, String parent, String origin, String referenceId, String deployment) {
        var process = mock(HistoricProcessInstance.class);
        processFixtures.put(id, process);
        when(process.getId()).thenReturn(id);
        when(process.getSuperProcessInstanceId()).thenReturn(parent);
        when(process.getReferenceType()).thenReturn(origin);
        when(process.getReferenceId()).thenReturn(referenceId);
        when(process.getProcessDefinitionId()).thenReturn(deployment);
        when(process.getBusinessKey()).thenReturn("CASE-42");
    }

    private record Pin(UUID id, int version) { }

    private WorkflowVersionEntity published(UUID id, int version, String deployment, Pin... pins) {
        var calls = new StringBuilder();
        var edges = new java.util.ArrayList<WorkflowDependencyEntity>();
        for (var pin : pins) {
            String activity = "call-" + edges.size();
            calls.append("<bpmn:callActivity id=\"%s\" app:reusableWorkflowId=\"%s\" app:reusableWorkflowVersion=\"%d\"/>"
                    .formatted(activity, pin.id(), pin.version()));
            edges.add(new WorkflowDependencyEntity(UUID.randomUUID(), id, version, activity, pin.id(), pin.version(), Instant.EPOCH));
        }
        var item = new WorkflowVersionEntity(UUID.randomUUID(), id, version, bpmn(calls.toString()), "author", Instant.EPOCH);
        item.publish("deployment", deployment, "publisher", Instant.EPOCH);
        when(versions.findByWorkflowDefinitionIdAndVersion(id, version)).thenReturn(Optional.of(item));
        when(versions.findByFlowableProcessDefinitionId(deployment)).thenReturn(Optional.of(item));
        when(dependencies.findAllByParentWorkflowDefinitionIdAndParentWorkflowVersion(id, version)).thenReturn(edges);
        return item;
    }

    private static URI uri(String process, UUID definition, int version) {
        return URI.create("/api/v1/process-instances/" + process + "/workflow-versions/" + definition + "/" + version);
    }

    private static String bpmn(String calls) {
        return """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:app="https://uobkh.example/workflow-platform/bpmn">
                    <bpmn:process id="test">%s</bpmn:process>
                </bpmn:definitions>
                """.formatted(calls);
    }

}
