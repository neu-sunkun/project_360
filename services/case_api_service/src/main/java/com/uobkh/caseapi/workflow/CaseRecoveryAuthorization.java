package com.uobkh.caseapi.workflow;

import com.uobkh.caseapi.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;

@Component
public class CaseRecoveryAuthorization {
    private final String gatewayFile;
    private final String caseFile;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.caseapi.access.ServiceJwt serviceJwt;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.caseapi.access.WorkbenchRbac rbac;
    public CaseRecoveryAuthorization(@Value("${execution-recovery.gateway-key-file:}") String gatewayFile,
                                     @Value("${execution-recovery.case-key-file:}") String caseFile) {
        this.gatewayFile = gatewayFile; this.caseFile = caseFile;
    }
    public void requireOperator(String credential, String roles) {
        if(serviceJwt!=null&&serviceJwt.enabled()) {
            try {
                var claims=serviceJwt.recovery("case-api","case.recover");
                var request=com.uobkh.caseapi.access.ServiceJwt.request();
                var identity=rbac.identity(request.getHeader("Authorization"));
                if(!identity.superadmin()||!identity.actor().equals(claims.getStringClaim("actor"))
                    ||!rbac.caseSession(identity.actor(),claims.getStringClaim("sid")).valid())throw new IllegalStateException();
                return;
            }catch(Exception invalid){throw new ApiException(HttpStatus.FORBIDDEN,"EXECUTION_RECOVERY_FORBIDDEN","Current operator authorization and active session required");}
        }
        String expected = read(gatewayFile);
        if (credential == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), credential.getBytes(StandardCharsets.UTF_8))
                || roles == null || java.util.Arrays.stream(roles.split(",")).map(String::trim).noneMatch("sup"::equalsIgnoreCase))
            throw new ApiException(HttpStatus.FORBIDDEN, "EXECUTION_RECOVERY_FORBIDDEN", "An authenticated supervisor recovery request is required");
    }
    public String caseCredential() { return serviceJwt!=null&&serviceJwt.enabled()?"":read(caseFile); }
    public void requireCaseService(String supplied){
        if(serviceJwt!=null&&serviceJwt.enabled()) {
            try {
                serviceJwt.verify(com.uobkh.caseapi.access.ServiceJwt.request().getHeader(com.uobkh.caseapi.access.ServiceJwt.HEADER),
                    "case-api","case.creator.read","workflow-service");return;
            }catch(Exception invalid){throw new ApiException(HttpStatus.FORBIDDEN,"CASE_SERVICE_REQUIRED","A valid Workflow service credential is required");}
        }
        String expected=read(caseFile);
        if(supplied==null||!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
            throw new ApiException(HttpStatus.FORBIDDEN,"CASE_SERVICE_REQUIRED","A trusted internal case request is required");
    }
    private String read(String file) {
        String key = "";
        try { if (!file.isBlank()) key = Files.readString(Path.of(file), StandardCharsets.UTF_8).trim(); } catch (java.io.IOException ignored) { }
        if (key.length() < 32) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "EXECUTION_RECOVERY_NOT_CONFIGURED", "Execution recovery credentials are not configured");
        return key;
    }
}
