package com.uobkh.pif.intake.graph;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Microsoft Graph's change and lifecycle notifications for the order mailbox, forwarded by the gateway's public route
 * (it adds the feature-service key; there is no user). Graph first validates the URL with a {@code validationToken},
 * echoed as text. A notification counts only with the secret {@code clientState} and the current subscription id; it
 * just records the message id as an event, and the fetch happens in the background, so Graph gets its 202 at once.
 */
@RestController
@RequestMapping("/api/v1/mailbox")
@ConditionalOnProperty(name = "pif.intake.provider", havingValue = "GRAPH")
class MailboxWebhookController {
    private static final Logger log = LoggerFactory.getLogger(MailboxWebhookController.class);
    private static final int MAX_BODY = 1_000_000;
    private static final int MAX_TOKEN = 2_000;

    private final GraphMailbox mailbox;
    private final GraphProperties settings;
    private final MailboxEventRepository events;
    private final JsonMapper json;
    private final Clock clock;

    MailboxWebhookController(GraphMailbox mailbox, GraphProperties settings, MailboxEventRepository events,
                             JsonMapper json, Clock clock) {
        this.mailbox = mailbox;
        this.settings = settings;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    @PostMapping("/notifications")
    ResponseEntity<String> notifications(@RequestParam(required = false) String validationToken,
                                         @RequestBody(required = false) byte[] body) {
        if (validationToken != null) return handshake(validationToken);
        List<String> ids = new ArrayList<>();
        int refused = 0;
        for (JsonNode item : items(body)) {
            if (!trusted(item)) {
                refused++;
                continue;
            }
            String id = item.path("resourceData").path("id").asString("");
            if ("created".equals(item.path("changeType").asString("")) && !id.isBlank() && id.length() <= 500) ids.add(id);
        }
        if (refused > 0) log.warn("Ignored {} mailbox notification(s) with a wrong clientState or subscription", refused);
        if (ids.isEmpty() && refused > 0) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        int added = events.record(ids, "WEBHOOK", clock.instant());
        if (added > 0) log.info("Mailbox webhook recorded {} new message(s)", added);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/lifecycle")
    ResponseEntity<String> lifecycle(@RequestParam(required = false) String validationToken,
                                     @RequestBody(required = false) byte[] body) {
        if (validationToken != null) return handshake(validationToken);
        for (JsonNode item : items(body)) {
            if (!trusted(item)) continue;
            String event = item.path("lifecycleEvent").asString("");
            switch (event) {
                case "reauthorizationRequired", "subscriptionRemoved" -> mailbox.nudge(true, true);
                case "missed" -> mailbox.nudge(true, false);
                default -> { }
            }
            log.info("Mailbox lifecycle notification: {}", event.replaceAll("[^A-Za-z]", ""));
        }
        return ResponseEntity.accepted().build();
    }

    // Graph waits at most 10 seconds for this echo; it must come back as plain text, unchanged.
    private static ResponseEntity<String> handshake(String token) {
        if (token.isBlank() || token.length() > MAX_TOKEN || token.chars().anyMatch(Character::isISOControl)) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8)).body(token);
    }

    private List<JsonNode> items(byte[] body) {
        if (body == null || body.length == 0 || body.length > MAX_BODY) return List.of();
        try {
            List<JsonNode> items = new ArrayList<>();
            json.readTree(body).path("value").forEach(items::add);
            return items;
        } catch (JacksonException unreadable) {
            return List.of();
        }
    }

    private boolean trusted(JsonNode item) {
        byte[] expected = mailbox.clientState().getBytes(StandardCharsets.UTF_8);
        byte[] supplied = item.path("clientState").asString("").getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, supplied)) return false;
        String subscription = events.state(settings.mailbox()).map(MailboxEventRepository.State::subscriptionId).orElse(null);
        return subscription != null && Objects.equals(subscription, item.path("subscriptionId").asString(""));
    }
}
