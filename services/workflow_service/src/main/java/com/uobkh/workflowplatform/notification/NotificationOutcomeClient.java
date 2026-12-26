package com.uobkh.workflowplatform.notification;

import com.uobkh.workflowplatform.access.ServiceJwt;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
public class NotificationOutcomeClient {
    public static final String AUDIENCE = "notification";
    public static final String SCOPE = "notification.outcomes.read";

    private final RestClient client;
    private final String baseUrl;
    @Autowired(required = false) private ServiceJwt serviceJwt;

    @Autowired
    public NotificationOutcomeClient(@Value("${notification-service.base-url}") String baseUrl) {
        this(baseUrl, RestClient.builder().baseUrl(baseUrl).requestFactory(factory()).build());
    }

    NotificationOutcomeClient(String baseUrl, RestClient client) {
        this.baseUrl = baseUrl;
        this.client = client;
    }

    private static JdkClientHttpRequestFactory factory() {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        return factory;
    }

    @PostConstruct void validateTransport() {
        if (jwt()) serviceJwt.validatePeerTarget(URI.create(baseUrl));
    }

    public List<Outcome> get(List<String> ids) {
        var request = client.post().uri("/api/v1/notifications/outcomes");
        if (jwt()) {
            serviceJwt.validatePeerTarget(URI.create(baseUrl));
            request.header(ServiceJwt.HEADER, serviceJwt.authorization(AUDIENCE, SCOPE));
        }
        var result = request.body(Map.of("notificationIds", ids))
                .retrieve().body(new ParameterizedTypeReference<List<Outcome>>() { });
        if (result == null) throw new IllegalStateException("Notification outcomes were not returned");
        return result;
    }

    private boolean jwt() {
        return serviceJwt != null && serviceJwt.enabled();
    }
    public record Outcome(String notificationId, String status, boolean failed, boolean settled, String recoveryAction, String observation) { }
}
