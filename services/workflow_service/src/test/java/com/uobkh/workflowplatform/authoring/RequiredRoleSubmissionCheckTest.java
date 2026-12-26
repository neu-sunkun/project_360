package com.uobkh.workflowplatform.authoring;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.access.WorkflowTaskRoleController;
import com.uobkh.workflowplatform.common.api.ApiException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RequiredRoleSubmissionCheckTest {
    private final WorkbenchRbac rbac = mock(WorkbenchRbac.class);
    private final RequiredRoleSubmissionCheck check = new RequiredRoleSubmissionCheck(rbac);

    @Test void untickedTasksPass() {
        check.validate(bpmn(""));
        verifyNoInteractions(rbac);
    }

    @Test void tickedWithoutRoleIsMissing() {
        assertThatThrownBy(() -> check.validate(bpmn("app:checkRequiredRole='true'")))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getCode()).isEqualTo("REQUIRED_ROLE_MISSING");
                    assertThat(error.getMessage()).contains("Review order");
                });
        verifyNoInteractions(rbac);
    }

    @Test void tickedWithUnlistedRoleIsUnavailable() {
        assertThatThrownBy(() -> check.validate(bpmn("app:checkRequiredRole='true' app:requiredRole='admin'")))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getCode()).isEqualTo("REQUIRED_ROLE_UNAVAILABLE"));
    }

    @Test void tickedWithListedRolePasses() {
        when(rbac.taskRoles()).thenReturn(List.of(new WorkbenchRbac.TaskRole("pif_ops", "PIF Ops")));
        check.validate(bpmn("app:checkRequiredRole='true' app:requiredRole='pif_ops'"));
    }

    @Test void taskRolesListsGatewayResult() throws Exception {
        when(rbac.taskRoles()).thenReturn(List.of(new WorkbenchRbac.TaskRole("pif_ops", "PIF Ops")));
        MockMvcBuilders.standaloneSetup(new WorkflowTaskRoleController(rbac)).build()
                .perform(get("/api/v1/workflow-task-roles")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("pif_ops")).andExpect(jsonPath("$[0].label").value("PIF Ops"));
    }

    private static String bpmn(String attributes) {
        return """
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:app="%s" targetNamespace="test">
                  <process id="main"><subProcess id="child">
                    <userTask id="review" name="Review order" %s/>
                  </subProcess></process>
                </definitions>
                """.formatted(com.uobkh.workflowplatform.common.PlatformBpmn.APP_NS, attributes);
    }
}
