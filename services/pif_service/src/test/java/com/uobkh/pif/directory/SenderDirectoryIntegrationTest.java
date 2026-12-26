package com.uobkh.pif.directory;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.intake.EmailParser;
import com.uobkh.pif.intake.EntraSenderCheck;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.intake.SenderCheck;
import com.uobkh.pif.intake.graph.GraphIntake;
import com.uobkh.pif.register.Register;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Real HTTP calls to both owners: Entra validates identity; Mastersearch optionally contributes dealer codes. */
class SenderDirectoryIntegrationTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final InboundEmailRepository emails = mock(InboundEmailRepository.class);
    private final List<String> calls = new ArrayList<>();
    private final List<String> credentials = new ArrayList<>();
    private HttpServer server;
    private GraphIntake intake;
    private String entraReply = """
            {"found":true,"entraObjectId":"10000000-0000-0000-0000-000000000001","status":"ACTIVE",
             "trCode":"UNTRUSTED-ENTRA-CODE"}
            """;
    private String dealerReply = """
            {"dealers":[{"code":"TR101","active":true},{"code":"E200","active":true},
                        {"code":"TR999","active":false}]}
            """;

    @BeforeEach
    void wire() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            credentials.add(exchange.getRequestHeaders().getFirst(ServiceTokens.HEADER));
            String body;
            if (exchange.getRequestURI().getPath().equals("/internal/directory/users/lookup")) {
                assertThat(json.readTree(exchange.getRequestBody().readAllBytes()).path("email").asString())
                        .isEqualTo("tr@example.com");
                body = entraReply;
            } else {
                body = dealerReply;
            }
            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        String origin = "http://127.0.0.1:" + server.getAddress().getPort();
        ServiceTokens tokens = mock(ServiceTokens.class);
        org.mockito.Mockito.when(tokens.authorization("entra", "directory.lookup.service")).thenReturn("Bearer entra-test");
        org.mockito.Mockito.when(tokens.authorization("mastersearch", "pif.directory.service")).thenReturn("Bearer dealer-test");
        var entra = new EntraSenderCheck(new EntraSenderCheck.Settings(true, origin, true,
                Duration.ofSeconds(1), Duration.ofSeconds(2), java.util.UUID.fromString("11111111-1111-4111-8111-111111111111")), tokens, json);
        var directory = new MastersearchDirectory(new DirectoryConfiguration.Settings(
                DirectoryConfiguration.Provider.MASTERSEARCH, origin, "mastersearch", "pif.directory.service",
                Duration.ofSeconds(1), Duration.ofSeconds(2)), tokens, json);
        var properties = new PifProperties(new PifProperties.Intake("orders@example.com",
                PifProperties.MailboxProvider.GRAPH, "", 1, 1, false, List.of("example.com"), List.of()),
                null, new PifProperties.Validation(List.of()), null, null, null, null, null);
        intake = new GraphIntake(new EmailParser(Clock.systemUTC()), new SenderCheck(mock(Register.class), properties),
                entra, directory, emails, json, Clock.systemUTC());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void acceptedUploadGetsTrAndEamCodesOnlyFromMastersearch() {
        process();
        assertThat(calls).containsExactly("POST /internal/directory/users/lookup",
                "GET /internal/pif/dealers?email=tr%40example.com");
        assertThat(credentials).containsExactly("Bearer entra-test", "Bearer dealer-test");
        var codes = ArgumentCaptor.forClass(String.class);
        verify(emails).insertGraph(any(), eq("manual:synthetic"), eq("ACCEPTED"), isNull(), isNull(), codes.capture(), any());
        assertThat(json.readTree(codes.getValue())).isEqualTo(json.readTree("[\"TR101\",\"E200\"]"));
    }

    @Test
    void activeDirectoryIdentityIsAcceptedWithoutAMastersearchDealerCode() {
        dealerReply = "{\"dealers\":[]}";
        process();
        var codes = ArgumentCaptor.forClass(String.class);
        verify(emails).insertGraph(any(), eq("manual:synthetic"), eq("ACCEPTED"), isNull(), isNull(),
                codes.capture(), any());
        assertThat(json.readTree(codes.getValue())).isEqualTo(json.readTree("[]"));
        assertThat(calls).hasSize(2);
    }

    @Test
    void missingEntraIdentityIsRejectedBeforeDealerLookup() {
        entraReply = "{\"found\":false}";
        process();
        verify(emails).insertGraph(any(), eq("manual:synthetic"), eq("REJECTED"), eq("SENDER_NOT_IN_DIRECTORY"),
                any(), isNull(), any());
        assertThat(calls).containsExactly("POST /internal/directory/users/lookup");
    }

    private void process() {
        byte[] mime = ("From: tr@example.com\r\nTo: orders@example.com\r\nSubject: Synthetic order\r\n"
                + "Message-ID: <synthetic@example.com>\r\nContent-Type: text/plain\r\n\r\nSynthetic instruction.")
                .getBytes(StandardCharsets.UTF_8);
        intake.process("manual:synthetic", mime, "manual:synthetic");
    }
}
