package com.uobkh.workflowplatform.delegation;

import com.uobkh.workflowplatform.common.api.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;

/** Identity comes from a validated Entra token or the explicitly selected legacy gateway channel. */
@Component
public class DelegationAuthorization {
    private final String keyFile;
    private final boolean enabled;
    private final String mode;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.ServiceJwt serviceJwt;
    public DelegationAuthorization(@Value("${delegation.gateway-key-file:${execution-recovery.gateway-key-file:}}") String keyFile,
                                   @Value("${delegation.enabled:false}") boolean enabled,
                                   @Value("${delegation.auth-mode:gateway-key}") String mode) {
        this.keyFile = keyFile; this.enabled = enabled;
        if (!java.util.List.of("gateway-key", "entra").contains(mode)) throw new IllegalArgumentException("Invalid delegation authentication mode");
        this.mode = mode;
    }
    public boolean enabled() { return enabled; }
    public boolean entra() { return "entra".equals(mode)||serviceJwt!=null&&serviceJwt.enabled(); }
    public String require(String supplied, String actor) {
        if (!enabled) throw error(HttpStatus.SERVICE_UNAVAILABLE, "DELEGATION_DISABLED", "Delegation is not enabled");
        if (entra()) {
            var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            Object identity = attributes == null ? null : attributes.getAttribute(DelegationEntraTokens.Identity.class.getName(), 0);
            if (!(identity instanceof DelegationEntraTokens.Identity verified) || !verified.actor().equals(actor))
                throw error(HttpStatus.UNAUTHORIZED, "DELEGATION_TOKEN_REQUIRED", "A validated Entra user access token is required");
            return verified.actor();
        }
        String expected;
        try { expected = Files.readString(Path.of(keyFile), StandardCharsets.UTF_8).trim(); }
        catch (Exception exception) { throw error(HttpStatus.SERVICE_UNAVAILABLE, "DELEGATION_NOT_CONFIGURED", "Delegation gateway trust is not configured"); }
        if (expected.length() < 32) throw error(HttpStatus.SERVICE_UNAVAILABLE, "DELEGATION_NOT_CONFIGURED", "Delegation gateway trust is not configured");
        if (supplied == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8)))
            throw error(HttpStatus.FORBIDDEN, "DELEGATION_GATEWAY_REQUIRED", "A trusted Workbench request is required");
        if (actor == null || !com.uobkh.workflowplatform.delegation.DelegationEntraTokens.isActor(actor))
            throw error(HttpStatus.FORBIDDEN, "DELEGATION_IDENTITY_REQUIRED", "A verified Entra account is required");
        return actor;
    }
    public static boolean supervisor(String roles) {
        return roles != null && Arrays.stream(roles.split(",")).anyMatch(role -> "sup".equalsIgnoreCase(role.trim()));
    }
    public static void requireSupervisor(String roles) {
        if (!supervisor(roles)) throw error(HttpStatus.FORBIDDEN,"DELEGATION_FORBIDDEN","A supervisor role is required");
    }
    static ApiException error(HttpStatus status, String code, String message) { return new ApiException(status, code, message); }
}
