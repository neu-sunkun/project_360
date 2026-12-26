package com.uobkh.notification.intake;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.uobkh.notification.intake.NotificationDtos.NotificationCommand;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * SHA-256 of a command's canonical JSON. A repeated notificationId with the same hash is a harmless retry;
 * with a different hash it is a producer bug and is rejected.
 *
 * <p>Null and empty fields are left out, so adding an optional field to the contract does not change the hash of
 * commands that don't use it. Any other change to the canonical form breaks retries of commands already in flight;
 * {@code RequestHashTest} pins it.
 */
final class RequestHash {
    private static final ObjectMapper CANONICAL = JsonMapper.builder()
            .findAndAddModules()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .defaultPropertyInclusion(
                    JsonInclude.Value.construct(JsonInclude.Include.NON_EMPTY, JsonInclude.Include.ALWAYS))
            .build();

    private RequestHash() { }

    static String of(NotificationCommand command) {
        return sha256(canonicalJson(command));
    }

    static String canonicalJson(NotificationCommand command) {
        try {
            return CANONICAL.writeValueAsString(command);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize notification command", exception);
        }
    }

    static String sha256(String json) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
