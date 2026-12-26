package com.uobkh.pif.directory;

import java.util.Optional;

/**
 * A client's name and email address, by client id (the account number Bedrock extracts as {@code clientId}): Client 360
 * when deployed, the local register fixture in development. Client addresses come only from here, never from the order
 * email. Empty means the client is not known (or not uniquely known); a lookup that cannot be answered now throws
 * {@link Directory.Unavailable}, so the caller retries instead of treating it as "no such client". Names and addresses
 * are never logged.
 */
@FunctionalInterface
public interface ClientContacts {
    record Contact(String clientName, String email) { }

    Optional<Contact> byClientId(String clientId);
}
