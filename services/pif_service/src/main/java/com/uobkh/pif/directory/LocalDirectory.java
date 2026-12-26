package com.uobkh.pif.directory;

import com.uobkh.pif.register.Register;

import java.util.List;
import java.util.Optional;

/** The directory from the local register fixture: its TRs are active dealers and its clients' TR codes their dealers. */
public class LocalDirectory implements Directory {
    private final Register register;

    public LocalDirectory(Register register) {
        this.register = register;
    }

    @Override
    public List<Dealer> dealersByEmail(String email) {
        return register.trByEmail(email).map(tr -> List.of(new Dealer(tr.code(), Kind.of(tr.code()), true)))
                .orElse(List.of());
    }

    @Override
    public Optional<Account> account(String accountNumber) {
        return register.clientByAccount(accountNumber).map(client -> new Account(client.trCode(), Kind.of(client.trCode())));
    }
}
