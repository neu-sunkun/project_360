package com.uobkh.notification.delivery;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Optional;

/**
 * Records one SES event against the delivery SES sent, in one transaction: the event row first, keyed so a duplicate
 * inserts nothing, then the delivery's outcome when the event is about its primary recipient. Events about CC/BCC
 * copies are kept in the event history only. Running on every replica at once is safe.
 */
@Component
public class SesEventRecorder {
    public enum Result {
        RECORDED,
        /** Seen before: nothing changed. */
        DUPLICATE,
        /** No delivery has this SES message ID (yet): leave the message on the queue to try again. */
        UNMATCHED
    }

    private final DeliveryEventRepository repository;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public SesEventRecorder(DeliveryEventRepository repository, TransactionTemplate transactions, Clock clock) {
        this.repository = repository;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Result record(SesEvent event) {
        return transactions.execute(status -> {
            Optional<DeliveryEventRepository.Target> target = repository.target(event.messageId());
            if (target.isEmpty()) return Result.UNMATCHED;
            long deliveryId = target.get().deliveryId();
            if (!repository.insert(event, deliveryId, clock.instant())) return Result.DUPLICATE;
            boolean primary = event.recipient() == null || event.recipient().equalsIgnoreCase(target.get().address());
            if (primary) {
                repository.raiseOutcome(deliveryId, outcome(event.type()), event.detail(), event.occurredAt(),
                        clock.instant());
            }
            return Result.RECORDED;
        });
    }

    static String outcome(SesEvent.Type type) {
        return switch (type) {
            case DELIVERY -> "DELIVERED";
            case DELIVERY_DELAY -> "DELAYED";
            case BOUNCE -> "BOUNCED";
            case REJECT -> "REJECTED";
            case COMPLAINT -> "COMPLAINED";
        };
    }
}
