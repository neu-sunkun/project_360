package com.uobkh.pif.workflow;

import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.workflow.TaskMessages.TaskRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes {@code workflow.task.v1} requests from the {@code pif.tasks} queue. Only Workflow Service may ask, as
 * proven by the broker-validated user_id. Malformed or untrusted messages go directly to the dead-letter queue.
 * Correlated permanent failures are answered FAILED by the handler. Transient exceptions requeue the request,
 * bounded by the quorum queue's delivery limit.
 */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="pif.workers.enabled",havingValue="true",matchIfMissing=true)
class TaskRequestListener {
    private static final Logger log = LoggerFactory.getLogger(TaskRequestListener.class);

    private final TaskHandler handler;
    private final JsonMapper json;
    private final String producer;

    TaskRequestListener(TaskHandler handler, JsonMapper json, PifProperties properties) {
        this.handler = handler;
        this.json = json;
        this.producer = properties.messaging().taskProducer();
    }

    @RabbitListener(queues = "${pif.messaging.task-queue:pif.tasks}")
    public void onMessage(Message message) {
        String user = message.getMessageProperties().getReceivedUserId();
        if (!producer.equals(user)) {
            log.warn("Rejecting a task request from '{}' to the dead-letter queue", user);
            throw new AmqpRejectAndDontRequeueException("UNKNOWN_PRODUCER: '" + user + "' may not send PIF tasks");
        }
        TaskRequest request;
        try {
            request = json.readValue(message.getBody(), TaskRequest.class);
        } catch (JacksonException exception) {
            throw new AmqpRejectAndDontRequeueException("Malformed task request", exception);
        }
        if (blank(request.requestId()) || blank(request.taskId()) || blank(request.topic())) {
            throw new AmqpRejectAndDontRequeueException("Task request needs requestId, taskId and topic");
        }
        handler.handle(request);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
