package com.uobkh.notification.delivery;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchResponse;
import software.amazon.awssdk.services.sqs.model.Message;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads SES events from the SQS queue the configuration set's SNS topic delivers to, and records them with
 * {@link SesEventRecorder}. One long-polling thread per replica, of its own, so a 20-second wait never holds up the
 * scheduled jobs; SQS hands each message to one replica at a time.
 *
 * <p>A message is deleted only after its events are recorded (or found to be duplicates or of no interest). One that
 * fails, matches no delivery yet, or cannot be read stays on the queue: it reappears after the visibility timeout,
 * and after the queue's maxReceiveCount it moves to the dead-letter queue. Created by {@code SesEventsConfiguration}
 * when {@code SES_EVENTS_QUEUE_URL} is set.
 */
public class SesEventPoller implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(SesEventPoller.class);
    static final int WAIT_SECONDS = 20;
    static final int BATCH = 10;
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(1);
    // Shutdown does not wait out a long poll: a batch received while stopping is left to reappear elsewhere.
    private static final Duration STOP_WAIT = Duration.ofSeconds(5);

    private final SqsClient sqs;
    private final String queueUrl;
    private final SesEventRecorder recorder;
    private final JsonMapper json;
    private volatile boolean running;
    private volatile boolean stopping;
    private Thread thread;

    public SesEventPoller(SqsClient sqs, String queueUrl, SesEventRecorder recorder, JsonMapper json) {
        this.sqs = sqs;
        this.queueUrl = queueUrl;
        this.recorder = recorder;
        this.json = json;
    }

    /** Receives one batch, waiting up to 20 seconds for it, and returns how many messages were deleted. */
    int pollOnce() {
        List<Message> messages = sqs.receiveMessage(request -> request.queueUrl(queueUrl)
                .maxNumberOfMessages(BATCH).waitTimeSeconds(WAIT_SECONDS)).messages();
        // The database may already be closing: these reappear after the visibility timeout, for another replica.
        if (stopping) return 0;
        List<DeleteMessageBatchRequestEntry> done = new ArrayList<>();
        for (Message message : messages) {
            if (handled(message)) {
                done.add(DeleteMessageBatchRequestEntry.builder().id(message.messageId())
                        .receiptHandle(message.receiptHandle()).build());
            }
        }
        if (done.isEmpty()) return 0;
        DeleteMessageBatchResponse response = sqs.deleteMessageBatch(request -> request.queueUrl(queueUrl).entries(done));
        // An undeleted message is only received again, and recording it again changes nothing.
        response.failed().forEach(failure -> log.warn("Could not delete SES event message {}: {}", failure.id(),
                failure.code()));
        return response.successful().size();
    }

    /** True when the message is finished with: every event in it recorded, already recorded, or not tracked. */
    private boolean handled(Message message) {
        try {
            boolean handled = true;
            for (SesEvent event : SesEvent.parse(message.body(), json)) {
                SesEventRecorder.Result result = recorder.record(event);
                if (result == SesEventRecorder.Result.UNMATCHED) {
                    // Usually SES reporting before the send was recorded; after maxReceiveCount, the DLQ.
                    log.info("SES event for message {} matches no delivery yet; leaving it on the queue",
                            event.messageId());
                    handled = false;
                }
            }
            return handled;
        } catch (SesEvent.MalformedEventException malformed) {
            log.warn("Unreadable SES event message {}: {}; leaving it for the dead-letter queue", message.messageId(),
                    malformed.getMessage());
            return false;
        } catch (RuntimeException failure) {
            log.warn("Could not record SES event message {}; it will be received again", message.messageId(), failure);
            return false;
        }
    }

    private void run() {
        int failures = 0;
        while (running) {
            try {
                pollOnce();
                failures = 0;
            } catch (RuntimeException failure) {
                failures++;
                Duration wait = Duration.ofSeconds(Math.min(MAX_BACKOFF.toSeconds(), 1L << Math.min(failures, 6)));
                log.warn("Polling the SES event queue failed ({} in a row); retrying in {}s", failures,
                        wait.toSeconds(), failure);
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    @Override
    public synchronized void start() {
        if (running) return;
        stopping = false;
        running = true;
        thread = Thread.ofPlatform().name("ses-events-poller").daemon(true).start(this::run);
        log.info("Polling SES events from {}", queueUrl);
    }

    /**
     * Stops within a few seconds: a batch already being recorded finishes; one still being received is not processed
     * and reappears after the queue's visibility timeout for another replica, where recording it is idempotent.
     */
    @Override
    public synchronized void stop() {
        stopping = true;
        running = false;
        if (thread == null) return;
        thread.interrupt();
        try {
            thread.join(STOP_WAIT);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        thread = null;
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
