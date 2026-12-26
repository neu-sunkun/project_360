package com.uobkh.notification.delivery;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Recording SES events against real PostgreSQL with every migration: outcomes, duplicates (also concurrent, as two
 * replicas receiving one message would), out-of-order events, copies and unknown messages.
 */
@Testcontainers(disabledWithoutDocker = true)
class SesEventRecorderIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");

    private static JdbcClient jdbc;
    private static SesEventRecorder recorder;
    private final JsonMapper json = JsonMapper.builder().build();
    private long deliveryId;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        jdbc = JdbcClient.create(dataSource);
        recorder = new SesEventRecorder(new DeliveryEventRepository(jdbc),
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)), Clock.systemUTC());
    }

    @BeforeEach
    void sentDelivery() {
        jdbc.sql("TRUNCATE notification_delivery_event, notification_delivery_copy, notification_delivery, notification")
                .update();
        long notification = jdbc.sql("""
                        INSERT INTO notification (notification_id, request_hash, intake_channel, source, template_key,
                                                  template_version, created_by, created_at)
                        VALUES ('pif:r1:1', repeat('a', 64), 'AMQP', 'pif', 'pif.client-confirmation', 1, 'pif', now())
                        RETURNING id""").query(Long.class).single();
        deliveryId = jdbc.sql("""
                        INSERT INTO notification_delivery (notification_ref, channel, address, recipient_source, subject,
                                                           text_body, status, attempts, provider_message_id, sent_at,
                                                           created_at, updated_at)
                        VALUES (:notification, 'EMAIL', 'client.one@example.com', 'to', 'Your PIF', 'body', 'SENT', 1,
                                '0100-abc', now(), now(), now())
                        RETURNING id""").param("notification", notification).query(Long.class).single();
    }

    private SesEventRecorder.Result record(String body) {
        return recorder.record(SesEvent.parse(body, json).getFirst());
    }

    private String outcome() {
        return jdbc.sql("SELECT coalesce(outcome, '-') || '|' || coalesce(outcome_detail, '-') FROM notification_delivery "
                + "WHERE id = :id").param("id", deliveryId).query(String.class).single();
    }

    private int events() {
        return jdbc.sql("SELECT count(*) FROM notification_delivery_event").query(Integer.class).single();
    }

    @Test
    void recordsADeliveryOnceEvenWhenItArrivesTwice() {
        String delivery = SesEventTest.delivery("0100-abc", "client.one@example.com");

        assertThat(record(delivery)).isEqualTo(SesEventRecorder.Result.RECORDED);
        assertThat(record(delivery)).isEqualTo(SesEventRecorder.Result.DUPLICATE);
        assertThat(outcome()).isEqualTo("DELIVERED|250 2.0.0 OK");
        assertThat(events()).isEqualTo(1);
    }

    @Test
    void outcomesOnlyMoveForward() {
        record(SesEventTest.bounce("0100-abc", "fb-1", "client.one@example.com"));
        // A delay or delivery reported later cannot undo the bounce.
        record("""
                {"eventType":"DeliveryDelay","mail":{"timestamp":"2026-11-02T03:00:00Z","messageId":"0100-abc"},
                 "deliveryDelay":{"timestamp":"2026-11-02T03:01:00Z","delayType":"TransientCommunicationFailure",
                  "delayedRecipients":[{"emailAddress":"client.one@example.com"}]}}""");
        record(SesEventTest.delivery("0100-abc", "client.one@example.com"));

        assertThat(outcome()).startsWith("BOUNCED|Permanent / General");
        assertThat(events()).isEqualTo(3);
    }

    @Test
    void anEventAboutACopyIsKeptButLeavesThePrimaryOutcomeAlone() {
        assertThat(record(SesEventTest.bounce("0100-abc", "fb-9", "tr.one@example.com")))
                .isEqualTo(SesEventRecorder.Result.RECORDED);

        assertThat(outcome()).isEqualTo("-|-");
        assertThat(events()).isEqualTo(1);
    }

    @Test
    void leavesAnEventForAnUnknownMessageUnrecorded() {
        assertThat(record(SesEventTest.delivery("0100-unknown", "someone@example.com")))
                .isEqualTo(SesEventRecorder.Result.UNMATCHED);
        assertThat(events()).isZero();
    }

    @Test
    void twoReplicasRecordingTheSameEventAtOnceChangeItOnce() throws Exception {
        SesEvent event = SesEvent.parse(SesEventTest.bounce("0100-abc", "fb-7", "client.one@example.com"), json)
                .getFirst();
        CountDownLatch start = new CountDownLatch(1);
        Callable<SesEventRecorder.Result> replica = () -> {
            start.await();
            return recorder.record(event);
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<SesEventRecorder.Result>> results = List.of(pool.submit(replica), pool.submit(replica));
            start.countDown();
            assertThat(List.of(results.get(0).get(), results.get(1).get()))
                    .containsExactlyInAnyOrder(SesEventRecorder.Result.RECORDED, SesEventRecorder.Result.DUPLICATE);
        } finally {
            pool.shutdownNow();
        }
        assertThat(events()).isEqualTo(1);
        assertThat(outcome()).startsWith("BOUNCED|");
    }
}
