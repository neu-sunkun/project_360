package com.uobkh.workflowplatform.notification;

import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.common.api.ApiException;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class NotificationTemplateClient {
    public static final String AUDIENCE = "notification";
    public static final String SCOPE = "notification.templates.read";

    private final RestClient restClient;
    private final String baseUrl;
    @Autowired(required = false) private ServiceJwt serviceJwt;

    @Autowired
    public NotificationTemplateClient(@Value("${notification-service.base-url}") String baseUrl) {
        this(baseUrl, RestClient.builder().baseUrl(baseUrl).requestFactory(factory()).build());
    }

    NotificationTemplateClient(String baseUrl, RestClient restClient) {
        this.baseUrl = baseUrl;
        this.restClient = restClient;
    }

    private static JdkClientHttpRequestFactory factory() {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        return factory;
    }

    @PostConstruct void validateTransport() {
        if (jwt()) serviceJwt.validatePeerTarget(URI.create(baseUrl));
    }

    public List<TemplateSummary> list() {
        return getList("/api/v1/templates", new ParameterizedTypeReference<>() { });
    }

    public List<TemplateVersion> versions(String key) {
        return getList("/api/v1/templates/{key}/versions",
                new ParameterizedTypeReference<>() { }, key);
    }

    public List<TemplateVersion> allVersions() {
        List<TemplateVersion> result = new ArrayList<>();
        for (TemplateSummary template : list()) result.addAll(versions(template.key()));
        return result;
    }

    public List<TemplateSummary> publishedPage(String afterKey) {
        return getList("/api/v1/templates/published-page?afterKey={key}&size=100",new ParameterizedTypeReference<>() {},afterKey);
    }

    private <T> List<T> getList(String uri, ParameterizedTypeReference<List<T>> type, Object... variables) {
        boolean useJwt = jwt();
        try {
            if (useJwt) serviceJwt.validatePeerTarget(URI.create(baseUrl));
            var request = restClient.get().uri(uri, variables);
            if (useJwt) request.header(ServiceJwt.HEADER, serviceJwt.authorization(AUDIENCE, SCOPE));
            List<T> response = request.retrieve().body(type);
            return response == null ? List.of() : response;
        } catch (RestClientException | IllegalStateException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "NOTIFICATION_SERVICE_UNAVAILABLE",
                    "The shared Notification Service template catalogue is unavailable");
        }
    }

    private boolean jwt() {
        return serviceJwt != null && serviceJwt.enabled();
    }

    public record TemplateSummary(String key, int latestVersion, String description, Instant updatedAt) { }

    public record TemplateVersion(String key, int version, String channel, String description,
                                  String subject, String textBody, String htmlBody,
                                  String createdBy, Instant createdAt) { }
}
