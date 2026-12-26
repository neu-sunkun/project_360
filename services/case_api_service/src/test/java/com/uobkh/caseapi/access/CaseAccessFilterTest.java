package com.uobkh.caseapi.access;

import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CaseAccessFilterTest {
    static final String ACTOR="entra-11111111-1111-4111-8111-111111111111-22222222-2222-4222-8222-222222222222";
    @Test void rejectsUserSessionHeadersOnInternalRoutes() throws Exception {
        var filter = new CaseAccessFilter(mock(CaseAccess.class));
        for (String header : List.of("X-Session-Id","X-User-Roles")) {
            var request = new MockHttpServletRequest("POST","/api/v1/internal/cases/8/participants");
            request.addHeader(header,"fixture");
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            filter.doFilter(request,response,chain);
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(chain.getRequest()).isNull();
        }
    }
    @Test void passesVerifiedScopeAndOverridesForgedHeadersWithoutLoadingCases()throws Exception{
        var rbac=mock(WorkbenchRbac.class);
        when(rbac.identity("Bearer fixture")).thenReturn(new WorkbenchRbac.Context(ACTOR,List.of("maker"),List.of()));
        var workflows=mock(WorkflowServiceClient.class);when(workflows.actionRoots(ACTOR)).thenReturn(Set.of("workflow-root"));
        var filter=new CaseAccessFilter(new CaseAccess(rbac,workflows));
        for(String method:List.of("GET","HEAD","POST")){
            var request=new MockHttpServletRequest(method,"/api/v1/cases/8");request.addHeader("Authorization","Bearer fixture");request.addHeader("X-User-Roles","superadmin");
            var called=new AtomicBoolean();filter.doFilter(request,new MockHttpServletResponse(),(r,s)->{
                var http=(jakarta.servlet.http.HttpServletRequest)r;assertThat(http.getAttribute(CaseAccess.Scope.class.getName())).isEqualTo(new CaseAccess.Scope(ACTOR,false,Set.of("workflow-root")).reading(!method.equals("POST")));assertThat(http.getHeader("X-Actor")).isEqualTo(ACTOR);assertThat(http.getHeader("X-User-Roles")).isEmpty();called.set(true);
            });assertThat(called).isTrue();
        }
    }
}
