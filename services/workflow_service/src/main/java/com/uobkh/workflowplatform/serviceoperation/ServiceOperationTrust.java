package com.uobkh.workflowplatform.serviceoperation;

import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.common.api.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ServiceOperationTrust {
    public static final String SCOPE = "workflow.task.complete.service";
    private final ServiceJwt jwt;

    public ServiceOperationTrust(ServiceJwt jwt) {
        this.jwt = jwt;
        String obsoleteGrants = System.getenv("WORKFLOW_TASK_DELEGATION_GRANTS");
        if (obsoleteGrants != null && !obsoleteGrants.isBlank()) {
            LoggerFactory.getLogger(ServiceOperationTrust.class).warn("WORKFLOW_TASK_DELEGATION_GRANTS is ignored");
        }
    }

    public String require(HttpServletRequest request) {
        if (!jwt.enabled()) throw denied("Service task operations require service JWT");
        String subject;
        try {
            subject = jwt.verifyAnySubject(request.getHeader(ServiceJwt.HEADER), "workflow-service", SCOPE).getSubject();
        } catch (Exception invalid) {
            throw denied("A valid service credential with task completion scope is required");
        }
        if (subject == null || subject.isBlank()) throw denied("A service identity is required");
        return subject;
    }

    public void authorize(String service, CaseOrigin.Origin origin, String legacyDelegatedService, String recordedSource) {
        String owner = origin.source();
        if (!origin.classified() && !origin.external() && service.equals(recordedSource)) {
            owner = legacyDelegatedService;
        }
        if (owner == null || owner.isBlank() || !owner.equals(service)) {
            throw denied("The calling service does not own this workflow task");
        }
    }

    private static ApiException denied(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, "SERVICE_NOT_ALLOWED", message);
    }
}
