package com.uobkh.notification.intake;

import com.uobkh.notification.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;

/** Protects SMTP delivery listing and retry. */
@Component
public class NotificationRecoveryAuthorization {
    private final String file;
    public NotificationRecoveryAuthorization(@Value("${notification.recovery.gateway-key-file:}") String file) {
        this.file = file;
    }
    public void require(String supplied, String roles) {
        if (!authorized(supplied, roles, false)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOTIFICATION_RECOVERY_FORBIDDEN",
                    "Authenticated supervisor delivery recovery through Workbench is required.");
        }
    }

    public void requireDeliveryList(String supplied, String roles) {
        if (!authorized(supplied, roles, true)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOTIFICATION_DELIVERY_LIST_FORBIDDEN",
                    "Supervisor or superadmin access through Workbench is required.");
        }
    }

    private boolean authorized(String supplied, String roles, boolean allowSuperadmin) {
        String expected = "";
        try { expected = Files.readString(Path.of(file)).trim(); } catch (Exception unavailable) { /* fail closed */ }
        boolean allowedRole = roles != null && Arrays.stream(roles.split(",")).map(String::trim)
                .anyMatch(role -> "sup".equalsIgnoreCase(role) || (allowSuperadmin && "superadmin".equalsIgnoreCase(role)));
        return expected.length() >= 32 && supplied != null && allowedRole
                && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
    }
}
