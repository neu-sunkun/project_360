package com.uobkh.workflowplatform.externaltask;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExternalTaskDispatcherTest {
    private final ExternalTaskOutboxRepository repository = mock(ExternalTaskOutboxRepository.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final ExternalTaskDispatcher dispatcher =
            new ExternalTaskDispatcher(repository, rabbit, "workflow.tasks", "workflow-service", 1, 20, 10);
    private final ExternalTaskOutboxRepository.OutboxMessage request =
            new ExternalTaskOutboxRepository.OutboxMessage(UUID.randomUUID(), "pif.send-order", "{\"x\":1}", 0);

    /** The broker's answer to the next send: a confirm, optionally after returning the message as unroutable. */
    private void brokerAnswers(boolean ack, boolean returned) {
        doAnswer(invocation -> {
            Message message = invocation.getArgument(2);
            CorrelationData correlation = invocation.getArgument(3);
            if (returned) correlation.setReturned(new ReturnedMessage(message, 312, "NO_ROUTE", "workflow.tasks", "pif.send-order"));
            correlation.getFuture().complete(new CorrelationData.Confirm(ack, ack ? null : "nack"));
            return null;
        }).when(rabbit).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }

    @Test
    void publishesToTheTopicAsThisUserAndMarksTheRequestOnceConfirmed() {
        when(repository.claim(20, 10)).thenReturn(List.of(request));
        brokerAnswers(true, false);

        dispatcher.dispatch();

        verify(rabbit).send(eq("workflow.tasks"), eq("pif.send-order"), any(Message.class), any(CorrelationData.class));
        verify(repository).markPublished(request.id());
    }

    @Test
    void retriesARequestTheBrokerRefusedOrCouldNotRoute() {
        when(repository.claim(20, 10)).thenReturn(List.of(request));
        brokerAnswers(false, false);
        dispatcher.dispatch();
        brokerAnswers(true, true);
        dispatcher.dispatch();

        verify(repository, never()).markPublished(any());
        verify(repository, org.mockito.Mockito.times(2)).markPublishFailed(eq(request), anyInt(), anyString());
    }

    @Test
    void theRequestCarriesItsIdTypeAndProducer() {
        brokerAnswers(true, false);
        org.mockito.ArgumentCaptor<Message> sent = org.mockito.ArgumentCaptor.forClass(Message.class);

        dispatcher.publish(request);

        verify(rabbit).send(anyString(), anyString(), sent.capture(), any(CorrelationData.class));
        var properties = sent.getValue().getMessageProperties();
        assertThat(properties.getMessageId()).isEqualTo(request.id().toString());
        assertThat(properties.getUserId()).isEqualTo("workflow-service");
        assertThat(properties.getType()).isEqualTo("workflow.task.v1");
    }
}
