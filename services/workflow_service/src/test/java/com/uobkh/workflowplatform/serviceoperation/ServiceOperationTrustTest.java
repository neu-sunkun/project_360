package com.uobkh.workflowplatform.serviceoperation;

import com.nimbusds.jwt.JWTClaimsSet;
import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.common.api.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServiceOperationTrustTest {
    private final ServiceJwt jwt = mock(ServiceJwt.class);
    private final ServiceOperationTrust trust = new ServiceOperationTrust(jwt);
    private final CaseOrigin.Origin internal = new CaseOrigin.Origin(null, null);

    @Test void sharedKeyModeRefusesAllServiceOperations() {
        denied(() -> trust.require(new MockHttpServletRequest()));
    }

    @Test void jwtWithScopeReturnsSubject() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader(ServiceJwt.HEADER, "Bearer fixture");
        when(jwt.enabled()).thenReturn(true);
        when(jwt.verifyAnySubject("Bearer fixture", "workflow-service", ServiceOperationTrust.SCOPE))
                .thenReturn(new JWTClaimsSet.Builder().subject("pif-service").build());
        assertThat(trust.require(request)).isEqualTo("pif-service");
    }

    @Test void serviceMustBeCaseSource() {
        var external = new CaseOrigin.Origin("pif-service", "PIF");
        denied(() -> trust.authorize("reporting", external, "reporting", null));
        trust.authorize("pif-service", external, null, null);
    }

    @Test void internalCaseRefusesServices() {
        denied(() -> trust.authorize("pif-service", internal, null, null));
    }

    @Test void legacyCaseUsesDelegatedServiceName() {
        denied(() -> trust.authorize("pif-service", internal, "pif-service", null));
        trust.authorize("pif-service", internal, "pif-service", "pif-service");
        denied(() -> trust.authorize("other", internal, "pif-service", "pif-service"));
    }

    @Test void noGrantConfigurationIsRead() {
        assertThat(ServiceOperationTrust.class.getConstructors()).singleElement()
                .satisfies(constructor -> assertThat(constructor.getParameterTypes()).containsExactly(ServiceJwt.class));
    }

    private void denied(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(ApiException.class, ex ->
                assertThat(ex.getCode()).isEqualTo("SERVICE_NOT_ALLOWED"));
    }
}
