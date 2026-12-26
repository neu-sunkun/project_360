package com.uobkh.pif.intake;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.register.Register;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class SenderCheckTest {
    private static final Register.TradingRepresentative TR =
            new Register.TradingRepresentative("TR101", "Marcus Tan", "marcus.tan@uobkh.test");
    private static final String PASS = "mx.uobkh.test; spf=pass smtp.mailfrom=uobkh.test; dkim=pass header.d=uobkh.test;"
            + " dmarc=pass action=none header.from=uobkh.test";

    private final Register register = new Register() {
        @Override
        public Optional<TradingRepresentative> trByEmail(String email) {
            return TR.email().equalsIgnoreCase(email) ? Optional.of(TR) : Optional.empty();
        }

        @Override
        public Optional<Client> clientByAccount(String accountNumber) {
            return Optional.empty();
        }

        @Override
        public List<Client> clientsOfTr(String trCode) {
            return List.of();
        }
    };

    @Test
    void acceptsAnAuthenticatedRegisteredTrInAnAllowedDomain() {
        SenderCheck.Result result = check(List.of("uobkh.test"), List.of(), email("Marcus.Tan@uobkh.test", PASS));

        assertThat(result).isEqualTo(new SenderCheck.Accepted(TR));
    }

    @Test
    void acceptsExchangeOnlineHeadersWithoutAnAuthservId() {
        String exchange = "spf=pass (sender IP is 192.0.2.1) smtp.mailfrom=uobkh.test; dkim=pass (signature was"
                + " verified) header.d=uobkh.test;dmarc=pass action=none header.from=uobkh.test;compauth=pass reason=100";

        assertThat(check(List.of(), List.of(), email("marcus.tan@uobkh.test", exchange)))
                .isEqualTo(new SenderCheck.Accepted(TR));
    }

    @Test
    void setsAsideUnauthenticatedMailWhenAuthenticationIsRequired() {
        assertThat(code(check(List.of(), List.of(), email("marcus.tan@uobkh.test", "mx; spf=fail; dkim=none"))))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
        assertThat(code(check(List.of(), List.of(), email("marcus.tan@uobkh.test")))).isEqualTo("SENDER_NOT_AUTHENTICATED");
    }

    @Test
    void anSpfOrDkimPassAloneDoesNotAuthenticateTheFromAddress() {
        // An attacker's own domain can pass SPF and DKIM; only an aligned DMARC pass says the From address is real.
        assertThat(code(check(List.of(), List.of(), email("marcus.tan@uobkh.test",
                "mx.uobkh.test; spf=pass smtp.mailfrom=attacker.example; dkim=pass header.d=attacker.example"))))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
    }

    @Test
    void aDmarcPassForAnotherDomainDoesNotCount() {
        assertThat(code(check(List.of(), List.of(), email("marcus.tan@uobkh.test",
                "mx.uobkh.test; dmarc=pass header.from=attacker.example"))))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
    }

    @Test
    void ignoresAForgedHeaderBelowTheReceivingServersOwn() {
        // The sender wrote a passing header into the message; the receiving server's own (topmost) header failed.
        assertThat(code(check(List.of(), List.of(), email("marcus.tan@uobkh.test",
                "mx.uobkh.test; spf=fail smtp.mailfrom=attacker.example; dmarc=fail header.from=uobkh.test", PASS))))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
    }

    @Test
    void ignoresAPassThatIsOnlyInAComment() {
        assertThat(code(check(List.of(), List.of(), email("marcus.tan@uobkh.test",
                "mx.uobkh.test; dmarc=fail (was dmarc=pass header.from=uobkh.test) header.from=uobkh.test"))))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
    }

    @Test
    void requiresTheTrustedServersAuthservIdWhenConfigured() {
        assertThat(check(List.of(), List.of("mx.uobkh.test"), email("marcus.tan@uobkh.test", PASS)))
                .isEqualTo(new SenderCheck.Accepted(TR));
        assertThat(code(check(List.of(), List.of("mx.uobkh.test"), email("marcus.tan@uobkh.test",
                PASS.replace("mx.uobkh.test", "mx.attacker.example")))))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
    }

    @Test
    void setsAsideOtherDomainsAndUnregisteredSenders() {
        assertThat(code(checkWithoutAuthentication(List.of("uobkh.test"), email("marcus.tan@other.example"))))
                .isEqualTo("SENDER_DOMAIN_NOT_ALLOWED");
        assertThat(code(checkWithoutAuthentication(List.of(), email("someone@uobkh.test"))))
                .isEqualTo("SENDER_NOT_REGISTERED");
    }

    private static final String TENANT = "10000000-0000-0000-0000-000000000001";
    private static final String STAMPS = "X-MS-Exchange-Organization-AuthAs: Internal\r\n"
            + "X-MS-Exchange-CrossTenant-AuthAs: Internal\r\nX-MS-Exchange-CrossTenant-Id: " + TENANT + "\r\n";

    @org.junit.jupiter.api.Test
    void internalMailIsAuthenticatedByExchangesOwnStampsForThisTenant() {
        // Inside the tenant DMARC is not evaluated: the 100 sample orders all carry dmarc=none and these stamps.
        String none = "spf=none; dkim=none (message not signed) header.d=none; dmarc=none action=none header.from=uobkh.test;";
        assertThat(code(internal(raw(STAMPS), none))).isEqualTo("ACCEPTED");
        assertThat(code(internal(raw(STAMPS.replace(TENANT, "20000000-0000-0000-0000-000000000002")), none)))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
        assertThat(code(internal(raw(STAMPS.replace("CrossTenant-AuthAs: Internal", "CrossTenant-AuthAs: Anonymous")), none)))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
        // A forged copy beside Exchange's own makes two: refused.
        assertThat(code(internal(raw(STAMPS + "X-MS-Exchange-Organization-AuthAs: Internal\r\n"), none)))
                .isEqualTo("SENDER_NOT_AUTHENTICATED");
        // Without a configured tenant the stamps are never trusted.
        assertThat(code(authenticate("", raw(STAMPS), none))).isEqualTo("SENDER_NOT_AUTHENTICATED");
    }

    @org.junit.jupiter.api.Test
    void oneSenderOnlyAndNotOnBehalfOfAnother() {
        assertThat(code(internal(raw(STAMPS).replace("From: Marcus Tan <marcus.tan@uobkh.test>",
                "From: Marcus Tan <marcus.tan@uobkh.test>, other@uobkh.test"), "")))
                .isEqualTo("MULTIPLE_SENDERS");
        assertThat(code(internal(raw(STAMPS + "Sender: assistant@uobkh.test\r\n"), ""))).isEqualTo("SENT_ON_BEHALF");
        assertThat(code(internal(raw(STAMPS + "Sender: marcus.tan@uobkh.test\r\n"), ""))).isEqualTo("ACCEPTED");
    }

    @org.junit.jupiter.api.Test
    void externalMailNeedsCompositeAuthenticationToPassWhenExchangeReportsIt() {
        assertThat(code(authenticate("", "", PASS + "; compauth=pass reason=100"))).isEqualTo("ACCEPTED");
        assertThat(code(authenticate("", "", PASS + "; compauth=fail reason=601"))).isEqualTo("SENDER_NOT_AUTHENTICATED");
    }

    private static String raw(String extraHeaders) {
        return "From: Marcus Tan <marcus.tan@uobkh.test>\r\nTo: orders@uobkh.test\r\nSubject: Order\r\n"
                + "Message-ID: <id@test>\r\n" + extraHeaders + "\r\nbody\r\n";
    }

    private SenderCheck.Result internal(String raw, String authenticationResults) {
        return authenticate(TENANT, raw, authenticationResults);
    }

    private SenderCheck.Result authenticate(String tenant, String raw, String authenticationResults) {
        PifProperties properties = new PifProperties(
                new PifProperties.Intake("orders@uobkh.test", PifProperties.MailboxProvider.NONE, "", 1, 1,
                        true, List.of("uobkh.test"), List.of()),
                null, new PifProperties.Validation(List.of()), null, null, null, null, null);
        InboundEmail email = new InboundEmail("<id@test>", "marcus.tan@uobkh.test", List.of("orders@uobkh.test"),
                "Order", Instant.EPOCH, "body", authenticationResults.isEmpty() ? List.of() : List.of(authenticationResults),
                raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new SenderCheck(register, properties, tenant).authenticate(email)
                .<SenderCheck.Result>map(rejected -> rejected).orElse(new SenderCheck.Accepted(TR));
    }

    private SenderCheck.Result check(List<String> domains, List<String> trustedServers, InboundEmail email) {
        return check(true, domains, trustedServers, email);
    }

    private SenderCheck.Result checkWithoutAuthentication(List<String> domains, InboundEmail email) {
        return check(false, domains, List.of(), email);
    }

    private SenderCheck.Result check(boolean requireAuthentication, List<String> domains, List<String> trustedServers,
                                     InboundEmail email) {
        PifProperties properties = new PifProperties(
                new PifProperties.Intake("orders@uobkh.test", PifProperties.MailboxProvider.NONE, "", 1, 1,
                        requireAuthentication, domains, trustedServers),
                null, new PifProperties.Validation(List.of()), null, null, null, null, null);
        return new SenderCheck(register, properties).check(email);
    }

    private static String code(SenderCheck.Result result) {
        return result instanceof SenderCheck.Rejected rejected ? rejected.code() : "ACCEPTED";
    }

    /** {@code authenticationResults} in message order: the first is the topmost header. */
    private static InboundEmail email(String from, String... authenticationResults) {
        return new InboundEmail("<id@test>", from.toLowerCase(), List.of("orders@uobkh.test"), "Order",
                Instant.EPOCH.plus(Duration.ofDays(1)), "body", List.of(authenticationResults), new byte[0]);
    }
}
