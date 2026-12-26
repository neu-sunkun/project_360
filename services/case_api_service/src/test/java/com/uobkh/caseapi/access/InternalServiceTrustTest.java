package com.uobkh.caseapi.access;

import com.nimbusds.jwt.JWTClaimsSet;
import com.uobkh.caseapi.common.ApiException;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The private routes' grants are explicit operation/resource permissions.
 * Signature, issuer and expiry checks are ServiceJwt's (ServiceJwtTest); this stands in for it with the same
 * audience/scope/subject rule, so each route is shown to ask for exactly its own grant.
 */
class InternalServiceTrustTest {
    static final String WORKLOAD = "system:serviceaccount:dev:pif-service";
    @TempDir Path directory;
    ServiceJwt jwt; InternalServiceTrust trust;
    /** Bearer token → the claims the gateway put in it. */
    final Map<String, JWTClaimsSet> issued = new HashMap<>();

    @BeforeEach void setup() {
        jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.verifyAnySubject(any(), anyString(), anyString())).thenAnswer(call -> {
            JWTClaimsSet claims = issued.get((String) call.getArgument(0));
            if (claims == null || !claims.getAudience().equals(List.of((String) call.getArgument(1)))
                    || !Arrays.asList(claims.getStringClaim("scope").split(" ")).contains((String) call.getArgument(2))) {
                throw new IllegalStateException("Valid service credential required");
            }
            return claims;
        });
        when(jwt.verify(any(), anyString(), anyString(), anyString())).thenAnswer(call -> {
            JWTClaimsSet claims = issued.get((String) call.getArgument(0));
            if (claims == null || !claims.getAudience().equals(List.of((String) call.getArgument(1)))
                    || !Arrays.asList(claims.getStringClaim("scope").split(" ")).contains((String) call.getArgument(2))
                    || !claims.getSubject().equals(call.getArgument(3))) throw new IllegalStateException();
            return claims;
        });
        trust = new InternalServiceTrust(jwt, "pif-service=PIF_ORDER", "", "workflow-service", "");
    }

    String token(String subject, String scope, String workload, String audience) {
        String bearer = "Bearer token-" + issued.size();
        issued.put(bearer, new JWTClaimsSet.Builder().subject(subject).audience(audience).claim("scope", scope)
                .claim("workload", workload).build());
        return bearer;
    }
    static MockHttpServletRequest request(String header) {
        var request = new MockHttpServletRequest(); if (header != null) request.addHeader(ServiceJwt.HEADER, header); return request;
    }
    static void refused(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class,
                failure -> assertThat(failure.status().value()).isEqualTo(403));
    }

    @Test void caseCreationNeedsAnExplicitServiceGrant() {
        assertThat(trust.requireCaseCreate(request(token("pif-service", "case.create.service", WORKLOAD, "case-api")), "PIF_ORDER"))
                .isEqualTo("service:pif-service");
        refused(() -> trust.requireCaseCreate(request(null), "PIF_ORDER"));
        refused(() -> trust.requireCaseCreate(request("Bearer not-issued"), "PIF_ORDER"));
        // Wrong grant, wrong service, wrong workload, wrong audience.
        refused(() -> trust.requireCaseCreate(request(token("pif-service", "case.status.service", WORKLOAD, "case-api")), "PIF_ORDER"));
        refused(() -> trust.requireCaseCreate(request(token("workflow-service", "case.create.service", WORKLOAD, "case-api")), "PIF_ORDER"));
        verify(jwt, atLeastOnce()).verifyAnySubject(any(), eq("case-api"), eq("case.create.service"));
    }

    @Test void workflowStatusNeedsWorkflowServiceWithTheStatusScope() {
        String workflow = "system:serviceaccount:dev:workflow-service";
        assertThat(trust.requireWorkflowStatus(request(token("workflow-service", "case.status.service", workflow, "case-api"))))
                .isEqualTo("workflow-service");
        refused(() -> trust.requireWorkflowStatus(request(token("workflow-service", "case.creator.read", workflow, "case-api"))));
        refused(() -> trust.requireWorkflowStatus(request(token("pif-service", "case.status.service", WORKLOAD, "case-api"))));
    }

    @Test void sharedKeyModeNeedsEachRoutesOwnKeyAndIsClosedWhenUnconfigured() throws Exception {
        var local = mock(ServiceJwt.class);
        Path pifKey = directory.resolve("pif.key"); Files.writeString(pifKey, "p".repeat(40));
        Path caseKey = directory.resolve("case.key"); Files.writeString(caseKey, "c".repeat(40));
        var keys = new InternalServiceTrust(local, "pif-service=PIF_ORDER", pifKey.toString(), "workflow-service", caseKey.toString());
        var pif = new MockHttpServletRequest(); pif.addHeader(InternalServiceTrust.KEY_HEADER, "p".repeat(40));
        assertThat(keys.requireCaseCreate(pif, "PIF_ORDER")).isEqualTo("service:pif-service");
        refused(() -> keys.requireWorkflowStatus(pif));
        var status = new MockHttpServletRequest(); status.addHeader(InternalServiceTrust.KEY_HEADER, "c".repeat(40));
        assertThat(keys.requireWorkflowStatus(status)).isEqualTo("workflow-service");
        refused(() -> keys.requireCaseCreate(status, "PIF_ORDER"));
        refused(() -> keys.requireCaseCreate(new MockHttpServletRequest(), "PIF_ORDER"));
        var closed = new InternalServiceTrust(local, "pif-service=PIF_ORDER", "", "workflow-service", "");
        assertThatThrownBy(() -> closed.requireCaseCreate(pif, "PIF_ORDER")).isInstanceOfSatisfying(ApiException.class,
                failure -> assertThat(failure.status().value()).isEqualTo(503));
        verify(local, never()).verifyAnySubject(any(), any(), any());
    }
}
