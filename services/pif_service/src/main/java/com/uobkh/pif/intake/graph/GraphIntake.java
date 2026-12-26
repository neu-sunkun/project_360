package com.uobkh.pif.intake.graph;

import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.intake.AutomaticMail;
import com.uobkh.pif.intake.EmailParser;
import com.uobkh.pif.intake.EntraSenderCheck;
import com.uobkh.pif.intake.InboundEmail;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.intake.SenderCheck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * One fetched Graph message through the gates before Bedrock: automatic mail is set aside, then the sender must pass
 * {@link SenderCheck#authenticate} and pass the configured Entra identity/status gate. The {@link Directory} then
 * supplies optional TR/EAM dealer codes for ownership; it is not an intake eligibility gate. The verdict is stored either way;
 * an accepted email waits for extraction. A directory that cannot answer throws, so the event is retried rather than
 * the email rejected. Only codes and counts are logged, never addresses or content.
 */
@Component
public class GraphIntake {
    private static final Logger log = LoggerFactory.getLogger(GraphIntake.class);

    private final EmailParser parser;
    private final SenderCheck senderCheck;
    private final EntraSenderCheck entraSenderCheck;
    private final Directory directory;
    private final InboundEmailRepository emails;
    private final JsonMapper json;
    private final Clock clock;

    public GraphIntake(EmailParser parser, SenderCheck senderCheck, EntraSenderCheck entraSenderCheck,
                       Directory directory, InboundEmailRepository emails,
                       JsonMapper json, Clock clock) {
        this.parser = parser;
        this.senderCheck = senderCheck;
        this.entraSenderCheck = entraSenderCheck;
        this.directory = directory;
        this.emails = emails;
        this.json = json;
        this.clock = clock;
    }

    /** Stores the message's verdict and returns its inbound_email id. */
    public long process(String graphMessageId, byte[] mime) {
        return process(graphMessageId, mime, null);
    }

    /**
     * Stores a message's verdict using an optional stable storage key. The manual upload path supplies a
     * {@code manual:<sha256>} key so a replay of the same bytes is idempotent even when the MIME has a Message-ID.
     */
    public long process(String graphMessageId, byte[] mime, String messageIdOverride) {
        InboundEmail email = parser.parse(mime);
        if (messageIdOverride != null && !messageIdOverride.isBlank()) {
            email = new InboundEmail(messageIdOverride, email.from(), email.to(), email.subject(), email.receivedAt(),
                    email.textBody(), email.authenticationResults(), email.raw());
        }
        String automatic = AutomaticMail.reason(email.raw());
        if (automatic != null) return reject(email, graphMessageId, "AUTOMATIC_MAIL", automatic);
        Optional<SenderCheck.Rejected> rejected = senderCheck.authenticate(email);
        if (rejected.isPresent()) return reject(email, graphMessageId, rejected.get().code(), rejected.get().reason());
        Optional<SenderCheck.Rejected> directoryRejection = entraSenderCheck.check(email.from());
        if (directoryRejection.isPresent()) {
            return reject(email, graphMessageId, directoryRejection.get().code(), directoryRejection.get().reason());
        }
        List<String> codes = directory.dealersByEmail(email.from()).stream().filter(Directory.Dealer::active)
                .map(Directory.Dealer::code).distinct().toList();
        long id = emails.insertGraph(email, graphMessageId, "ACCEPTED", null, null, json.writeValueAsString(codes),
                clock.instant());
        log.info("Mailbox email {} accepted with {} sender dealer code(s); waiting for extraction", id, codes.size());
        return id;
    }

    private long reject(InboundEmail email, String graphMessageId, String code, String reason) {
        long id = emails.insertGraph(email, graphMessageId, "REJECTED", code, reason, null, clock.instant());
        log.info("Mailbox email {} set aside: {}", id, code);
        return id;
    }
}
