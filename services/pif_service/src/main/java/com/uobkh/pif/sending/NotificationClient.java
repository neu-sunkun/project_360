package com.uobkh.pif.sending;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.config.PifProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Arrays;
import java.util.List;

/**
 * Reads templates and recipient groups from the Notification Service's HTTP API. Sending never uses this: it goes
 * through RabbitMQ. It is used to preview an order's emails and to pin the template versions at Submit.
 */
@Component
public class NotificationClient {
    private static final String TEMPLATES_READ = "notification.templates.read";
    private static final String RECIPIENT_GROUPS_READ = "notification.recipient-groups.read";
    private final RestClient rest;
    private final ServiceTokens tokens;

    public NotificationClient(PifProperties properties, ServiceTokens tokens, ServiceTokens.Settings serviceAuth) {
        this.tokens = tokens;
        PifProperties.Notification settings = properties.notification();
        if (tokens.enabled() && !allowsServiceToken(settings.url(), serviceAuth.insecureHttp())) {
            throw new IllegalArgumentException("pif.notification.url must be HTTPS when service authentication is enabled"
                    + " unless pif.service-auth.insecure-http allows HTTP");
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(HttpURLConnection connection, String method) throws IOException {
                super.prepareConnection(connection, method);
                // A redirect could forward the service token outside the configured Notification origin.
                if (tokens.enabled()) connection.setInstanceFollowRedirects(false);
            }
        };
        factory.setConnectTimeout(settings.connectTimeout());
        factory.setReadTimeout(settings.readTimeout());
        this.rest = RestClient.builder().baseUrl(settings.url()).requestFactory(factory)
                .defaultStatusHandler(status -> tokens.enabled() && status.is3xxRedirection(), (request, response) -> {
                    throw new RestClientException("Unexpected redirect from the Notification Service");
                }).build();
    }

    private static boolean allowsServiceToken(String url, boolean insecureHttp) {
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme())
                    || (insecureHttp && "http".equalsIgnoreCase(uri.getScheme())));
        } catch (IllegalArgumentException invalidUrl) {
            return false;
        }
    }

    /** The newest version of a template. */
    public int latestVersion(String key) {
        TemplateVersion[] versions = get(TEMPLATES_READ, "/api/v1/templates/{key}/versions", key)
                .retrieve().body(TemplateVersion[].class);
        return versions == null ? 0 : Arrays.stream(versions).mapToInt(TemplateVersion::version).max().orElse(0);
    }

    public TemplateVersion template(String key, int version) {
        return get(TEMPLATES_READ, "/api/v1/templates/{key}/versions/{version}", key, version)
                .retrieve().body(TemplateVersion.class);
    }

    public List<Address> groupMembers(String key) {
        Group group = get(RECIPIENT_GROUPS_READ, "/api/v1/recipient-groups/{key}", key).retrieve().body(Group.class);
        return group == null || group.members() == null ? List.of() : group.members();
    }

    private RestClient.RequestHeadersSpec<?> get(String scope, String path, Object... variables) {
        RestClient.RequestHeadersSpec<?> request = rest.get().uri(path, variables);
        if (tokens.enabled()) {
            try {
                request.header(ServiceTokens.HEADER, tokens.authorization("notification", scope));
            } catch (ServiceTokens.ServiceUnavailable unavailable) {
                throw new RestClientException("Could not obtain a service token for the Notification Service", unavailable);
            }
        }
        return request;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TemplateVersion(String key, int version, String subject, String textBody, String htmlBody) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Address(String email, String name) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Group(String key, List<Address> members) { }
}
