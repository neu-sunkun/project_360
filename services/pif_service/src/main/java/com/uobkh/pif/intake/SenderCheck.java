package com.uobkh.pif.intake;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.intake.graph.GraphProperties;
import com.uobkh.pif.register.Register;
import com.uobkh.pif.register.Register.TradingRepresentative;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.InternetHeaders;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides whether an inbound email may be processed at all: it must come from one authenticated sender, not sent on
 * someone else's behalf, in an allowed domain. {@link #check} also requires a registered TR (the Mailpit path); Graph
 * intake asks the directory instead, after {@link #authenticate}. Anything else is set aside without extraction or a
 * case.
 *
 * <p>The sender is authenticated by what the receiving mail server stamped, never by what the sender wrote:
 * <ul>
 *   <li><b>Internal mail</b> (TRs are in the bank's Microsoft 365 tenant): Exchange Online marks a message its own
 *   tenant accepted from an authenticated mailbox with {@code X-MS-Exchange-Organization-AuthAs: Internal},
 *   {@code X-MS-Exchange-CrossTenant-AuthAs: Internal} and {@code X-MS-Exchange-CrossTenant-Id: <tenant>}. Each must
 *   appear exactly once: a forged copy beside Exchange's own makes two, and is refused. All 100 sample orders carry
 *   these, with {@code dmarc=none} (DMARC is not evaluated inside the tenant).</li>
 *   <li><b>External mail</b>: only the topmost {@code Authentication-Results} header is trusted (the receiving server
 *   adds it last, above anything the sender wrote). It must show {@code dmarc=pass} for {@code header.from} equal to
 *   the From domain, and {@code compauth=pass} when Exchange reports composite authentication.</li>
 * </ul>
 */
@Component
public class SenderCheck {
    private static final Pattern COMMENT = Pattern.compile("\\([^()]*\\)");
    private static final Pattern DMARC = Pattern.compile("(?:^|[\\s;])dmarc\\s*=\\s*([a-z]+)([^;]*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPAUTH = Pattern.compile("(?:^|[\\s;])compauth\\s*=\\s*([a-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEADER_FROM = Pattern.compile("\\bheader\\.from\\s*=\\s*\"?([^\\s;\"]+)",
            Pattern.CASE_INSENSITIVE);

    private final Register register;
    private final PifProperties.Intake settings;
    // The bank's Microsoft 365 tenant; blank: internal stamps are never trusted (local, Mailpit).
    private final String tenantId;

    public SenderCheck(Register register, PifProperties properties) {
        this(register, properties, "");
    }

    @Autowired
    public SenderCheck(Register register, PifProperties properties, GraphProperties graph) {
        this(register, properties, graph.tenantId());
    }

    SenderCheck(Register register, PifProperties properties, String tenantId) {
        this.register = register;
        this.settings = properties.intake();
        this.tenantId = tenantId == null ? "" : tenantId.strip().toLowerCase(Locale.ROOT);
    }

    /** The Mailpit path: authenticated, then a TR in the local register. */
    public Result check(InboundEmail email) {
        Optional<Rejected> rejected = authenticate(email);
        if (rejected.isPresent()) return rejected.get();
        String from = email.from().toLowerCase(Locale.ROOT);
        return register.trByEmail(from)
                .<Result>map(Accepted::new)
                .orElseGet(() -> new Rejected("SENDER_NOT_REGISTERED",
                        "The sender is not a registered trading representative"));
    }

    /** One sender, in an allowed domain, authenticated by the receiving server; empty when it may be processed. */
    public Optional<Rejected> authenticate(InboundEmail email) {
        String from = email.from() == null ? "" : email.from().toLowerCase(Locale.ROOT);
        if (from.isBlank()) return Optional.of(new Rejected("NO_SENDER", "The email has no sender address"));
        InternetHeaders headers = headers(email.raw());
        String[] fromHeaders = headers == null ? null : headers.getHeader("From");
        if (fromHeaders != null && (fromHeaders.length > 1 || addresses(fromHeaders[0]).size() > 1)) {
            return Optional.of(new Rejected("MULTIPLE_SENDERS", "The email must have exactly one From address"));
        }
        String[] sender = headers == null ? null : headers.getHeader("Sender");
        if (sender != null && (sender.length > 1 || addresses(sender[0]).stream().noneMatch(from::equalsIgnoreCase))) {
            return Optional.of(new Rejected("SENT_ON_BEHALF",
                    "The email was sent by one mailbox on behalf of another; the TR must send it from their own"));
        }
        List<String> domains = settings.allowedSenderDomains().stream()
                .map(domain -> domain.strip().toLowerCase(Locale.ROOT)).filter(domain -> !domain.isEmpty()).toList();
        if (!domains.isEmpty() && domains.stream().noneMatch(domain -> from.endsWith("@" + domain))) {
            return Optional.of(new Rejected("SENDER_DOMAIN_NOT_ALLOWED", "The sender's domain is not accepted for orders"));
        }
        if (settings.requireAuthenticatedSender() && !internal(headers)
                && !externallyAuthenticated(email.authenticationResults(), domain(from))) {
            return Optional.of(new Rejected("SENDER_NOT_AUTHENTICATED",
                    "The sender could not be authenticated (no internal Exchange stamp for this tenant, and no DMARC "
                            + "pass for the From domain)"));
        }
        return Optional.empty();
    }

    /** Exchange's internal-authentication stamps, each exactly once, for this tenant. */
    private boolean internal(InternetHeaders headers) {
        if (tenantId.isEmpty() || headers == null) return false;
        return single(headers, "X-MS-Exchange-Organization-AuthAs").filter("internal"::equals).isPresent()
                && single(headers, "X-MS-Exchange-CrossTenant-AuthAs").filter("internal"::equals).isPresent()
                && single(headers, "X-MS-Exchange-CrossTenant-Id").filter(tenantId::equals).isPresent();
    }

    private static Optional<String> single(InternetHeaders headers, String name) {
        String[] values = headers.getHeader(name);
        if (values == null || values.length != 1) return Optional.empty();
        return Optional.of(values[0].strip().toLowerCase(Locale.ROOT));
    }

    private boolean externallyAuthenticated(List<String> headers, String fromDomain) {
        if (headers.isEmpty() || fromDomain.isEmpty()) return false;
        String topmost = COMMENT.matcher(headers.getFirst()).replaceAll(" ");
        if (!trustedServer(topmost)) return false;
        Matcher compauth = COMPAUTH.matcher(topmost);
        if (compauth.find() && !"pass".equalsIgnoreCase(compauth.group(1))) return false;
        Matcher dmarc = DMARC.matcher(topmost);
        while (dmarc.find()) {
            if (!"pass".equalsIgnoreCase(dmarc.group(1))) continue;
            Matcher headerFrom = HEADER_FROM.matcher(dmarc.group(2));
            if (headerFrom.find() && fromDomain.equals(headerFrom.group(1).toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** With trusted servers configured, the header's authserv-id (its first element, before any ';') must match. */
    private boolean trustedServer(String header) {
        List<String> trusted = settings.trustedAuthenticationServers().stream()
                .map(server -> server.strip().toLowerCase(Locale.ROOT)).filter(server -> !server.isEmpty()).toList();
        if (trusted.isEmpty()) return true;
        String first = header.split(";", 2)[0].strip();
        if (first.contains("=")) return false; // no authserv-id at all
        String authservId = first.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        return trusted.contains(authservId);
    }

    // The message's top-level header block; null when there is none to read (a test email with no raw MIME).
    private static InternetHeaders headers(byte[] raw) {
        if (raw == null || raw.length == 0) return null;
        try {
            return new InternetHeaders(new ByteArrayInputStream(raw));
        } catch (MessagingException unreadable) {
            return null;
        }
    }

    private static List<String> addresses(String header) {
        try {
            return Arrays.stream(InternetAddress.parseHeader(header, false)).map(InternetAddress::getAddress)
                    .filter(address -> address != null && !address.isBlank()).toList();
        } catch (AddressException unparseable) {
            return List.of(header, header); // unparseable From/Sender: treat as not one clear address
        }
    }

    private static String domain(String address) {
        int at = address.lastIndexOf('@');
        return Optional.of(at).filter(index -> index > 0 && index < address.length() - 1)
                .map(index -> address.substring(index + 1)).orElse("");
    }

    public sealed interface Result permits Accepted, Rejected { }

    public record Accepted(TradingRepresentative tr) implements Result { }

    public record Rejected(String code, String reason) implements Result { }
}
