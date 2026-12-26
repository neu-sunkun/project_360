package com.uobkh.pif.directory;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Who a sender is and who owns an account, from the bank's dealer data (mastersearch_service's gold database; a local
 * fixture in development). Dealers are TRs; a dealer code starting with E is an EAM. Answers carry codes and kinds
 * only, never client names or contacts. A lookup that cannot be answered now throws {@link Unavailable}, so the caller
 * retries instead of treating it as "not found".
 */
public interface Directory {
    enum Kind {
        TR, EAM;

        public static Kind of(String dealerCode) {
            return dealerCode != null && dealerCode.toUpperCase(Locale.ROOT).startsWith("E") ? EAM : TR;
        }
    }

    record Dealer(String code, Kind kind, boolean active) { }

    record Account(String dealerCode, Kind kind) { }

    /** Every dealer whose email is this address (matching ignores case), active or not. */
    List<Dealer> dealersByEmail(String email);

    /** The account's assigned dealer, or empty when there is no such eligible account. */
    Optional<Account> account(String accountNumber);

    final class Unavailable extends RuntimeException {
        public Unavailable(String message) { super(message); }
    }
}
