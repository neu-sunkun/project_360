package com.uobkh.workflowplatform.externaltask;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExternalTaskResultListenerTest {
    private final ExternalTaskResults results = mock(ExternalTaskResults.class);
    private final ExternalTaskResultListener listener =
            new ExternalTaskResultListener(results, new ObjectMapper(), "pif-service=pif., other=other.");

    private static Message message(String user, String body) {
        MessageProperties properties = new MessageProperties();
        properties.setReceivedUserId(user);
        return new Message(body.getBytes(StandardCharsets.UTF_8), properties);
    }

    private static String result(String topic) {
        return """
                {"requestId":"r1","taskId":"e1","topic":"%s","outcome":"COMPLETED",
                 "variables":{"pifSendOutcome":"SENT"},"completedAt":"2026-11-02T03:00:00Z"}""".formatted(topic);
    }

    @Test
    void appliesAResultFromItsProducerWithinItsTopicPrefix() {
        when(results.apply(any())).thenReturn(ExternalTaskResults.Applied.CONTINUED);

        listener.onMessage(message("pif-service", result("pif.send-order")));

        verify(results).apply(new ExternalTaskMessages.TaskResult("r1", "e1", "pif.send-order", "COMPLETED",
                Map.of("pifSendOutcome", "SENT"), "2026-11-02T03:00:00Z"));
    }

    @Test
    void passesAFailedResultWithItsErrorToTheWaitingStep() {
        when(results.apply(any())).thenReturn(ExternalTaskResults.Applied.FAILED);

        listener.onMessage(message("pif-service", """
                {"requestId":"r1","taskId":"e1","topic":"pif.send-order","outcome":"FAILED",
                 "errorCode":"ORDER_LOCKED","errorMessage":"Locked by an amendment"}"""));

        verify(results).apply(new ExternalTaskMessages.TaskResult("r1", "e1", "pif.send-order", "FAILED", Map.of(),
                null, "ORDER_LOCKED", "Locked by an amendment"));
    }

    @Test
    void deadLettersUnknownProducersForeignTopicsAndMalformedResults() {
        assertThatThrownBy(() -> listener.onMessage(message("stranger", result("pif.send-order"))))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class).hasMessageContaining("UNKNOWN_PRODUCER");
        assertThatThrownBy(() -> listener.onMessage(message(null, result("pif.send-order"))))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        // A producer can only answer its own topics.
        assertThatThrownBy(() -> listener.onMessage(message("other", result("pif.send-order"))))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class).hasMessageContaining("TOPIC_NOT_ALLOWED");
        assertThatThrownBy(() -> listener.onMessage(message("pif-service", "not json")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class).hasMessageContaining("Malformed");
        assertThatThrownBy(() -> listener.onMessage(message("pif-service",
                "{\"requestId\":\"r1\",\"topic\":\"pif.send-order\",\"outcome\":\"COMPLETED\"}")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class).hasMessageContaining("taskId");
        verify(results, never()).apply(any());
    }

    @Test
    void deadLettersAResultTheStepCanNeverTake() {
        when(results.apply(any())).thenThrow(new ExternalTaskResults.InvalidResultException("wrong topic"));

        assertThatThrownBy(() -> listener.onMessage(message("pif-service", result("pif.send-order"))))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class).hasMessageContaining("wrong topic");
    }

    @Test
    void readsProducerPrefixPairs() {
        assertThat(ExternalTaskResultListener.producers(" pif-service = pif. , broken, x=noDot, =pif. "))
                .containsExactly(Map.entry("pif-service", "pif."));
    }
}
