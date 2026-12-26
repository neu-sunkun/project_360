package com.uobkh.pif.register;

import com.uobkh.pif.config.PifProperties;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Fixture register for local development and tests, read once from {@code pif.register.local-file}. Synthetic
 * people only: real TR and client data must never be committed. The production source is not decided yet.
 */
@Component
public class LocalRegister implements Register {
    private final List<TradingRepresentative> trs;
    private final List<Client> clients;

    public LocalRegister(PifProperties properties, ResourceLoader resources, JsonMapper json) throws IOException {
        try (InputStream in = resources.getResource(properties.register().localFile()).getInputStream()) {
            Fixture fixture = json.readValue(in, Fixture.class);
            this.trs = List.copyOf(fixture.trs());
            this.clients = List.copyOf(fixture.clients());
        }
    }

    @Override
    public Optional<TradingRepresentative> trByEmail(String email) {
        if (email == null) return Optional.empty();
        String wanted = email.strip().toLowerCase(Locale.ROOT);
        return trs.stream().filter(tr -> tr.email().toLowerCase(Locale.ROOT).equals(wanted)).findFirst();
    }

    @Override
    public Optional<Client> clientByAccount(String accountNumber) {
        return clients.stream().filter(client -> client.accountNumber().equals(accountNumber)).findFirst();
    }

    @Override
    public List<Client> clientsOfTr(String trCode) {
        return clients.stream().filter(client -> client.trCode().equals(trCode)).toList();
    }

    private record Fixture(List<TradingRepresentative> trs, List<Client> clients) { }
}
