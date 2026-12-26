package com.uobkh.pif.directory;

import com.uobkh.pif.register.Register;

import java.util.Optional;

/** Client contacts from the local register fixture (local development, tests and the manual runner). */
public class LocalClientContacts implements ClientContacts {
    private final Register register;

    public LocalClientContacts(Register register) {
        this.register = register;
    }

    @Override
    public Optional<Contact> byClientId(String clientId) {
        return register.clientByAccount(clientId).map(client -> new Contact(client.name(), client.email()));
    }
}
