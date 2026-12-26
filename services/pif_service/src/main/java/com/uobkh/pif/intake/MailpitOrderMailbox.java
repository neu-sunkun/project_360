package com.uobkh.pif.intake;

import com.uobkh.pif.config.PifProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Local development only: reads the order mailbox from Mailpit's REST API. Mailpit also captures the emails this
 * platform sends, so only messages addressed to the order mailbox are read.
 */
@Component
@ConditionalOnProperty(name = "pif.intake.provider", havingValue = "MAILPIT")
class MailpitOrderMailbox implements OrderMailbox {
    private final RestClient rest;
    private final String mailbox;

    MailpitOrderMailbox(PifProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.rest = RestClient.builder().baseUrl(properties.intake().mailpitUrl()).requestFactory(factory).build();
        this.mailbox = properties.intake().mailboxAddress();
    }

    @Override
    public List<String> unread(int limit) {
        SearchResult result = rest.get()
                .uri(builder -> builder.path("/api/v1/search")
                        .queryParam("query", "to:" + mailbox + " is:unread")
                        .queryParam("limit", limit).build())
                .retrieve().body(SearchResult.class);
        if (result == null || result.messages() == null) return List.of();
        return result.messages().stream()
                .sorted(Comparator.comparing(Summary::Created))
                .map(Summary::ID).toList();
    }

    @Override
    public byte[] raw(String reference) {
        return rest.get().uri("/api/v1/message/{id}/raw", reference).retrieve().body(byte[].class);
    }

    @Override
    public void markRead(String reference) {
        rest.put().uri("/api/v1/messages").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("IDs", List.of(reference), "Read", true))
                .retrieve().toBodilessEntity();
    }

    // Field names are Mailpit's.
    private record SearchResult(List<Summary> messages) { }

    private record Summary(String ID, String Created) { }
}
