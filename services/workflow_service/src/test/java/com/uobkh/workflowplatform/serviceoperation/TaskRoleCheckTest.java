package com.uobkh.workflowplatform.serviceoperation;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.common.PlatformBpmn;
import com.uobkh.workflowplatform.common.api.ApiException;
import java.util.List;
import org.flowable.bpmn.model.ExtensionAttribute;
import org.flowable.bpmn.model.UserTask;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskRoleCheckTest {
    private final WorkbenchRbac rbac = mock(WorkbenchRbac.class);
    private final TaskRoleCheck check = new TaskRoleCheck(rbac);

    @Test void untickedTaskIsNotChecked() {
        check.require(new UserTask(), "actor");
        verifyNoInteractions(rbac);
    }

    @Test void missingRoleIsRequired() {
        available();
        when(rbac.context("actor")).thenReturn(new WorkbenchRbac.Context("actor", List.of(), List.of()));
        refuses("pif_ops", "TASK_ROLE_REQUIRED");
    }

    @Test void inactiveOrUntickedRoleIsUnavailable() {
        refuses("pif_ops", "TASK_ROLE_UNAVAILABLE");
    }

    @Test void blankRoleIsUnavailable() {
        refuses("", "TASK_ROLE_UNAVAILABLE");
        verifyNoInteractions(rbac);
    }

    @Test void portalActorOnRoleCheckedTaskGetsRoleRequired() {
        available();
        when(rbac.context("actor")).thenThrow(new ApiException(HttpStatus.FORBIDDEN, "RBAC_UNKNOWN", "Unknown actor"));
        refuses("pif_ops", "TASK_ROLE_REQUIRED");
    }

    private void available() {
        when(rbac.taskRoles()).thenReturn(List.of(new WorkbenchRbac.TaskRole("pif_ops", "PIF Ops")));
    }

    private void refuses(String role, String code) {
        var task = new UserTask();
        attribute(task, "checkRequiredRole", "true");
        attribute(task, "requiredRole", role);
        assertThatThrownBy(() -> check.require(task, "actor")).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(error.getCode()).isEqualTo(code);
        });
    }

    private static void attribute(UserTask task, String name, String value) {
        var attribute = new ExtensionAttribute(name, value);
        attribute.setNamespace(PlatformBpmn.APP_NS);
        task.addAttribute(attribute);
    }
}
