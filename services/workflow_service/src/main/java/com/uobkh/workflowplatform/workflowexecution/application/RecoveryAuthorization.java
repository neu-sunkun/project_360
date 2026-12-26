package com.uobkh.workflowplatform.workflowexecution.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;

/** Dedicated server-to-server credentials; neither X-Actor nor browser identity headers authorize recovery. */
@Component
public class RecoveryAuthorization {
    private final String gatewayKeyFile;
    private final String caseKeyFile;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.ServiceJwt serviceJwt;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.WorkbenchRbac rbac;

    public RecoveryAuthorization(@Value("${execution-recovery.gateway-key-file:}") String gatewayKeyFile,
                                 @Value("${execution-recovery.case-key-file:}") String caseKeyFile) {
        this.gatewayKeyFile = gatewayKeyFile; this.caseKeyFile = caseKeyFile;
    }

    public void requireGateway(String supplied, String roles) {
        if(serviceJwt!=null&&serviceJwt.enabled()) {
            try {
                var claims=serviceJwt.recovery("workflow-service","execution.recover");
                var request=com.uobkh.workflowplatform.access.ServiceJwt.request();
                var identity=rbac.identity(request.getHeader("Authorization"));
                if(!identity.superadmin()||!identity.actor().equals(claims.getStringClaim("actor"))
                    ||!rbac.caseSession(identity.actor(),claims.getStringClaim("sid")).valid())throw new IllegalStateException();
                return;
            }catch(Exception invalid){throw new ApiException(HttpStatus.FORBIDDEN,"EXECUTION_RECOVERY_FORBIDDEN","Current operator authorization and active session required");}
        }
        verify(gatewayKeyFile, supplied);
        if (roles == null || java.util.Arrays.stream(roles.split(",")).map(String::trim)
                .noneMatch("sup"::equalsIgnoreCase))
            throw new ApiException(HttpStatus.FORBIDDEN, "EXECUTION_RECOVERY_FORBIDDEN", "A supervisor role is required to restart failed executions");
    }

    public void requireCaseApi(String supplied) { requireCaseApi(supplied,"case.recover"); }
    public String caseRecoveryActor(String supplied,String actor) {
        String verified=requireCaseApi(supplied,"case.recover");return verified==null?actor:verified;
    }

    /** Null actor is the narrowly scoped service-owned lane, never user/operator authority. */
    public String requireCaseApi(String supplied,String permission) {
        if(serviceJwt==null||!serviceJwt.enabled()){verify(caseKeyFile,supplied);return null;}
        try {
            var request=com.uobkh.workflowplatform.access.ServiceJwt.request();
            String bearer=request.getHeader("Authorization"),session=request.getHeader("x-session-id");
            boolean user=bearer!=null||session!=null;
            if(permission.equals("case.recover")&&!user)throw new IllegalStateException();
            serviceJwt.verify(request.getHeader(com.uobkh.workflowplatform.access.ServiceJwt.HEADER),
                "workflow-service",permission+(user?".user":".service"),"case-api");
            if(!user)return null;
            if(bearer==null||session==null||session.isBlank())throw new IllegalStateException();
            var identity=rbac.identity(bearer);
            if(!rbac.caseSession(identity.actor(),session).valid()||permission.equals("case.recover")&&!identity.superadmin())throw new IllegalStateException();
            return identity.actor();
        }catch(Exception invalid){throw new ApiException(HttpStatus.FORBIDDEN,"CASE_SERVICE_REQUIRED","Valid Case service, user and session authorization required");}
    }

    private void verify(String file, String supplied) {
        String expected;
        try {
            expected = file.isBlank() ? "" : Files.readString(Path.of(file), StandardCharsets.UTF_8).trim();
        } catch (java.io.IOException exception) {
            expected = "";
        }
        if (expected.length() < 32)
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "EXECUTION_RECOVERY_NOT_CONFIGURED", "Execution recovery credentials are not configured");
        if (supplied == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8)))
            throw new ApiException(HttpStatus.FORBIDDEN, "EXECUTION_RECOVERY_FORBIDDEN", "An authenticated internal recovery request is required");
    }
}
