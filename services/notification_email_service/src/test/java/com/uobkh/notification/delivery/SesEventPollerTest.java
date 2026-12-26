package com.uobkh.notification.delivery;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchResponse;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchResultEntry;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import tools.jackson.databind.json.JsonMapper;

import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SesEventPollerTest {
    private static final String QUEUE = "https://sqs.ap-southeast-1.amazonaws.com/000000000000/notification-ses-events";

    private final SqsClient sqs = mock(SqsClient.class);
    private final SesEventRecorder recorder = mock(SesEventRecorder.class);
    private final SesEventPoller poller = new SesEventPoller(sqs, QUEUE, recorder, JsonMapper.builder().build());

    private static Message message(String id, String body) {
        return Message.builder().messageId(id).receiptHandle("rh-" + id).body(body).build();
    }

    @SuppressWarnings("unchecked")
    private void queueHolds(Message... messages) {
        when(sqs.receiveMessage(any(Consumer.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(messages).build());
        when(sqs.deleteMessageBatch(any(Consumer.class))).thenAnswer(invocation -> {
            DeleteMessageBatchRequest.Builder builder = DeleteMessageBatchRequest.builder();
            ((Consumer<DeleteMessageBatchRequest.Builder>) invocation.getArgument(0)).accept(builder);
            DeleteMessageBatchRequest request = builder.build();
            return DeleteMessageBatchResponse.builder().successful(request.entries().stream()
                    .map(entry -> DeleteMessageBatchResultEntry.builder().id(entry.id()).build()).toList()).build();
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void deletesOnlyMessagesItFinishedWith() {
        when(recorder.record(argThat(event -> event != null && event.messageId().equals("known"))))
                .thenReturn(SesEventRecorder.Result.RECORDED);
        when(recorder.record(argThat(event -> event != null && event.messageId().equals("seen"))))
                .thenReturn(SesEventRecorder.Result.DUPLICATE);
        when(recorder.record(argThat(event -> event != null && event.messageId().equals("unknown"))))
                .thenReturn(SesEventRecorder.Result.UNMATCHED);
        queueHolds(message("1", SesEventTest.delivery("known", "a@example.com")),
                message("2", SesEventTest.delivery("seen", "a@example.com")),
                message("3", SesEventTest.delivery("unknown", "a@example.com")),
                message("4", "not json"),
                message("5", """
                        {"eventType":"Click","mail":{"timestamp":"2026-11-02T03:00:00Z","messageId":"m"},
                         "click":{"timestamp":"2026-11-02T05:00:00Z"}}"""));

        assertThat(poller.pollOnce()).isEqualTo(3);

        ArgumentCaptor<Consumer<DeleteMessageBatchRequest.Builder>> delete = ArgumentCaptor.forClass(Consumer.class);
        verify(sqs).deleteMessageBatch(delete.capture());
        DeleteMessageBatchRequest.Builder builder = DeleteMessageBatchRequest.builder();
        delete.getValue().accept(builder);
        // Recorded, duplicate and untracked are done; unmatched and unreadable stay for a retry and then the DLQ.
        assertThat(builder.build().entries()).extracting(entry -> entry.id()).containsExactly("1", "2", "5");
        assertThat(builder.build().queueUrl()).isEqualTo(QUEUE);
    }

    @Test
    @SuppressWarnings("unchecked")
    void longPollsForUpToTenMessagesAndDeletesNothingWhenNoneArrive() {
        queueHolds();

        assertThat(poller.pollOnce()).isZero();

        ArgumentCaptor<Consumer<ReceiveMessageRequest.Builder>> receive = ArgumentCaptor.forClass(Consumer.class);
        verify(sqs).receiveMessage(receive.capture());
        ReceiveMessageRequest.Builder builder = ReceiveMessageRequest.builder();
        receive.getValue().accept(builder);
        assertThat(builder.build().waitTimeSeconds()).isEqualTo(20);
        assertThat(builder.build().maxNumberOfMessages()).isEqualTo(10);
        verify(sqs, never()).deleteMessageBatch(any(Consumer.class));
    }
}
