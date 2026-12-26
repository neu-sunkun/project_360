package com.uobkh.workflowplatform.internalactivity;

import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.common.api.GlobalExceptionHandler;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UPDATE_CASE_STATUS goes to Case API's service route as Workflow Service, never as a user. */
class CaseStatusClientTest {
    static final String BASE = "https://case-api.invalid";
    @TempDir Path directory;

    record Client(CaseStatusClient client, MockRestServiceServer server) { }

    static Client client() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        return new Client(new CaseStatusClient(BASE, builder.build()), server);
    }

    @Test
    void jwtModeSendsAMintedStatusTokenToTheServiceRouteWithTheProcessBinding() {
        var fixture = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.authorization("case-api", "case.status.service")).thenReturn("Bearer status-token");
        ReflectionTestUtils.setField(fixture.client(), "serviceJwt", jwt);
        fixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/41/workflow-status"))
                .andExpect(method(HttpMethod.PATCH))
                .andExpect(header(ServiceJwt.HEADER, "Bearer status-token"))
                .andExpect(headerDoesNotExist("X-Actor"))
                .andExpect(headerDoesNotExist("Authorization"))
                .andExpect(jsonPath("$.businessStatus").value("RETURNED"))
                .andExpect(jsonPath("$.workflowStatus").value("RUNNING"))
                .andExpect(jsonPath("$.workflowInstanceId").value("proc-1"))
                .andExpect(jsonPath("$.businessKey").value("PIF-2026-000041"))
                .andRespond(withSuccess());
        fixture.client().update(41, "RETURNED", "Returned to TR", "proc-1", "PIF-2026-000041");
        fixture.server().verify();
        verify(jwt).validatePeerTarget(java.net.URI.create(BASE));
    }

    @Test
    void sharedKeyModeUsesTheCaseServiceKeyAndRefusalsSurface() throws Exception {
        var fixture = client();
        Path key = directory.resolve("case.key");
        Files.writeString(key, "k".repeat(40));
        ReflectionTestUtils.setField(fixture.client(), "caseKeyFile", key.toString());
        fixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/7/workflow-status"))
                .andExpect(header("X-Case-Service-Key", "k".repeat(40)))
                .andExpect(jsonPath("$.workflowStatus").value("COMPLETED"))
                .andRespond(withSuccess());
        fixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/7/workflow-status"))
                .andRespond(withStatus(HttpStatus.CONFLICT));
        fixture.client().update(7, "COMPLETED", null, "proc-7", "CA-7");
        // A refused transition fails the step, so it shows as an incident instead of being skipped.
        assertThatThrownBy(() -> fixture.client().update(7, "IN_PROGRESS", null, "proc-7", "CA-7"))
                .isInstanceOf(HttpClientErrorException.Conflict.class);
        fixture.server().verify();
    }

    @Test
    void failsClosedWithoutServiceCredentialAndNeverFallsBackToLegacyRoute() throws Exception {
        Path missing = directory.resolve("missing.key");
        Path blank = directory.resolve("blank.key");
        Files.writeString(blank, "   \n");
        Path tooShort = directory.resolve("short.key");
        Files.writeString(tooShort, "short-secret-value");

        for (String path : java.util.List.of("", missing.toString(), blank.toString(), tooShort.toString())) {
            var unconfigured = client();
            ReflectionTestUtils.setField(unconfigured.client(), "caseKeyFile", path);
            assertThatThrownBy(() -> unconfigured.client().update(7, "PROCESSING", null, "proc-7", "CA-7"))
                    .isNotInstanceOf(ApiException.class)
                    .isInstanceOfSatisfying(CaseStatusClient.CaseStatusUnavailableException.class, failure -> {
                        assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                        assertThat(failure.getCode()).isEqualTo("CASE_STATUS_CREDENTIAL_UNAVAILABLE");
                        assertThat(failure.getMessage()).isEqualTo("Case service trust unavailable for UPDATE_CASE_STATUS")
                                .doesNotContain("short-secret-value")
                                .doesNotContain(missing.toString());
                    });
            unconfigured.server().verify();
        }
    }

    @Test
    void validateTransportFailsFastAtStartupWithoutValidCredential() throws Exception {
        Path missing = directory.resolve("startup-missing.key");
        Path shortKey = directory.resolve("startup-short.key");
        Files.writeString(shortKey, "short-key");
        Path validKey = directory.resolve("startup-valid.key");
        Files.writeString(validKey, "k".repeat(40));

        var fixture = client();
        for (String bad : java.util.List.of("", missing.toString(), shortKey.toString())) {
            ReflectionTestUtils.setField(fixture.client(), "caseKeyFile", bad);
            assertThatThrownBy(() -> fixture.client().validateTransport())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("execution-recovery.case-key-file");
        }
        ReflectionTestUtils.setField(fixture.client(), "caseKeyFile", validKey.toString());
        fixture.client().validateTransport();

        ReflectionTestUtils.setField(fixture.client(), "caseKeyFile", "");
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        ReflectionTestUtils.setField(fixture.client(), "serviceJwt", jwt);
        fixture.client().validateTransport();
        verify(jwt).validatePeerTarget(java.net.URI.create(BASE));
    }

    @Test
    void jwtCredentialFailureThrows503UnavailableExceptionWithoutCallingCaseApi() {
        var exchangeFailure = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.authorization("case-api", "case.status.service"))
                .thenThrow(new IllegalStateException("Service token exchange unavailable"));
        ReflectionTestUtils.setField(exchangeFailure.client(), "serviceJwt", jwt);
        assertThatThrownBy(() -> exchangeFailure.client().update(7, "PROCESSING", null, "proc-7", "CA-7"))
                .isNotInstanceOf(ApiException.class)
                .isInstanceOfSatisfying(CaseStatusClient.CaseStatusUnavailableException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("CASE_STATUS_CREDENTIAL_UNAVAILABLE");
                });
        exchangeFailure.server().verify();

        var transportFailure = client();
        var badTargetJwt = mock(ServiceJwt.class);
        when(badTargetJwt.enabled()).thenReturn(true);
        doThrow(new IllegalStateException("Service authentication requires an allowed service transport"))
                .when(badTargetJwt).validatePeerTarget(any());
        ReflectionTestUtils.setField(transportFailure.client(), "serviceJwt", badTargetJwt);
        assertThatThrownBy(() -> transportFailure.client().update(7, "PROCESSING", null, "proc-7", "CA-7"))
                .isNotInstanceOf(ApiException.class)
                .isInstanceOfSatisfying(CaseStatusClient.CaseStatusUnavailableException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("CASE_STATUS_CREDENTIAL_UNAVAILABLE");
                });
        transportFailure.server().verify();
    }

    @Test
    void upstreamDeliveryAndAuthRejectionMapProperlyWhileBusiness4xxStaysUnchanged() throws Exception {
        var fixture = client();
        Path key = directory.resolve("upstream.key");
        Files.writeString(key, "k".repeat(40));
        ReflectionTestUtils.setField(fixture.client(), "caseKeyFile", key.toString());

        fixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/7/workflow-status"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        fixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/7/workflow-status"))
                .andRespond(request -> { throw new ResourceAccessException("Connection refused", new IOException("refused")); });
        fixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/7/workflow-status"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        fixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/7/workflow-status"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));
        fixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/7/workflow-status"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> fixture.client().update(7, "PROCESSING", null, "proc-7", "CA-7"))
                .isNotInstanceOf(ApiException.class)
                .isInstanceOfSatisfying(CaseStatusClient.CaseStatusUnavailableException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.getCode()).isEqualTo("CASE_STATUS_UPDATE_UNAVAILABLE");
                });
        assertThatThrownBy(() -> fixture.client().update(7, "PROCESSING", null, "proc-7", "CA-7"))
                .isNotInstanceOf(ApiException.class)
                .isInstanceOfSatisfying(CaseStatusClient.CaseStatusUnavailableException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.getCode()).isEqualTo("CASE_STATUS_UPDATE_UNAVAILABLE");
                });
        assertThatThrownBy(() -> fixture.client().update(7, "PROCESSING", null, "proc-7", "CA-7"))
                .isNotInstanceOf(ApiException.class)
                .isInstanceOfSatisfying(CaseStatusClient.CaseStatusUnavailableException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("CASE_STATUS_CREDENTIAL_UNAVAILABLE");
                });
        assertThatThrownBy(() -> fixture.client().update(7, "PROCESSING", null, "proc-7", "CA-7"))
                .isNotInstanceOf(ApiException.class)
                .isInstanceOfSatisfying(CaseStatusClient.CaseStatusUnavailableException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("CASE_STATUS_CREDENTIAL_UNAVAILABLE");
                });
        assertThatThrownBy(() -> fixture.client().update(7, "PROCESSING", null, "proc-7", "CA-7"))
                .isInstanceOf(HttpClientErrorException.NotFound.class);
        fixture.server().verify();
    }

    @Test
    void taskCompletionRollsBackEngineStateAndReturns503WhenUpdateCaseStatusFails() throws Exception {
        var failingStatusClient = client();
        ReflectionTestUtils.setField(failingStatusClient.client(), "caseKeyFile", "");
        var delegate = new InternalActivityDelegate(failingStatusClient.client(),
                mock(com.uobkh.workflowplatform.notification.NotificationOutboxService.class));
        var config = org.flowable.engine.ProcessEngineConfiguration.createStandaloneInMemProcessEngineConfiguration()
                .setJdbcUrl("jdbc:h2:mem:case_status_rollback;DB_CLOSE_DELAY=-1")
                .setDatabaseSchemaUpdate("true")
                .setAsyncExecutorActivate(false);
        config.setBeans(java.util.Map.of("internalActivityDelegate", delegate));
        var engine = config.buildProcessEngine();
        try {
            String key = "statusRollback" + java.util.UUID.randomUUID().toString().replace("-", "");
            String xml = """
                    <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                      xmlns:flowable="http://flowable.org/bpmn"
                      xmlns:app="https://uobkh.example/workflow-platform/bpmn" targetNamespace="rollback-test">
                      <process id="%s" isExecutable="true">
                        <startEvent id="start"/>
                        <userTask id="review" name="Review" flowable:assignee="approver"/>
                        <serviceTask id="statusStep" name="Set approved"
                          flowable:delegateExpression="${internalActivityDelegate}"
                          app:activityType="INTERNAL" app:action="UPDATE_CASE_STATUS" app:caseStatus="APPROVED"/>
                        <endEvent id="end"/>
                        <sequenceFlow id="f1" sourceRef="start" targetRef="review"/>
                        <sequenceFlow id="f2" sourceRef="review" targetRef="statusStep"/>
                        <sequenceFlow id="f3" sourceRef="statusStep" targetRef="end"/>
                      </process>
                    </definitions>
                    """.formatted(key);
            engine.getRepositoryService().createDeployment().addString(key + ".bpmn20.xml", xml).deploy();
            var process = engine.getRuntimeService().createProcessInstanceBuilder()
                    .processDefinitionKey(key).businessKey("CA-7").variable("caseId", 7L)
                    .referenceType("CASE").referenceId("7").start();
            var task = engine.getTaskService().createTaskQuery().processInstanceId(process.getId()).singleResult();
            assertThat(task).isNotNull();

            var cases = mock(com.uobkh.workflowplatform.access.WorkflowCaseAccess.class);
            var actionAccess = mock(com.uobkh.workflowplatform.workflowtask.application.TaskActionAccess.class);
            var delegation = mock(com.uobkh.workflowplatform.delegation.DelegationService.class);
            var voting = mock(com.uobkh.workflowplatform.groupvoting.GroupVotingService.class);
            var caseOrigin = mock(com.uobkh.workflowplatform.serviceoperation.CaseOrigin.class);
            when(caseOrigin.of(process.getId())).thenReturn(
                    new com.uobkh.workflowplatform.serviceoperation.CaseOrigin.Origin(null, null));
            var taskService = new com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService(
                    engine.getTaskService(), engine.getHistoryService(),
                    mock(com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver.class),
                    mock(com.uobkh.workflowplatform.executionhistory.ExecutionAuditService.class),
                    mock(com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService.class),
                    engine.getRepositoryService(),
                    mock(com.uobkh.workflowplatform.directory.UserDirectory.class),
                    delegation, voting, actionAccess, engine.getManagementService(), caseOrigin);
            ReflectionTestUtils.setField(taskService, "caseInteractions",
                    mock(com.uobkh.workflowplatform.caseinteraction.CaseInteractionOutbox.class));
            var mvc = MockMvcBuilders.standaloneSetup(
                            new com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController(taskService))
                    .setControllerAdvice(new GlobalExceptionHandler()).build();

            mvc.perform(post("/api/v1/tasks/" + task.getId() + "/complete")
                            .header("X-Actor", "approver")
                            .contentType("application/json")
                            .content("{\"variables\":{\"approved\":true}}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                            .value("CASE_STATUS_CREDENTIAL_UNAVAILABLE"));

            // Flowable command context must abort and roll back: task remains open and process remains active.
            assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult()).isNotNull();
            assertThat(engine.getRuntimeService().createProcessInstanceQuery().processInstanceId(process.getId()).count())
                    .isEqualTo(1L);
            failingStatusClient.server().verify();
        } finally {
            engine.close();
        }
    }

    @RestController
    static class SyncStepProbeController {
        private final CaseStatusClient statusClient;
        SyncStepProbeController(CaseStatusClient statusClient) { this.statusClient = statusClient; }
        @PostMapping("/probe/status")
        void run() {
            try {
                statusClient.update(7, "PROCESSING", null, "proc-7", "CA-7");
            } catch (RuntimeException failure) {
                throw new RuntimeException("Flowable delegate wrapper", failure);
            }
        }
    }

    @Test
    void httpBoundaryMapsWrappedCaseStatusFailuresTo503And502InsteadOf500() throws Exception {
        var credFixture = client();
        ReflectionTestUtils.setField(credFixture.client(), "caseKeyFile", "");
        var credMvc = MockMvcBuilders.standaloneSetup(new SyncStepProbeController(credFixture.client()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        credMvc.perform(post("/probe/status"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("CASE_STATUS_CREDENTIAL_UNAVAILABLE"));

        var upstreamFixture = client();
        Path key = directory.resolve("probe.key");
        Files.writeString(key, "k".repeat(40));
        ReflectionTestUtils.setField(upstreamFixture.client(), "caseKeyFile", key.toString());
        upstreamFixture.server().expect(requestTo(BASE + "/api/v1/internal/cases/7/workflow-status"))
                .andRespond(withServerError());
        var upstreamMvc = MockMvcBuilders.standaloneSetup(new SyncStepProbeController(upstreamFixture.client()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        upstreamMvc.perform(post("/probe/status"))
                .andExpect(status().isBadGateway())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("CASE_STATUS_UPDATE_UNAVAILABLE"));
        upstreamFixture.server().verify();
    }
}
