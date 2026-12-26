package com.uobkh.workflowplatform.workflowexecution.application;

import com.uobkh.workflowplatform.access.*;
import com.nimbusds.jwt.JWTClaimsSet;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecoveryJwtAuthorizationTest {
    @Test void peerPermissionsCannotDowngradeUserRequestsOrGrantBackgroundRecovery() {
        var auth=new RecoveryAuthorization("missing","missing");
        var jwt=mock(ServiceJwt.class);var rbac=mock(WorkbenchRbac.class);
        ReflectionTestUtils.setField(auth,"serviceJwt",jwt);ReflectionTestUtils.setField(auth,"rbac",rbac);
        when(jwt.enabled()).thenReturn(true);
        var request=new MockHttpServletRequest();request.addHeader(ServiceJwt.HEADER,"Bearer case-service");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        assertNull(auth.requireCaseApi(null,"case.read"));
        verify(jwt).verify("Bearer case-service","workflow-service","case.read.service","case-api");
        assertThrows(RuntimeException.class,()->auth.requireCaseApi("old-key","case.recover"));
        request.addHeader("Authorization","Bearer user");
        assertThrows(RuntimeException.class,()->auth.requireCaseApi("old-key","case.read"));
        request.addHeader("x-session-id","session");
        when(rbac.identity("Bearer user")).thenReturn(new WorkbenchRbac.Context("verified-actor",List.of(),List.of()));
        when(rbac.caseSession("verified-actor","session")).thenReturn(new WorkbenchRbac.CaseSession("session",true,100));
        assertEquals("verified-actor",auth.requireCaseApi(null,"case.read"));
        verify(jwt,times(2)).verify("Bearer case-service","workflow-service","case.read.user","case-api");
        assertThrows(RuntimeException.class,()->auth.requireCaseApi("old-key","case.recover"));
        when(rbac.identity("Bearer user")).thenReturn(new WorkbenchRbac.Context("verified-actor",List.of("superadmin"),List.of()));
        assertEquals("verified-actor",auth.caseRecoveryActor(null,"forged-actor"));
        when(rbac.caseSession("verified-actor","session")).thenReturn(new WorkbenchRbac.CaseSession("session",false,0));
        assertThrows(RuntimeException.class,()->auth.requireCaseApi("old-key","case.read"));
        when(jwt.verify("Bearer case-service","workflow-service","case.read.user","case-api")).thenThrow(new IllegalStateException());
        assertThrows(RuntimeException.class,()->auth.requireCaseApi("old-key","case.read"));
    }
    @AfterEach void cleanup(){RequestContextHolder.resetRequestAttributes();}
    @Test void jwtRecoveryRequiresCurrentOperatorAndExactActiveSessionWithoutKeyFallback()throws Exception {
        var auth=new RecoveryAuthorization("unused-gateway-file","unused-case-file");
        var jwt=mock(ServiceJwt.class);var rbac=mock(WorkbenchRbac.class);
        ReflectionTestUtils.setField(auth,"serviceJwt",jwt);ReflectionTestUtils.setField(auth,"rbac",rbac);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.recovery("workflow-service","execution.recover")).thenReturn(new JWTClaimsSet.Builder().claim("actor","fixture-actor").claim("sid","fixture-session").build());
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer fixture-user");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(rbac.identity("Bearer fixture-user")).thenReturn(new WorkbenchRbac.Context("fixture-actor",List.of("superadmin"),List.of()));
        when(rbac.caseSession("fixture-actor","fixture-session")).thenReturn(new WorkbenchRbac.CaseSession("fixture-session",true,Long.MAX_VALUE));
        assertDoesNotThrow(()->auth.requireGateway(null,null));
        when(rbac.caseSession("fixture-actor","fixture-session")).thenReturn(new WorkbenchRbac.CaseSession("fixture-session",false,0));
        assertThrows(RuntimeException.class,()->auth.requireGateway("old-key","sup"));
        when(rbac.identity("Bearer fixture-user")).thenReturn(new WorkbenchRbac.Context("fixture-actor",List.of(),List.of()));
        assertThrows(RuntimeException.class,()->auth.requireGateway("old-key","sup"));
        when(jwt.recovery("workflow-service","execution.recover")).thenThrow(new IllegalStateException("Invalid service token"));
        assertThrows(RuntimeException.class,()->auth.requireGateway("old-key","sup"));
    }
}
