package com.uobkh.caseapi.casehandling;

import com.uobkh.caseapi.access.*;
import com.uobkh.caseapi.common.*;
import com.uobkh.caseapi.workflow.*;
import java.net.URI;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CaseControllerVisibilityTest {
    @Test void idHandlersMustExplicitlyCheckVisibility() {
        var handlers = Arrays.stream(CaseController.class.getDeclaredMethods())
                .filter(method -> {
                    var mapping = org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(
                            method, org.springframework.web.bind.annotation.RequestMapping.class);
                    return mapping != null && Arrays.stream(mapping.path()).anyMatch(path -> path.contains("{id}"));
                }).map(java.lang.reflect.Method::getName).collect(java.util.stream.Collectors.toSet());
        assertThat(handlers).withFailMessage("Any new /api/v1/cases/{id} endpoint must enforce read or command visibility and be added to CaseControllerVisibilityTest")
                .containsExactlyInAnyOrder("get", "retry", "synchronizeWorkflow");
    }

    @Test void normalizedCasePrefixesCannotSkipIdentityVerification() throws Exception {
        var rbac = mock(WorkbenchRbac.class);
        when(rbac.identity(any())).thenThrow(new ApiException(HttpStatus.FORBIDDEN,"WORKBENCH_ACCESS_DENIED","Workbench access is not permitted"));
        var service = mock(CaseService.class);
        var configuration = mock(com.uobkh.caseapi.configuration.ConfigurationService.class);
        var workflows = mock(WorkflowServiceClient.class);
        var mvc = MockMvcBuilders.standaloneSetup(new CaseController(service,mock(CaseRecoveryAuthorization.class)),
                new com.uobkh.caseapi.configuration.ConfigurationController(configuration,workflows,
                        mock(com.uobkh.caseapi.configuration.ConfigurationAuthoringAccess.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new CaseAccessFilter(new CaseAccess(rbac,workflows))).build();
        for (String path : List.of("/api/v1/case%73", "/api/v1/%63ases/5", "//api/v1/cases/5",
                "/api/v1/cases;x=1/5", "/api/v1/cases;x=1")) {
            for (boolean forgedBearer : List.of(false,true)) {
                var uri = URI.create("http://localhost"+path);
                var request = path.endsWith("/5") ? get(uri) : post(uri).contentType("application/json")
                        .content("{\"requestTypeCode\":\"FIXTURE\",\"payload\":{}}");
                request.header("X-Actor","forged-owner").header("X-User-Roles","superadmin");
                if (forgedBearer) request.header("Authorization","Bearer invalid");
                var result = mvc.perform(request).andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code").value("WORKBENCH_ACCESS_DENIED")).andReturn();
                assertThat(result.getRequest().getRequestURI()).isEqualTo(path);
            }
        }
        verifyNoInteractions(service);
        mvc.perform(get(URI.create("http://localhost/api/v1/request-types")))
                .andExpect(status().isOk());
        verify(configuration).list();
        verify(rbac,times(5)).identity(null);
        verify(rbac,times(5)).identity("Bearer invalid");
        verifyNoMoreInteractions(rbac);
    }

    @Test void checksBoundIdBeforeReadsAndMutationsForEveryPathSpelling() throws Exception {
        var rbac = mock(WorkbenchRbac.class);
        when(rbac.identity("Bearer outsider")).thenReturn(new WorkbenchRbac.Context("outsider",List.of(),List.of()));
        when(rbac.identity("Bearer owner")).thenReturn(new WorkbenchRbac.Context("owner",List.of(),List.of()));
        var workflows = mock(WorkflowServiceClient.class);
        when(workflows.actionRoots(anyString())).thenReturn(Set.of());
        var access = new CaseAccess(rbac, workflows);
        var service = mock(CaseService.class);
        var item = mock(CaseDtos.CaseResponse.class);
        when(item.id()).thenReturn(5L);
        when(service.getVisible(5)).thenAnswer(invocation -> {
            if (!access.scope().actor().equals("owner"))
                throw new ApiException(HttpStatus.NOT_FOUND,"CASE_NOT_FOUND","Case not found");
            return item;
        });
        var denied = new ApiException(HttpStatus.NOT_FOUND,"CASE_NOT_FOUND","Case not found");
        doThrow(denied).when(service).requireCommandVisibility(5);
        when(service.synchronizeVisibleWorkflow(5,"outsider")).thenThrow(denied);
        var recovery = mock(CaseRecoveryAuthorization.class);
        var mvc = MockMvcBuilders.standaloneSetup(new CaseController(service,recovery))
                .setControllerAdvice(new GlobalExceptionHandler()).addFilters(new CaseAccessFilter(access)).build();
        for (String id : List.of("5","05","5;x=1","%35","0x5","+5")) {
            mvc.perform(get(URI.create("/api/v1/cases/"+id)).header("Authorization","Bearer outsider")
                    .header("X-Actor","owner").header("X-User-Roles","superadmin"))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CASE_NOT_FOUND"));
        }
        for (String action : List.of("sync","retry")) {
            mvc.perform(post(URI.create("/api/v1/cases/05/workflow/"+action)).header("Authorization","Bearer outsider"))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CASE_NOT_FOUND"));
        }
        mvc.perform(patch(URI.create("/api/v1/cases/05/workflow-status")).header("Authorization","Bearer outsider")
                .contentType("application/json").content("{\"businessStatus\":\"COMPLETED\",\"workflowStatus\":\"COMPLETED\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch(URI.create("/api/v1/cases/5/workflow-status")).header("Authorization","Bearer owner")
                .contentType("application/json").content("{\"businessStatus\":\"APPROVED\",\"workflowStatus\":\"COMPLETED\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get(URI.create("/api/v1/cases/5")).header("Authorization","Bearer owner"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(5));
        mvc.perform(get("/api/v1/cases/missing/extra").header("Authorization","Bearer outsider"))
                .andExpect(status().isNotFound());
        verify(service,times(7)).getVisible(5);
        verify(service,times(1)).requireCommandVisibility(5);
        verify(service).synchronizeVisibleWorkflow(5,"outsider");
        verifyNoMoreInteractions(service);
        verifyNoInteractions(recovery);
    }
}
