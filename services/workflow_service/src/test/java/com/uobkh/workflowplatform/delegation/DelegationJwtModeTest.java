package com.uobkh.workflowplatform.delegation;

import com.uobkh.workflowplatform.access.ServiceJwt;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DelegationJwtModeTest {
    @AfterEach void cleanup(){RequestContextHolder.resetRequestAttributes();}
    @Test void jwtModeUsesVerifiedEntraAndNeverReadsLegacyDelegationKey() {
        var auth=new DelegationAuthorization("does-not-exist",true,"gateway-key");var jwt=mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);ReflectionTestUtils.setField(auth,"serviceJwt",jwt);
        assertTrue(auth.entra());assertThrows(RuntimeException.class,()->auth.require("old-key","actor"));
        var request=new MockHttpServletRequest();request.setAttribute(DelegationEntraTokens.Identity.class.getName(),new DelegationEntraTokens.Identity("verified-actor",""));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        assertEquals("verified-actor",auth.require(null,"verified-actor"));
        assertThrows(RuntimeException.class,()->auth.require("old-key","forged-actor"));
    }
}
