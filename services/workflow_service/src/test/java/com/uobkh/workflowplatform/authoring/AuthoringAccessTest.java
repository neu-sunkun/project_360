package com.uobkh.workflowplatform.authoring;

import com.uobkh.workflowplatform.access.WorkbenchRbac;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthoringAccessTest {
    @Test void workflowAndDecisionRolesNeverGrantTheOtherAuthoringScope() {
        var rbac=mock(WorkbenchRbac.class);var tokens=mock(DelegationEntraTokens.class);var access=new AuthoringAccess(rbac,tokens);
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer user");request.addHeader("X-Session-Id","session");
        request.addHeader("X-User-Roles","workflow-editor,workflow-publisher,decision-editor,decision-publisher");
        when(tokens.verify("Bearer user")).thenReturn(new DelegationEntraTokens.Identity("actor","sup"));
        when(rbac.caseSession("actor","session")).thenReturn(new WorkbenchRbac.CaseSession("session",true,999));
        for(String role:List.of("workflow-editor","workflow-publisher","decision-editor","decision-publisher")) {
            when(rbac.context("actor")).thenReturn(new WorkbenchRbac.Context("actor",List.of(role),List.of()));
            var kind=role.startsWith("decision")?PersonalDraftService.Kind.DECISION:PersonalDraftService.Kind.WORKFLOW;
            var other=kind==PersonalDraftService.Kind.DECISION?PersonalDraftService.Kind.WORKFLOW:PersonalDraftService.Kind.DECISION;
            var actor=access.current(request,kind);
            assertThat(actor.kind()).isEqualTo(kind);assertThat(actor.editor()).isEqualTo(role.endsWith("editor"));assertThat(actor.publisher()).isEqualTo(role.endsWith("publisher"));
            assertThatThrownBy(()->access.current(request,other)).hasMessageContaining("Editor or Publisher");
            assertThatThrownBy(()->actor.requireAccess(other)).hasMessageContaining("Authoring permission");
        }
        when(rbac.context("actor")).thenReturn(new WorkbenchRbac.Context("actor",List.of("superadmin"),List.of()));
        assertThatThrownBy(()->access.current(request,PersonalDraftService.Kind.DECISION)).hasMessageContaining("Editor or Publisher");
    }
    @Test void draftTestsRequireCurrentPublisherSuperadminAndExactActiveSession() {
        var rbac=mock(WorkbenchRbac.class);var tokens=mock(DelegationEntraTokens.class);var access=new AuthoringAccess(rbac,tokens);
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer user");request.addHeader("X-Session-Id","session");request.addHeader("X-User-Roles","superadmin,workflow-publisher");
        when(tokens.verify("Bearer user")).thenReturn(new DelegationEntraTokens.Identity("actual-user","sup"));
        when(rbac.caseSession("actual-user","session")).thenReturn(new WorkbenchRbac.CaseSession("session",true,999));
        when(rbac.context("actual-user")).thenReturn(new WorkbenchRbac.Context("actual-user",List.of("workflow-publisher"),List.of()));
        assertThatThrownBy(()->access.testPublisher(request)).hasMessageContaining("Publisher and superadmin");
        when(rbac.context("actual-user")).thenReturn(new WorkbenchRbac.Context("actual-user",List.of("workflow-publisher","superadmin"),List.of()));
        assertThat(access.testPublisher(request).id()).isEqualTo("actual-user");
        when(rbac.caseSession("actual-user","session")).thenReturn(new WorkbenchRbac.CaseSession("session",false,0));
        assertThatThrownBy(()->access.testPublisher(request)).hasMessageContaining("active Workbench session");
    }
    @Test void ignoresSpoofedRoleAndActorHeadersAndChecksCurrentSession() {
        var rbac=mock(WorkbenchRbac.class);var tokens=mock(DelegationEntraTokens.class);var access=new AuthoringAccess(rbac,tokens);
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer verified-user");request.addHeader("X-Actor","attacker");request.addHeader("X-User-Roles","workflow-publisher");request.addHeader("X-Session-Id","session");
        when(tokens.verify("Bearer verified-user")).thenReturn(new DelegationEntraTokens.Identity("actual-user","workflow-editor"));
        when(rbac.caseSession("actual-user","session")).thenReturn(new WorkbenchRbac.CaseSession("session",true,999));
        when(rbac.context("actual-user")).thenReturn(new WorkbenchRbac.Context("actual-user",List.of("workflow-editor"),List.of()));
        var actor=access.current(request);assertThat(actor.id()).isEqualTo("actual-user");assertThat(actor.editor()).isTrue();assertThat(actor.publisher()).isFalse();
        when(rbac.caseSession("actual-user","session")).thenReturn(new WorkbenchRbac.CaseSession("session",false,0));
        assertThatThrownBy(()->access.current(request)).hasMessageContaining("active Workbench session");
    }
    @Test void superadminDoesNotImplicitlyGrantAuthoringRoles() {
        var rbac=mock(WorkbenchRbac.class);var tokens=mock(DelegationEntraTokens.class);var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer user");request.addHeader("X-Session-Id","session");
        when(tokens.verify("Bearer user")).thenReturn(new DelegationEntraTokens.Identity("user","sup"));
        when(rbac.caseSession("user","session")).thenReturn(new WorkbenchRbac.CaseSession("session",true,999));when(rbac.context("user")).thenReturn(new WorkbenchRbac.Context("user",List.of("superadmin"),List.of()));
        assertThatThrownBy(()->new AuthoringAccess(rbac,tokens).current(request)).hasMessageContaining("Editor or Publisher");
    }
}
