package com.uobkh.pif.common;

import java.util.UUID;

/** Canonical task assignee and human actor used by Workflow Service. */
public final class EntraActor {
    private EntraActor() { }

    public static String of(String tenant, String objectId) {
        return "entra-" + uuid(tenant) + "-" + uuid(objectId);
    }

    private static UUID uuid(String text) {
        UUID value = UUID.fromString(text);
        if (!value.toString().equalsIgnoreCase(text)) throw new IllegalArgumentException("Invalid Entra identifier");
        return value;
    }
}
