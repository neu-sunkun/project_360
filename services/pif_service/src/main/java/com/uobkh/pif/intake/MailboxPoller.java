package com.uobkh.pif.intake;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.workflow.CaseStarter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads the order mailbox on a fixed delay. Each message is stored (and its order created) before it is marked
 * read, and a Message-ID is processed once, so a crash or a second replica only causes a harmless re-read.
 */
@Component
@ConditionalOnExpression("'${pif.intake.provider:NONE}' == 'MAILPIT'")
public class MailboxPoller {
    private static final Logger log = LoggerFactory.getLogger(MailboxPoller.class);

    private final OrderMailbox mailbox;
    private final EmailParser parser;
    private final IntakeRecorder recorder;
    private final CaseStarter caseStarter;
    private final int batchSize;

    MailboxPoller(OrderMailbox mailbox, EmailParser parser, IntakeRecorder recorder, CaseStarter caseStarter,
                  PifProperties properties) {
        this.mailbox = mailbox;
        this.parser = parser;
        this.recorder = recorder;
        this.caseStarter = caseStarter;
        this.batchSize = properties.intake().batchSize();
    }

    @Scheduled(fixedDelayString = "${pif.intake.poll-interval-ms:10000}")
    public void poll() {
        for (String reference : mailbox.unread(batchSize)) {
            try {
                Optional<UUID> order = recorder.record(parser.parse(mailbox.raw(reference)), reference);
                mailbox.markRead(reference);
                order.ifPresent(caseStarter::start);
            } catch (DuplicateKeyException alreadyRead) {
                mailbox.markRead(reference);
            } catch (EmailParser.UnreadableEmailException unreadable) {
                // Set aside: it stays in the mailbox for a person to look at, but is not retried on every poll.
                log.error("Order mailbox message {} is not a readable email; marked read and set aside", reference,
                        unreadable);
                mailbox.markRead(reference);
            } catch (RuntimeException exception) {
                log.warn("Order mailbox message {} was not processed; it will be retried", reference, exception);
            }
        }
    }
}
