package com.uobkh.pif.directory;

import com.uobkh.pif.common.FeatureSigner;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * client360_service's generic account contact lookup, {@code GET /internal/accounts/{accountNumber}/contact}, called
 * with a feature protocol v2 assertion ({@link FeatureSigner}: audience {@code client360}, method and exact target),
 * never a gateway service JWT or the legacy shared key. {@code found:false} (unknown or ambiguous) is empty. Any other
 * failure, including a non-200 answer, an unreadable body or no signing key, is {@link Directory.Unavailable}: a lookup
 * that could not be made is never read as "no such client". The answer is never logged.
 */
class Client360ClientContacts implements ClientContacts {
    private final ClientContactsConfiguration.Settings settings;
    private final FeatureSigner signer;
    private final JsonMapper json;
    private final HttpClient http;

    Client360ClientContacts(ClientContactsConfiguration.Settings settings, FeatureSigner signer, JsonMapper json) {
        this.settings = settings;
        this.signer = signer;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(settings.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public Optional<Contact> byClientId(String clientId) {
        JsonNode body = get("/internal/accounts/" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                .replace("+", "%20") + "/contact");
        if (!body.path("found").asBoolean(false)) return Optional.empty();
        String name = body.path("clientName").asString("");
        if (name.isBlank()) throw new Directory.Unavailable("client360 answered found without a client name");
        String email = body.path("email").asString("");
        return Optional.of(new Contact(name, email.isBlank() ? null : email));
    }

    private JsonNode get(String path) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(settings.client360Url().replaceAll("/+$", "") + path))
                    .timeout(settings.readTimeout())
                    // Signed for exactly the raw path sent (no query), so Client 360 matches it on the wire.
                    .header(FeatureSigner.HEADER, signer.authorization("client360", "GET", path))
                    .header("Accept", "application/json").GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new Directory.Unavailable("client360 answered HTTP " + response.statusCode());
            }
            JsonNode body = json.readTree(response.body());
            if (body == null || !body.isObject()) throw new Directory.Unavailable("client360 answered an unreadable body");
            return body;
        } catch (Directory.Unavailable | FeatureSigner.Unavailable failure) {
            throw new Directory.Unavailable(failure.getMessage());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Directory.Unavailable("Interrupted while calling client360");
        } catch (Exception failure) {
            throw new Directory.Unavailable("client360 could not be reached");
        }
    }
}
