package com.workbench.gateway;

import com.workbench.shared.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class MachineTokens {
  final Env env;
  final Map<String, Map<String, Object>> cached = new HashMap<>();
  final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

  public MachineTokens(Env env) {
    this.env = env;
  }

  public synchronized String get(
      String endpointName, String clientName, String secretName, String scopeName) {
    String endpoint = env.get(endpointName), id = env.get(clientName), secret = env.get(secretName);
    if (endpoint.isBlank() || id.isBlank() || secret.isBlank())
      throw new ApiException(503, "M2M_NOT_CONFIGURED", "Service authentication is not configured");
    String cacheKey = Json.hash(Arrays.asList(endpoint, id, secret, env.get(scopeName)));
    Map<String, Object> entry = cached.get(cacheKey);
    if (entry != null
        && ((Number) entry.get("expiresAt")).longValue() - 30_000 > System.currentTimeMillis())
      return Json.text(entry.get("token"));
    Map<String, String> values =
        new LinkedHashMap<>(
            Map.of("grant_type", "client_credentials", "client_id", id, "client_secret", secret));
    if (!env.get(scopeName).isEmpty()) values.put("scope", env.get(scopeName));
    String body =
        String.join(
            "&",
            values.entrySet().stream()
                .map(
                    e ->
                        URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)
                            + "="
                            + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .toList());
    try {
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(URI.create(endpoint))
                  .timeout(Duration.ofSeconds(15))
                  .header("Content-Type", "application/x-www-form-urlencoded")
                  .POST(HttpRequest.BodyPublishers.ofString(body))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) throw new IllegalStateException();
      Map<String, Object> payload = Json.object(Json.decode(response.body()));
      String token = Json.text(payload.get("access_token"));
      if (token.isBlank()) throw new IllegalStateException();
      cached.put(
          cacheKey,
          Json.map(
              "token",
              token,
              "expiresAt",
              System.currentTimeMillis() + Json.integer(payload.get("expires_in"), 60) * 1000L));
      return token;
    } catch (Exception e) {
      throw new ApiException(502, "UPSTREAM_AUTH_FAILED", "Could not authenticate to service");
    }
  }
}
