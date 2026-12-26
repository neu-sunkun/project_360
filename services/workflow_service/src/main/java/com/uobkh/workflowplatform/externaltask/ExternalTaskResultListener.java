package com.uobkh.workflowplatform.externaltask;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Consumes {@code workflow.task-result.v1} from workflow.task-results.v1. The sender is the broker-validated user_id,
 * and each worker may only answer topics under its explicitly configured prefix (external-tasks.producers,
 * {@code user=prefix} pairs). An empty map is fail-closed. A result that can never apply goes to the dead-letter
 * queue; a stale one is acknowledged.
 */
@Component
@ConditionalOnExpression(ExternalTaskMessaging.ENABLED)
public class ExternalTaskResultListener {
    private static final Logger log = LoggerFactory.getLogger(ExternalTaskResultListener.class);

    private final ExternalTaskResults results;
    private final ObjectMapper objectMapper;
    private final Map<String, String> producers;

    public ExternalTaskResultListener(ExternalTaskResults results, ObjectMapper objectMapper,
                                      @Value("${external-tasks.producers:}") String producers) {
        this.results = results;
        this.objectMapper = objectMapper;
        this.producers = producers(producers);
    }

    @RabbitListener(queues = "${external-tasks.result-queue:workflow.task-results.v1}")
    public void onMessage(Message message) {
        String user = message.getMessageProperties().getReceivedUserId();
        String prefix = user == null ? null : producers.get(user);
        if (prefix == null) {
            log.warn("Rejecting an external task result from '{}' to the dead-letter queue", user);
            throw new AmqpRejectAndDontRequeueException("UNKNOWN_PRODUCER: '" + user + "' may not send task results");
        }
        ExternalTaskMessages.TaskResult result;
        try {
            result = objectMapper.readValue(message.getBody(), ExternalTaskMessages.TaskResult.class);
        } catch (Exception exception) {
            throw new AmqpRejectAndDontRequeueException("Malformed task result", exception);
        }
        if (blank(result.requestId()) || blank(result.taskId()) || blank(result.topic())) {
            throw new AmqpRejectAndDontRequeueException("A task result needs requestId, taskId and topic");
        }
        if (!result.topic().startsWith(prefix)) {
            log.warn("Rejecting {}'s result for topic {}: outside its prefix {}", user, result.topic(), prefix);
            throw new AmqpRejectAndDontRequeueException("TOPIC_NOT_ALLOWED: " + result.topic());
        }
        try {
            ExternalTaskResults.Applied applied = results.apply(result);
            log.info("External task result {} for {}: {}", result.requestId(), result.topic(), applied);
        } catch (ExternalTaskResults.InvalidResultException invalid) {
            log.warn("Rejecting task result {} to the dead-letter queue: {}", result.requestId(), invalid.getMessage());
            throw new AmqpRejectAndDontRequeueException(invalid.getMessage(), invalid);
        }
    }

    /** {@code pif-service=pif.,other-service=other.} → {pif-service: pif., other-service: other.} */
    static Map<String, String> producers(String pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String pair : pairs.split(",")) {
            int equals = pair.indexOf('=');
            if (equals <= 0) continue;
            String user = pair.substring(0, equals).strip();
            String prefix = pair.substring(equals + 1).strip();
            if (!user.isEmpty() && prefix.endsWith(".") && prefix.length() > 1) map.put(user, prefix);
        }
        return Map.copyOf(map);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
