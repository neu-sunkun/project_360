package com.uobkh.caseapi.access;

import com.uobkh.caseapi.casehandling.CaseDtos;
import com.uobkh.caseapi.casehandling.CaseService;
import com.uobkh.caseapi.common.GlobalExceptionHandler;
import com.uobkh.caseapi.workflow.CaseRecoveryAuthorization;
import java.nio.file.*;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Routing, trust-before-validation and generic external case mapping. */
class InternalCaseControllerTest {
    static final String PIF_KEY = "p".repeat(40), CASE_KEY = "c".repeat(40);
    static final String ORDER = "8c1f0a8e-7b51-4d6f-9a0c-2f43f1a0c001";
    @TempDir Path directory;
    CaseService cases; MockMvc mvc;

    @BeforeEach void setup() throws Exception {
        Path pif = directory.resolve("pif.key"); Files.writeString(pif, PIF_KEY);
        Path key = directory.resolve("case.key"); Files.writeString(key, CASE_KEY);
        var trust = new InternalServiceTrust(mock(ServiceJwt.class), "pif-service=PIF_ORDER", pif.toString(),
                "workflow-service", key.toString());
        var validator = new LocalValidatorFactoryBean(); validator.afterPropertiesSet();
        cases = mock(CaseService.class);
        mvc = MockMvcBuilders.standaloneSetup(new InternalCaseController(cases, mock(CaseRecoveryAuthorization.class), trust, validator))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void externalOriginRequiresTheWorkflowCredential() throws Exception {
        var recovery = new CaseRecoveryAuthorization("", directory.resolve("case.key").toString());
        var api = MockMvcBuilders.standaloneSetup(new InternalCaseController(cases, recovery,
                mock(InternalServiceTrust.class), mock(jakarta.validation.Validator.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        api.perform(get("/api/v1/internal/cases/41/origin")).andExpect(status().isForbidden());
        verifyNoInteractions(cases);
        when(cases.externalOrigin(41L)).thenReturn(new CaseService.ExternalOrigin("pif-service", "PIF", ORDER, "PIF-41"));
        api.perform(get("/api/v1/internal/cases/41/origin").header("X-Case-Service-Key", CASE_KEY))
                .andExpect(status().isOk()).andExpect(jsonPath("$.source").value("pif-service"))
                .andExpect(jsonPath("$.reference").value(ORDER));
    }

    @Test void participantIntakeRefusesMissingWorkloadCredentialAndUserBearer() throws Exception {
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        var trust = new InternalServiceTrust(jwt,"","","workflow-service","");
        var controller = new InternalCaseController(cases,mock(CaseRecoveryAuthorization.class),trust,
                mock(jakarta.validation.Validator.class));
        var participants = mock(CaseParticipants.class);
        org.springframework.test.util.ReflectionTestUtils.setField(controller,"participants",participants);
        var internal = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new CaseAccessFilter(mock(CaseAccess.class))).build();
        when(jwt.verify(isNull(),eq("case-api"),eq("case.status.service"),eq("workflow-service")))
                .thenThrow(new IllegalArgumentException());
        for (boolean userBearer : new boolean[]{false,true}) {
            var request = post("/api/v1/internal/cases/41/participants").contentType(MediaType.APPLICATION_JSON).content("{}");
            if (userBearer) request.header("Authorization","Bearer user-token");
            internal.perform(request).andExpect(status().isForbidden());
        }
        for(String header : java.util.List.of("X-Gateway-Service","X-Actor","Authorization")) {
            internal.perform(post("/api/v1/internal/cases/41/participants")
                    .header(header,"fixture").header(ServiceJwt.HEADER,"Bearer workload-token")
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        }
        when(jwt.verify("Bearer missing-workload","case-api","case.status.service","workflow-service"))
                .thenReturn(new com.nimbusds.jwt.JWTClaimsSet.Builder().subject("workflow-service").build());
        internal.perform(post("/api/v1/internal/cases/41/participants").header(ServiceJwt.HEADER,"Bearer missing-workload")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        when(jwt.verify("Bearer workload-token","case-api","case.status.service","workflow-service"))
                .thenReturn(new com.nimbusds.jwt.JWTClaimsSet.Builder().subject("workflow-service")
                        .claim("workload","system:serviceaccount:fixture:workflow-service").build());
        internal.perform(post("/api/v1/internal/cases/41/participants").header(ServiceJwt.HEADER,"Bearer workload-token")
                .contentType(MediaType.APPLICATION_JSON).content("{\"taskId\":\"task-1\",\"sequence\":1,\"participants\":[]}"))
                .andExpect(status().isNoContent());
        verify(jwt).verify("Bearer workload-token","case-api","case.status.service","workflow-service");
        verify(participants).apply(eq(41L),any());
        verifyNoMoreInteractions(participants);
    }

    static CaseDtos.CaseResponse item(String processId, String error) {
        Instant now = Instant.parse("2026-11-10T00:00:00Z");
        return new CaseDtos.CaseResponse(41, "PIF-2026-000041", 3, "PIF_ORDER", "PIF order", 1, 1, "IN_PROGRESS", null,
                Map.of(), new CaseDtos.WorkflowAssociationResponse("pifOrder", 1, processId, processId == null ? "PENDING_START" : "RUNNING", error, now),
                "service:pif-service", now, now);
    }

    @Test void ownerLookupReturnsTheCaseRequestTypeAndVerifiedBinding() throws Exception {
        var recovery=mock(CaseRecoveryAuthorization.class);
        var controller=new InternalCaseController(cases,recovery,mock(InternalServiceTrust.class),
                mock(jakarta.validation.Validator.class));
        var participants=mock(CaseParticipants.class);
        org.springframework.test.util.ReflectionTestUtils.setField(controller,"participants",participants);
        when(cases.get(41)).thenReturn(item("proc-1",null));
        when(participants.bound(41,"proc-1")).thenReturn(true);
        var internal=MockMvcBuilders.standaloneSetup(controller).build();
        internal.perform(get("/api/v1/internal/cases/41").param("process","proc-1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestTypeCode").value("PIF_ORDER"))
                .andExpect(jsonPath("$.boundWorkflow").value(true)).andExpect(jsonPath("$.currentWorkflow").value(true));
        verify(recovery).requireCaseService(null);
    }

    String intake() {
        return """
                {"requestTypeCode":"PIF_ORDER","externalReference":"%s","applicationName":" PIF ","payload":{"trCode":"T042"}}
                """.formatted(ORDER);
    }

    @Test void missingApplicationNameIsRefused() throws Exception {
        refuseIntake("", "{}", "INVALID_APPLICATION_NAME");
    }

    @Test void applicationNameWithMarkupIsRefused() throws Exception {
        for (String name : new String[] {"<b>PIF</b>", "x".repeat(41)}) {
            refuseIntake(",\"applicationName\":\"" + name + "\"", "{}", "INVALID_APPLICATION_NAME");
        }
    }

    @Test void payloadCannotSupplyCaseOrigin() throws Exception {
        for (String key : new String[] {"caseSource", "caseApplication", "__reusableOverrides", "approved"}) {
            refuseIntake(",\"applicationName\":\"PIF\"", "{\"" + key + "\":\"x\"}", "RESERVED_CASE_VARIABLE");
        }
    }

    private void refuseIntake(String application, String payload, String code) throws Exception {
        mvc.perform(post("/api/v1/internal/cases").header("X-Case-Service-Key", PIF_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestTypeCode\":\"PIF_ORDER\",\"externalReference\":\"" + ORDER + "\""
                        + application + ",\"payload\":" + payload + "}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
        verifyNoInteractions(cases);
    }

    @Test @SuppressWarnings("unchecked")
    void externalCommandOpensTheCaseIdempotently() throws Exception {
        when(cases.createForExternal(eq("pif-service"), eq(ORDER), eq("PIF"), any(), eq("service:pif-service")))
                .thenReturn(new CaseService.ExternalCase(item("proc-1", null), true))
                .thenReturn(new CaseService.ExternalCase(item("proc-1", null), false));
        mvc.perform(post("/api/v1/internal/cases").header("X-Case-Service-Key", PIF_KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(intake()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.caseId").value(41))
                .andExpect(jsonPath("$.caseNumber").value("PIF-2026-000041"))
                .andExpect(jsonPath("$.processInstanceId").value("proc-1"))
                .andExpect(jsonPath("$.startError").doesNotExist());
        // The same order again: the existing case, 200.
        mvc.perform(post("/api/v1/internal/cases").header("X-Case-Service-Key", PIF_KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(intake()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.caseId").value(41));
        var request = ArgumentCaptor.forClass(CaseDtos.CreateCaseRequest.class);
        verify(cases, times(2)).createForExternal(eq("pif-service"), eq(ORDER), eq("PIF"), request.capture(), eq("service:pif-service"));
        assertThat(request.getValue().requestTypeCode()).isEqualTo("PIF_ORDER");
        assertThat(request.getValue().payload()).containsEntry("trCode", "T042");
    }

    @Test
    void untrustedCallersAreRefusedBeforeTheBodyIsLookedAt() throws Exception {
        for (String key : new String[] { null, CASE_KEY, "wrong" }) {
            var call = post("/api/v1/internal/cases").contentType(MediaType.APPLICATION_JSON).content("{\"requestTypeCode\":\"PIF_ORDER\"}");
            if (key != null) call.header("X-Case-Service-Key", key);
            mvc.perform(call).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SERVICE_CREDENTIAL_REQUIRED"));
        }
        mvc.perform(post("/api/v1/internal/cases").header("X-Case-Service-Key", PIF_KEY)
                .contentType(MediaType.APPLICATION_JSON).content("{\"requestTypeCode\":\"PIF_ORDER\"}")).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/v1/internal/cases/41/workflow-status").header("X-Case-Service-Key", PIF_KEY)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        verifyNoInteractions(cases);
    }

    @Test
    // Which business statuses a workflow may set is the request type's lifecycle (CaseService, 409
    // CASE_STATUS_NOT_ALLOWED); this route only rejects a malformed report.
    void workflowStatusNeedsTheBoundProcessAndAKnownWorkflowStatus() throws Exception {
        when(cases.updateWorkflowStatusFromWorkflow(eq(41L), any(), eq("workflow-service"))).thenReturn(item("proc-1", null));
        mvc.perform(patch("/api/v1/internal/cases/41/workflow-status").header("X-Case-Service-Key", CASE_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"businessStatus\":\"RETURNED\",\"workflowStatus\":\"RUNNING\",\"workflowInstanceId\":\"proc-1\"}"))
                .andExpect(status().isOk());
        for (String body : new String[] {
                "{\"businessStatus\":\"RETURNED\",\"workflowStatus\":\"RUNNING\"}",
                "{\"businessStatus\":\"IN_PROGRESS\",\"workflowStatus\":\"PENDING_START\",\"workflowInstanceId\":\"proc-1\"}" }) {
            mvc.perform(patch("/api/v1/internal/cases/41/workflow-status").header("X-Case-Service-Key", CASE_KEY)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        verify(cases, times(1)).updateWorkflowStatusFromWorkflow(anyLong(), any(), anyString());
    }
}
