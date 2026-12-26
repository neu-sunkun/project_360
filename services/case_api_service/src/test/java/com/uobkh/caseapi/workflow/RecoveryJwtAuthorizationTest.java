package com.uobkh.caseapi.workflow;

import com.uobkh.caseapi.access.*;
import com.nimbusds.jwt.JWTClaimsSet;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecoveryJwtAuthorizationTest {
    @AfterEach void cleanup(){RequestContextHolder.resetRequestAttributes();}
    @Test void jwtRecoveryRequiresCurrentOperatorAndExactActiveSessionWithoutKeyFallback()throws Exception {
        var auth=new CaseRecoveryAuthorization("unused-gateway-file","unused-case-file");
        var jwt=mock(ServiceJwt.class);var rbac=mock(WorkbenchRbac.class);
        ReflectionTestUtils.setField(auth,"serviceJwt",jwt);ReflectionTestUtils.setField(auth,"rbac",rbac);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.recovery("case-api","case.recover")).thenReturn(new JWTClaimsSet.Builder().claim("actor","fixture-actor").claim("sid","fixture-session").build());
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer fixture-user");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(rbac.identity("Bearer fixture-user")).thenReturn(new WorkbenchRbac.Context("fixture-actor",List.of("superadmin"),List.of()));
        when(rbac.caseSession("fixture-actor","fixture-session")).thenReturn(new WorkbenchRbac.CaseSession("fixture-session",true,Long.MAX_VALUE));
        assertDoesNotThrow(()->auth.requireOperator(null,null));
        when(rbac.caseSession("fixture-actor","fixture-session")).thenReturn(new WorkbenchRbac.CaseSession("fixture-session",false,0));
        assertThrows(RuntimeException.class,()->auth.requireOperator("old-key","sup"));
        when(rbac.identity("Bearer fixture-user")).thenReturn(new WorkbenchRbac.Context("fixture-actor",List.of(),List.of()));
        assertThrows(RuntimeException.class,()->auth.requireOperator("old-key","sup"));
        when(jwt.recovery("case-api","case.recover")).thenThrow(new IllegalStateException("Invalid service token"));
        assertThrows(RuntimeException.class,()->auth.requireOperator("old-key","sup"));
    }
}
