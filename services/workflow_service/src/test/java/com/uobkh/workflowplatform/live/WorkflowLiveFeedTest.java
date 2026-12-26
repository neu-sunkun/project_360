package com.uobkh.workflowplatform.live;
import com.uobkh.workflowplatform.access.*;
import com.uobkh.workflowplatform.delegation.DelegationVisibility;
import com.uobkh.workflowplatform.directory.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class WorkflowLiveFeedTest{
    @Test void authoringRolesHaveDefinitionSignalsButNoGlobalOperatorStreamAndAreRevalidated(){
        var rbac=mock(WorkbenchRbac.class);
        var feed=new WorkflowLiveFeed(rbac,mock(WorkflowCaseAccess.class),mock(WorkflowBroker.class),mock(DelegationVisibility.class));
        when(rbac.caseSession("actor","session")).thenReturn(new WorkbenchRbac.CaseSession("session",true,100));
        var viewer=new WorkflowLiveFeed.Viewer("actor","Bearer user","authoring",null,"actor","session");
        for(String role:List.of("workflow-editor","workflow-publisher","decision-editor","decision-publisher")) {
            when(rbac.identity("Bearer user")).thenReturn(new WorkbenchRbac.Context("actor",List.of(role),List.of()));
            assertThat(feed.current(viewer)).isTrue();
            assertThat(feed.current(new WorkflowLiveFeed.Viewer("actor","Bearer user","workflow",null,"actor","session"))).isFalse();
        }
        when(rbac.identity("Bearer user")).thenReturn(new WorkbenchRbac.Context("actor",List.of(),List.of()));
        assertThat(feed.current(viewer)).isFalse();
        when(rbac.identity("Bearer user")).thenReturn(new WorkbenchRbac.Context("actor",List.of("workflow-editor"),List.of()));
        when(rbac.caseSession("actor","session")).thenReturn(new WorkbenchRbac.CaseSession("session",false,0));
        assertThat(feed.current(viewer)).isFalse();
    }
    @Test void authoringSignalsExcludeExecutionTaskAndDelegationEvents(){
        var viewer=new WorkflowLiveFeed.Viewer("actor","Bearer user","authoring",null,"actor","session");
        assertThat(WorkflowLiveFeed.matches(viewer,new WorkflowChanges.Change("id","definition-change",null,"another","definition",null))).isTrue();
        for(String type:List.of("task","execution","incident","delegation"))
            assertThat(WorkflowLiveFeed.matches(viewer,new WorkflowChanges.Change("id",type,"process","actor","resource","case"))).isFalse();
    }
    @Test void authoringScopeRejectsExecutionAndOwnerSelectors(){
        var broker=mock(WorkflowBroker.class);when(broker.enabled()).thenReturn(true);
        var rbac=mock(WorkbenchRbac.class);var feed=new WorkflowLiveFeed(rbac,mock(WorkflowCaseAccess.class),broker,mock(DelegationVisibility.class));
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute(com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity.class.getName(),new com.uobkh.workflowplatform.delegation.DelegationEntraTokens.Identity("actor","workflow-editor"));
        assertThatThrownBy(()->feed.open(request,new org.springframework.mock.web.MockHttpServletResponse(),"authoring","process",null)).hasMessageContaining("do not accept");
        assertThatThrownBy(()->feed.open(request,new org.springframework.mock.web.MockHttpServletResponse(),"authoring",null,"another-owner")).hasMessageContaining("do not accept");
        verifyNoInteractions(rbac);
    }
    @Test void jwtStreamChecksItsExactSessionOnEveryRevalidation(){
        var rbac=mock(WorkbenchRbac.class);var jwt=mock(ServiceJwt.class);
        var feed=new WorkflowLiveFeed(rbac,mock(WorkflowCaseAccess.class),mock(WorkflowBroker.class),mock(DelegationVisibility.class));
        org.springframework.test.util.ReflectionTestUtils.setField(feed,"serviceJwt",jwt);when(jwt.enabled()).thenReturn(true);
        when(rbac.identity("Bearer user")).thenReturn(new WorkbenchRbac.Context("actor",List.of("superadmin"),List.of()));
        var viewer=new WorkflowLiveFeed.Viewer("actor","Bearer user","workflow",null,"actor","exact-session");
        when(rbac.caseSession("actor","exact-session")).thenReturn(new WorkbenchRbac.CaseSession("exact-session",true,100));
        assertThat(feed.current(viewer)).isTrue();
        when(rbac.caseSession("actor","exact-session")).thenReturn(new WorkbenchRbac.CaseSession("exact-session",false,0));
        assertThat(feed.current(viewer)).isFalse();
        assertThat(feed.current(new WorkflowLiveFeed.Viewer("actor","Bearer user","workflow",null,"actor"))).isFalse();
    }
    @Test void privilegedStreamsLoseAccessImmediatelyWhenSuperadminIsRevoked(){
        var rbac=mock(WorkbenchRbac.class);var directory=mock(UserDirectory.class);
        when(directory.profile(anyString())).thenAnswer(call->new DirectoryProfile(call.getArgument(0),"Fixture",null,true,"Singapore","Fixture Finance","Member"));
        var feed=new WorkflowLiveFeed(rbac,mock(WorkflowCaseAccess.class),mock(WorkflowBroker.class),new DelegationVisibility(directory));
        var anotherOwner=new WorkflowLiveFeed.Viewer("actor","Bearer fixture","delegation",null,"another-owner");
        when(rbac.identity("Bearer fixture")).thenReturn(new WorkbenchRbac.Context("actor",List.of("hod"),List.of()));
        assertThat(feed.current(anotherOwner)).isTrue();
        when(directory.profile("another-owner")).thenReturn(new DirectoryProfile("another-owner","Fixture",null,true,"Singapore","Fixture Operations","Member"));
        assertThat(feed.current(anotherOwner)).isFalse();
        when(rbac.identity("Bearer fixture")).thenReturn(new WorkbenchRbac.Context("actor",List.of("reviewer"),List.of()));
        assertThat(feed.current(anotherOwner)).isFalse();
        assertThat(feed.current(new WorkflowLiveFeed.Viewer("actor","Bearer fixture","workflow",null,"actor"))).isFalse();
        assertThat(feed.current(new WorkflowLiveFeed.Viewer("actor","Bearer fixture","delegation",null,"actor"))).isTrue();
    }
}
