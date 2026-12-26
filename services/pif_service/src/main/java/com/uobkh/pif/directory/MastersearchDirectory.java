package com.uobkh.pif.directory;

import com.uobkh.pif.common.ServiceTokens;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * mastersearch_service's private PIF lookups, {@code GET /internal/pif/dealers?email=} and
 * {@code GET /internal/pif/accounts/{accountNumber}}, called with a service JWT (audience {@code mastersearch}, scope
 * {@code pif.directory.service}). Any failure is {@link Unavailable}: a lookup that could not be made is never read as
 * "no such TR".
 */
class MastersearchDirectory implements Directory {
    private final DirectoryConfiguration.Settings settings;
    private final ServiceTokens tokens;
    private final JsonMapper json;
    private final HttpClient http;

    MastersearchDirectory(DirectoryConfiguration.Settings settings, ServiceTokens tokens, JsonMapper json) {
        this.settings = settings;
        this.tokens = tokens;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(settings.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public List<Dealer> dealersByEmail(String email) {
        JsonNode body = get("/internal/pif/dealers?email=" + URLEncoder.encode(email, StandardCharsets.UTF_8));
        List<Dealer> dealers = new ArrayList<>();
        for (JsonNode dealer : body.path("dealers")) {
            String code = dealer.path("code").asString("");
            if (code.isBlank()) continue;
            dealers.add(new Dealer(code, Kind.of(code), dealer.path("active").asBoolean(false)));
        }
        return dealers;
    }

    @Override
    public Optional<Account> account(String accountNumber) {
        JsonNode body = get("/internal/pif/accounts/" + URLEncoder.encode(accountNumber, StandardCharsets.UTF_8)
                .replace("+", "%20"));
        if (!body.path("found").asBoolean(false)) return Optional.empty();
        String dealerCode = body.path("dealerCode").asString("");
        return dealerCode.isBlank() ? Optional.empty() : Optional.of(new Account(dealerCode, Kind.of(dealerCode)));
    }

    private JsonNode get(String path) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(settings.mastersearchUrl().replaceAll("/+$", "") + path))
                    .timeout(settings.readTimeout())
                    .header(ServiceTokens.HEADER, tokens.authorization(settings.audience(), settings.scope()))
                    .header("Accept", "application/json").GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new Unavailable("mastersearch answered HTTP " + response.statusCode());
            return json.readTree(response.body());
        } catch (Unavailable | ServiceTokens.ServiceUnavailable failure) {
            throw new Unavailable(failure.getMessage());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Unavailable("Interrupted while calling mastersearch");
        } catch (Exception failure) {
            throw new Unavailable("mastersearch could not be reached");
        }
    }
}
