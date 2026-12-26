package com.workbench.servicebridge;

import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import com.workbench.shared.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
public class DailyProcessingEndpoint {
  private final Env env;
  private final HttpClient worker = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();

  public DailyProcessingEndpoint(Env env) {
    this.env = env;
  }

  // ServiceAuthentication admits only the Gateway's exact signed operation.
  @PostMapping("/internal/daily-processing")
  public Map<String, Object> process(@RequestBody String input) {
    if (!env.flag("PROCESSING_WORKER_ENABLED")) throw new ApiException(503, "Daily Processing is unavailable");
    if (input.length() > 4096) throw new ApiException(413, "Processing request is too large");
    var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:8097/control"))
        .timeout(Duration.ofSeconds(12)).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(input)).build();
    try {
      var response = worker.send(request, HttpResponse.BodyHandlers.ofInputStream());
      try (var stream = response.body()) {
        byte[] bytes = stream.readNBytes(262145);
        if (bytes.length > 262144) throw new ApiException(503, "Daily Processing is unavailable");
        var result = Json.object(Json.decode(new String(bytes, StandardCharsets.UTF_8)));
        if (response.statusCode() != 200) {
          throw new ApiException(response.statusCode(),
              response.statusCode() < 500 ? Json.text(result.get("error")) : "Daily Processing is unavailable");
        }
        return result;
      }
    } catch (ApiException rejected) {
      throw rejected;
    } catch (Exception unavailable) {
      if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new ApiException(503, "Daily Processing is unavailable");
    }
  }
}
