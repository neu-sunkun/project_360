package com.uobkh.notification.messaging;

import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.intake.NotificationDtos.IntakeChannel;
import com.uobkh.notification.intake.NotificationDtos.NotificationCommand;
import com.uobkh.notification.intake.NotificationIntakeService;
import com.uobkh.notification.intake.NotificationIntakeOutcomes;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Consumer for {@code notification.send.v1}. The message is acknowledged only after the command is
 * committed to the send log, so a crash before commit causes redelivery, never loss. Duplicate deliveries of the
 * same command are absorbed by notificationId idempotency. Commands that can never succeed (unknown publisher,
 * malformed, unknown template or group, conflicting reuse of a notificationId) are rejected to the dead-letter
 * queue.
 *
 * <p>Only registered producers are accepted, identified by the broker-validated {@code user_id}; the command's
 * {@code correlation.source} must be that producer's key and its notificationId must start with {@code <key>:}.
 */
@Component
public class NotificationCommandListener {
    private static final Logger log = LoggerFactory.getLogger(NotificationCommandListener.class);

    private final NotificationIntakeService intake;
    private final ProducerIdentity identity;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final NotificationIntakeOutcomes outcomes;

    public NotificationCommandListener(NotificationIntakeService intake, ProducerIdentity identity,
                                       JsonMapper jsonMapper, Validator validator, NotificationIntakeOutcomes outcomes) {
        this.intake = intake;
        this.identity = identity;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.outcomes = outcomes;
    }

    @RabbitListener(queues = "${notification.messaging.send-queue:notification.send.v1}")
    public void onMessage(Message message) {
        String user = identity.originalUser(message.getMessageProperties());
        String producer = identity.producerKey(user);
        if (producer == null) {
            throw new AmqpRejectAndDontRequeueException("UNKNOWN_PRODUCER: registered broker publisher required");
        }
        NotificationCommand command = parse(message);
        requireOwnedBy(command, producer);
        try {
            intake.accept(command, IntakeChannel.AMQP, command.correlation().source());
            outcomes.record(command, true);
        } catch (ApiException exception) {
            if (exception.status().is4xxClientError()) {
                // Commit safe status before broker rejection; a persistence outage causes bounded retry.
                outcomes.record(command, false);
                throw new AmqpRejectAndDontRequeueException(exception.code() + ": " + exception.getMessage(), exception);
            }
            throw exception;
        }
    }

    private void requireOwnedBy(NotificationCommand command, String producer) {
        String problem = !producer.equals(command.correlation().source())
                ? "correlation.source is '" + command.correlation().source() + "'"
                : !command.notificationId().startsWith(producer + ":")
                ? "notificationId does not start with '" + producer + ":'"
                : null;
        if (problem != null) {
            log.warn("Rejecting notification {} from producer {} to the dead-letter queue: {}",
                    command.notificationId(), producer, problem);
            throw new AmqpRejectAndDontRequeueException(
                    "PRODUCER_MISMATCH: message from producer '" + producer + "', but " + problem);
        }
    }

    private NotificationCommand parse(Message message) {
        NotificationCommand command;
        try {
            command = jsonMapper.readValue(message.getBody(), NotificationCommand.class);
        } catch (JacksonException exception) {
            throw new AmqpRejectAndDontRequeueException("Malformed notification command", exception);
        }
        Set<ConstraintViolation<NotificationCommand>> violations = validator.validate(command);
        if (!violations.isEmpty()) {
            String details = violations.stream()
                    .map(violation -> violation.getPropertyPath() + " " + violation.getMessage())
                    .sorted().collect(Collectors.joining("; "));
            throw new AmqpRejectAndDontRequeueException("Invalid notification command: " + details);
        }
        return command;
    }
}
