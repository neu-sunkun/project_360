package com.uobkh.pif.intake.graph;

import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.common.ServiceTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Microsoft Graph mailbox intake ({@code pif.intake.provider=GRAPH}). Three jobs, each safe on every replica:
 * <ul>
 *   <li>{@link #poll}: the inbox delta, every {@code pif.graph.delta-interval} (lease: one replica at a time). It finds
 *   every new message, notified or not, so a lost or disabled webhook loses nothing.</li>
 *   <li>{@link #keepSubscription}: creates the change-notification subscription and renews it a day before it ends;
 *   only when {@code pif.graph.webhook-url} is set.</li>
 *   <li>{@link #fetch}: claims recorded events, fetches each message's MIME and passes it to {@link GraphIntake}.</li>
 * </ul>
 * The webhook ({@link MailboxWebhookController}) only records events; nothing waits on Graph inside a request.
 */
@Configuration
@ConditionalOnProperty(name = "pif.intake.provider", havingValue = "GRAPH")
public class GraphMailbox {
    private static final Logger log = LoggerFactory.getLogger(GraphMailbox.class);
    private static final Duration LEASE = Duration.ofMinutes(5);

    private final GraphProperties settings;
    private final GraphClient graph;
    private final MailboxEventRepository events;
    private final GraphIntake intake;
    private final Clock clock;
    // Hints from lifecycle notifications; every replica's jobs run on schedule regardless.
    private final AtomicBoolean pollSoon = new AtomicBoolean(true), renewSoon = new AtomicBoolean(true);

    public GraphMailbox(GraphProperties settings, JsonMapper json, MailboxEventRepository events, GraphIntake intake,
                        Clock clock) {
        settings.requireComplete();
        this.settings = settings;
        this.graph = new GraphClient(settings, json, clock);
        this.events = events;
        this.intake = intake;
        this.clock = clock;
    }

    @Bean
    GraphClient graphClient() {
        return graph;
    }

    /** Asks for an early delta poll and subscription check (a lifecycle notification arrived). */
    public void nudge(boolean poll, boolean renew) {
        if (poll) pollSoon.set(true);
        if (renew) renewSoon.set(true);
    }

    /** The secret clientState Graph echoes in every notification. */
    public String clientState() {
        try {
            return Files.readString(Path.of(settings.clientStateFile())).strip();
        } catch (IOException unreadable) {
            throw new IllegalStateException("The Graph clientState file could not be read");
        }
    }

    @Scheduled(fixedDelay = 15_000, initialDelay = 5_000)
    void poll() {
        Instant now = clock.instant();
        String mailbox = settings.mailbox();
        var state = events.state(mailbox);
        boolean due = pollSoon.get() || state.map(MailboxEventRepository.State::deltaAt).map(at ->
                at.plus(settings.deltaInterval()).isBefore(now)).orElse(true);
        if (!due || !events.lease(mailbox, "delta", now, now.plus(LEASE))) return;
        pollSoon.set(false);
        try {
            String link = state.map(MailboxEventRepository.State::deltaLink).orElse(null);
            // Without a cursor the delta lists the whole inbox. On the very first sync nothing before now is
            // recorded (mail from before go-live is never processed); after an expired cursor, only mail received
            // since the last good poll, less a margin.
            Instant lastPoll = state.map(MailboxEventRepository.State::deltaAt).orElse(null);
            Instant notBefore = link != null ? null : lastPoll == null ? now : lastPoll.minus(Duration.ofMinutes(10));
            int added = pollPages(link, notBefore);
            if (added > 0) log.info("Mailbox delta found {} new message(s)", added);
        } catch (GraphClient.DeltaExpired expired) {
            // Start again; messages seen before are ignored by the unique Graph id.
            log.warn("Mailbox delta cursor expired; starting a new one");
            events.saveDelta(mailbox, null, state.map(MailboxEventRepository.State::deltaAt).orElse(now));
            pollSoon.set(true);
        } catch (GraphClient.GraphUnavailable unavailable) {
            log.warn("Mailbox delta poll failed: {}", unavailable.getMessage());
        } finally {
            events.release(mailbox, "delta");
        }
    }

    private int pollPages(String link, Instant notBefore) {
        int added = 0;
        for (int page = 0; page < 1000; page++) {
            GraphClient.DeltaPage result = graph.delta(link);
            List<String> ids = result.created().stream()
                    .filter(arrival -> notBefore == null || (arrival.receivedAt() != null && !arrival.receivedAt().isBefore(notBefore)))
                    .map(GraphClient.Arrival::id).toList();
            added += events.record(ids, "DELTA", clock.instant());
            if (result.nextLink() != null) {
                link = result.nextLink();
                continue;
            }
            events.saveDelta(settings.mailbox(), result.deltaLink(), clock.instant());
            return added;
        }
        throw new GraphClient.GraphUnavailable("The delta did not end within 1000 pages");
    }

    @Scheduled(fixedDelay = 600_000, initialDelay = 20_000)
    void keepSubscription() {
        if (!settings.subscribes()) return;
        Instant now = clock.instant();
        String mailbox = settings.mailbox();
        var state = events.state(mailbox);
        boolean due = renewSoon.get() || state.map(MailboxEventRepository.State::subscriptionExpires)
                .map(expires -> expires.isBefore(now.plus(Duration.ofDays(1)))).orElse(true);
        if (!due || !events.lease(mailbox, "subscription", now, now.plus(LEASE))) return;
        renewSoon.set(false);
        try {
            String id = state.map(MailboxEventRepository.State::subscriptionId).orElse(null);
            GraphClient.Subscription subscription = id == null ? null : graph.renew(id).orElse(null);
            if (subscription == null) subscription = graph.subscribe(clientState());
            events.saveSubscription(mailbox, subscription.id(), subscription.expires(), clock.instant());
            log.info("Mailbox subscription {} {} until {}", subscription.id(), id == null ? "created" : "kept",
                    subscription.expires());
        } catch (GraphClient.GraphUnavailable unavailable) {
            log.warn("Mailbox subscription upkeep failed: {}", unavailable.getMessage());
            renewSoon.set(true);
        } finally {
            events.release(mailbox, "subscription");
        }
    }

    @Scheduled(fixedDelayString = "${pif.graph.fetch-interval-ms:2000}", initialDelay = 10_000)
    void fetch() {
        Instant now = clock.instant();
        for (var claim : events.claim(settings.fetchBatch(), settings.maxAttempts(), now, now.plus(settings.lease()))) {
            try {
                var mime = graph.mime(claim.graphMessageId());
                if (mime.isEmpty()) {
                    events.finish(claim, "GONE", null, clock.instant());
                    continue;
                }
                long emailId = intake.process(claim.graphMessageId(), mime.get());
                events.finish(claim, "DONE", emailId, clock.instant());
            } catch (GraphClient.GraphUnavailable | Directory.Unavailable | ServiceTokens.ServiceUnavailable later) {
                // Back off by attempt: 1, 2, 4, 8 minutes.
                Duration wait = Duration.ofMinutes(1L << Math.min(claim.attempts() - 1, 4));
                events.retryLater(claim, later.getMessage(), clock.instant().plus(wait));
                log.warn("Mailbox event {} will be retried: {}", claim.id(), later.getMessage());
            } catch (RuntimeException unexpected) {
                events.retryLater(claim, unexpected.getClass().getSimpleName(), clock.instant().plus(Duration.ofMinutes(5)));
                log.warn("Mailbox event {} failed ({}); it will be retried", claim.id(), unexpected.getClass().getSimpleName());
            }
        }
    }
}
