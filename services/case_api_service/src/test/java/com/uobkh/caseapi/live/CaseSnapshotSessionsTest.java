package com.uobkh.caseapi.live;
import com.uobkh.caseapi.access.WorkbenchRbac;
import com.uobkh.caseapi.casehandling.CaseSnapshotSessions;
import com.uobkh.caseapi.common.ApiException;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CaseSnapshotSessionsTest {
    @AfterEach void cleanup(){RequestContextHolder.resetRequestAttributes();}
    @Test void everySnapshotAccessRequiresACurrentGatewayVerifiedOwnerSession(){
        var rbac=mock(WorkbenchRbac.class);var sessions=new CaseSnapshotSessions(rbac);
        assertThatThrownBy(()->sessions.current("actor")).isInstanceOf(ApiException.class);verifyNoInteractions(rbac);
        String id="33333333-3333-4333-8333-333333333333";var request=new MockHttpServletRequest();request.addHeader("x-session-id",id);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(rbac.caseSession("actor",id)).thenReturn(new WorkbenchRbac.CaseSession(id,true,1792756800000L));
        assertThat(sessions.current("actor").id()).isEqualTo(id);
        when(rbac.caseSession("actor",id)).thenReturn(new WorkbenchRbac.CaseSession(id,false,0));
        assertThatThrownBy(()->sessions.current("actor")).isInstanceOf(ApiException.class);
    }
}
