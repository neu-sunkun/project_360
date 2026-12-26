package com.uobkh.workflowplatform.reminder;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalTime;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessCalendarClientTest {
    private HttpServer server;
    private final AtomicReference<String> calculationRequest = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/business-calendars/7", exchange -> respond(exchange, """
                {"id":7,"code":"CAL-000007","timeZone":"Asia/Singapore","name":"Singapore","versions":[]}
                """));
        server.createContext("/api/v1/business-calendars/7/calculate", exchange -> {
            calculationRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, """
                    {"calendarId":7,"calendarCode":"CAL-000007","resolvedVersion":4,
                     "effectiveFrom":"2026-09-01","startDate":"2026-09-24","businessDays":3,
                     "resultDate":"2026-09-29","excludedDates":[]}
                    """);
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void calculatesInCalendarTimeZoneAndRetainsResolvedVersion() {
        BusinessCalendarClient client = new BusinessCalendarClient(
                "http://127.0.0.1:" + server.getAddress().getPort());

        BusinessCalendarClient.ReminderSchedule schedule = client.calculate(
                7, 3, LocalTime.of(9, 0), Instant.parse("2026-09-24T00:00:00Z"));

        assertThat(calculationRequest.get()).contains("\"startDate\":\"2026-09-24\"")
                .contains("\"businessDays\":3");
        assertThat(schedule.calendarCode()).isEqualTo("CAL-000007");
        assertThat(schedule.resolvedVersion()).isEqualTo(4);
        assertThat(schedule.dueAt()).isEqualTo(Instant.parse("2026-09-29T01:00:00Z"));
    }

    @Test
    void recurringCalculationRequestsThePinnedPublishedVersion() {
        BusinessCalendarClient client = new BusinessCalendarClient("http://127.0.0.1:" + server.getAddress().getPort());
        client.calculate(7, 3, LocalTime.of(9, 0), Instant.parse("2026-09-24T00:00:00Z"), 4);
        assertThat(calculationRequest.get()).contains("\"version\":4");
    }

    private void respond(HttpExchange exchange, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
