package com.workbench.navigation;

import com.workbench.servicebridge.FeatureHttp;
import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import com.workbench.shared.Json;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BusinessDateController {
  private final Env env;
  private final FeatureHttp features;

  public BusinessDateController(Env env, FeatureHttp features) {
    this.env = env;
    this.features = features;
  }

  @GetMapping("/api/business-date")
  public Object businessDate() {
    String base = env.get("CLIENT360_SERVICE_URL");
    if (!base.isBlank()) {
      try {
        var request = features.request(base.replaceAll("/+$", "") + "/internal/business-date", "GET", null)
            .timeout(Duration.ofSeconds(4)).GET().build();
        var response = features.client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
          if (response.statusCode() == 200) {
            byte[] bytes = body.readNBytes(257);
            if (bytes.length <= 256) {
              var date = Json.text(Json.object(Json.decode(new String(bytes, StandardCharsets.UTF_8))).get("businessDate"));
              if (date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                return Json.map("businessDate", LocalDate.parse(date).toString());
              }
            }
          }
        }
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      } catch (IOException | DateTimeParseException | IllegalArgumentException | ApiException unavailable) {
        // The shell can continue while the source date is unavailable.
      }
    }
    throw new ApiException(503, "Business date unavailable");
  }
}
