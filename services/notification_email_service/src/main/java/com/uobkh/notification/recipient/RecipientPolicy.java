package com.uobkh.notification.recipient;

import com.uobkh.notification.config.NotificationProperties;
import com.uobkh.notification.config.NotificationProperties.DeliveryMode;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Guards non-production environments. In {@code ALLOWLIST} mode (the default) only addresses matching an
 * allowlist entry are delivered; everything else is recorded as {@code SUPPRESSED}. Entries are either an exact
 * address or {@code *@domain}. Production must opt in to {@code LIVE} explicitly.
 */
@Component
public class RecipientPolicy {
    private final DeliveryMode mode;
    private final List<String> allowlist;

    public RecipientPolicy(NotificationProperties properties) {
        this.mode = properties.delivery().mode();
        this.allowlist = properties.delivery().allowlist().stream()
                .map(RecipientGroupService::normalize).toList();
    }

    public boolean allows(String email) {
        if (mode == DeliveryMode.LIVE) return true;
        String address = RecipientGroupService.normalize(email);
        return allowlist.stream().anyMatch(entry -> entry.startsWith("*@")
                ? address.endsWith(entry.substring(1))
                : address.equals(entry));
    }
}
