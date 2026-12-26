package com.uobkh.notification.intake;

import com.uobkh.notification.intake.NotificationDtos.NotificationCommand;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Records status for validated producer-owned commands, without payloads or broker consumption. */
@Service
public class NotificationIntakeOutcomes {
    private final NotificationIntakeOutcomeRepository repository;
    private final Clock clock;

    public NotificationIntakeOutcomes(NotificationIntakeOutcomeRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public void record(NotificationCommand command, boolean accepted) {
        repository.record(command.notificationId(), RequestHash.of(command), command.correlation().source(),
                accepted ? "ACCEPTED" : "REJECTED", clock.instant());
    }
}
