package com.uobkh.workflowplatform.authoring;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The existing Workbench HTTP settings shared by alert capture and delivery. */
@Component
public record SubmissionAlertChannel(boolean enabled, String workbenchUrl, String keyFile) {
    public SubmissionAlertChannel(
            @Value("${case-notifications.enabled:false}") boolean enabled,
            @Value("${case-notifications.workbench-url:}") String workbenchUrl,
            @Value("${case-notifications.key-file:}") String keyFile) {
        this.enabled = enabled;
        this.workbenchUrl = workbenchUrl;
        this.keyFile = keyFile;
    }

    public boolean configured() {
        return enabled && !workbenchUrl.isBlank() && !keyFile.isBlank();
    }
}
