package com.uobkh.notification.delivery;

import com.uobkh.notification.config.NotificationProperties;
import com.uobkh.notification.delivery.EmailTransport.PrimaryNotSentException;
import com.uobkh.notification.delivery.EmailTransport.SendResult;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.AddressException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Background loop that delivers stored rows. Rows are claimed with {@code FOR UPDATE SKIP LOCKED} and a lease, so
 * any number of replicas share the work without double-claiming, and a row held by a crashed worker is
 * reclaimed once its lease expires.
 *
 * <p>A claim is identified by the row's {@code attempts} value, which every claim increments. A worker renews the
 * lease just before sending and makes every later update conditional on {@code status='SENDING'} and its own
 * {@code attempts}, so a worker whose row was reclaimed neither sends it nor records anything for it.
 *
 * <p>Delivery is at-least-once: if a worker crashes after the provider accepted a message but before recording it,
 * the lease expires and the message is sent again. Neither SMTP nor SES offers an idempotency key, so this window
 * cannot be closed.
 */
@Component
public class DeliveryDispatcher {
    private static final Logger log = LoggerFactory.getLogger(DeliveryDispatcher.class);
    private static final int MAX_ERROR_LENGTH = 1000;
    private static final int RECORD_SENT_ATTEMPTS = 3;
    private static final Duration RECORD_SENT_RETRY_DELAY = Duration.ofMillis(500);

    private final DeliveryRepository repository;
    private final EmailSender sender;
    private final NotificationProperties.Delivery settings;
    private final Clock clock;

    public DeliveryDispatcher(DeliveryRepository repository, EmailSender sender, NotificationProperties properties,
                              Clock clock) {
        this.repository = repository;
        this.sender = sender;
        this.settings = properties.delivery();
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${notification.delivery.poll-interval-ms:2000}")
    public void dispatchDue() {
        failExhaustedLeases();
        claim().forEach(this::deliver);
    }

    /**
     * Fails rows whose worker stopped while sending on their last allowed attempt, instead of reclaiming them
     * forever. Whether that last attempt reached the recipient is unknown.
     */
    void failExhaustedLeases() {
        int failed = repository.failExhaustedLeases(clock.instant(), settings.maxAttempts(),
                "Lease expired on the last attempt: the worker stopped while sending, so the outcome is unknown");
        if (failed > 0) log.warn("Failed {} delivery(ies) whose worker stopped on their last attempt", failed);
    }

    public List<ClaimedDelivery> claim() {
        Instant now = clock.instant();
        return repository.claim(now, now.plus(settings.lease()), settings.maxAttempts(), settings.batchSize());
    }

    public void deliver(ClaimedDelivery delivery) {
        Instant now = clock.instant();
        if (!repository.renewLease(delivery, now, now.plus(settings.lease()))) {
            log.info("Delivery {} of notification {} was reclaimed by another worker; not sending it",
                    delivery.id(), delivery.notificationId());
            return;
        }
        SendResult result;
        try {
            result = sender.send(delivery, repository.pendingCopies(delivery.id()));
        } catch (PrimaryNotSentException exception) {
            recordCopies(delivery, exception.acceptedCopies(), exception.refusedCopies());
            recordFailure(delivery, exception, exception.permanent());
            return;
        } catch (RuntimeException exception) {
            recordFailure(delivery, exception, isPermanent(exception));
            return;
        }
        recordSent(delivery, result);
    }

    /**
     * Records the email as sent, with its copies sent or rejected, in one statement. The email has already left,
     * so a database error here is retried rather than treated as a send failure.
     */
    private void recordSent(ClaimedDelivery delivery, SendResult result) {
        if (!result.rejectedCopies().isEmpty()) {
            log.warn("Delivery {} of notification {} was sent, but the SMTP server rejected copies to {}",
                    delivery.id(), delivery.notificationId(), result.rejectedCopies());
        }
        for (int attempt = 1; ; attempt++) {
            try {
                repository.markSent(delivery, result.providerMessageId(), result.rejectedCopies(), clock.instant());
                return;
            } catch (DataAccessException exception) {
                if (attempt == RECORD_SENT_ATTEMPTS) {
                    log.error("Delivery {} of notification {} was sent but could not be recorded; it will be sent "
                            + "again when its lease expires", delivery.id(), delivery.notificationId(), exception);
                    return;
                }
                log.warn("Could not record delivery {} as sent (attempt {}), retrying", delivery.id(), attempt);
                pause();
            }
        }
    }

    /** Copies the server accepted or refused although the primary recipient did not get the email. */
    private void recordCopies(ClaimedDelivery delivery, List<String> accepted, List<String> refused) {
        if (accepted.isEmpty() && refused.isEmpty()) return;
        repository.markCopies(delivery, accepted, refused);
    }

    private void recordFailure(ClaimedDelivery delivery, RuntimeException exception, boolean permanent) {
        Instant now = clock.instant();
        boolean exhausted = delivery.attempts() >= settings.maxAttempts();
        String error = truncate(exception.getClass().getSimpleName() + ": " + exception.getMessage());
        if (permanent || exhausted) {
            log.warn("Delivery {} of notification {} failed permanently after {} attempt(s): {}",
                    delivery.id(), delivery.notificationId(), delivery.attempts(), error);
            repository.markFailed(delivery, error, now);
        } else {
            Instant next = now.plus(Backoff.after(delivery.attempts(), settings.initialBackoff(), settings.maxBackoff()));
            log.info("Delivery {} of notification {} failed (attempt {}), retrying at {}: {}",
                    delivery.id(), delivery.notificationId(), delivery.attempts(), next, error);
            repository.reschedule(delivery, next, error, now);
        }
    }

    /** Errors that no retry can fix: a malformed message or an address the server rejected outright. */
    static boolean isPermanent(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof PrimaryNotSentException primary) {
                return primary.permanent();
            }
            if (cause instanceof MailParseException || cause instanceof MailPreparationException
                    || cause instanceof AddressException) {
                return true;
            }
            if (cause instanceof SendFailedException failed
                    && failed.getInvalidAddresses() != null && failed.getInvalidAddresses().length > 0) {
                return true;
            }
            // JavaMailSenderImpl reports SMTP failures per message, not as the cause.
            if (cause instanceof MailSendException send
                    && Arrays.stream(send.getMessageExceptions()).anyMatch(DeliveryDispatcher::isPermanent)) {
                return true;
            }
        }
        return false;
    }

    private static void pause() {
        try {
            Thread.sleep(RECORD_SENT_RETRY_DELAY);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private String truncate(String value) {
        return value.length() > MAX_ERROR_LENGTH ? value.substring(0, MAX_ERROR_LENGTH) : value;
    }
}
