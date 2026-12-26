package com.uobkh.caseapi.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.access.*;
import com.uobkh.caseapi.casehandling.CaseService;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CaseLiveChangesTest {
    final CaseAccess access=mock(CaseAccess.class);
    final CaseChangeStore changes=mock(CaseChangeStore.class);
    final WorkbenchRbac.Context identity=new WorkbenchRbac.Context("fixture",List.of(),List.of());
    final CaseAccess.Scope scope=new CaseAccess.Scope("fixture",false,Set.of()).reading(true);
    CaseLiveChanges feed;
    @BeforeEach void setup() {
        when(access.scope()).thenReturn(scope);when(access.identity("Bearer fixture")).thenReturn(identity);
        when(access.resolve(identity)).thenReturn(scope);when(changes.watermark()).thenReturn("1");
        when(changes.revision(scope)).thenReturn("a".repeat(64));
        feed=spy(new CaseLiveChanges(new MockEnvironment().withProperty("workflow.live.enabled","true"),new ObjectMapper(),mock(CaseService.class),access,changes));
    }
    org.springframework.web.servlet.mvc.method.annotation.SseEmitter open() {
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer fixture");
        return feed.open(request,new MockHttpServletResponse(),"");
    }
    @AfterEach void cleanup() {feed.close();}
    @Test void initialSubscriptionAndReconnectSendCurrentScopedRevision() {
        var first=open();var second=open();
        verify(feed).send(first,"change","a".repeat(64));verify(feed).send(second,"change","a".repeat(64));
    }
    @Test void unchangedHeartbeatVerifiesIdentityWithoutResponsibilityQueries() {
        var browser=open();clearInvocations(access,changes,feed);
        feed.heartbeat();
        verify(access).identity("Bearer fixture");verify(access,never()).resolve(any(WorkbenchRbac.Context.class));
        verify(changes,never()).revision(any());verify(feed).send(browser,"revision","a".repeat(64));
    }
    @Test void heartbeatRepairsMissedFanoutAndRevalidatesCurrentScope() {
        var browser=open();clearInvocations(access);when(changes.watermark()).thenReturn("2");when(changes.revision(scope)).thenReturn("b".repeat(64));
        feed.heartbeat();verify(access).resolve(identity);verify(feed).send(browser,"revision","b".repeat(64));
    }
    @Test void brokerRecoveryResendsRevisionEvenWhenNoNewDatabaseChange() {
        var browser=open();feed.resync();verify(feed).send(browser,"revision","a".repeat(64));
    }
    @Test void revokedIdentityClosesStreamWithoutSendingAnotherRevision() {
        var browser=open();clearInvocations(feed);
        when(access.identity("Bearer fixture")).thenThrow(new IllegalStateException("fixture revoked"));
        feed.heartbeat();assertThat(feed.viewers).isEmpty();verify(feed,never()).send(any(),anyString(),anyString());
    }
    @Test void revokedExactSessionClosesStreamBeforeSendingEvenWithoutCaseChanges() {
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer fixture");request.addHeader("x-session-id","exact-session");
        feed.open(request,new MockHttpServletResponse(),"");clearInvocations(feed);
        doThrow(new IllegalStateException("session revoked")).when(access).verifySession("fixture","exact-session");
        feed.heartbeat();assertThat(feed.viewers).isEmpty();verify(feed,never()).send(any(),anyString(),anyString());
    }
    @Test void roleChangeRebuildsScopeEvenWithoutCaseWrites() {
        var browser=open();var elevated=new WorkbenchRbac.Context("fixture",List.of("superadmin"),List.of());
        var all=new CaseAccess.Scope("fixture",true,Set.of()).reading(true);
        when(access.identity("Bearer fixture")).thenReturn(elevated);when(access.resolve(elevated)).thenReturn(all);
        when(changes.revision(all)).thenReturn("c".repeat(64));
        feed.heartbeat();verify(feed).send(browser,"revision","c".repeat(64));
    }
}
