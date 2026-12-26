package com.uobkh.pif.register;

import java.util.List;
import java.util.Optional;

/**
 * Who the trading representatives are and which clients each one owns. Client email addresses always come from
 * here, never from the order email.
 */
public interface Register {
    /** The TR who owns this mailbox address, if any. Matching ignores case. */
    Optional<TradingRepresentative> trByEmail(String email);

    /** The client with this account number, whichever TR owns it. */
    Optional<Client> clientByAccount(String accountNumber);

    /** Every client registered under the TR code. */
    List<Client> clientsOfTr(String trCode);

    record TradingRepresentative(String code, String name, String email) { }

    record Client(String accountNumber, String name, String email, String trCode) { }
}
