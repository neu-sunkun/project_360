package com.workbench;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.workbench.shared.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"EXPORT_WORKER_DISABLED=true", "FEATURE_SERVICE_ID="})
class ApplicationStartupTest {
  @Autowired Environment environment;

  @Test
  void livenessRemainsPublicAndPrivateRoutesRejectSpoofedIdentity() throws Exception {
    int port = environment.getRequiredProperty("local.server.port", Integer.class);
    try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
      var health = http.send(request(port, "/health").GET().build(),
          HttpResponse.BodyHandlers.ofString());
      assertEquals(200, health.statusCode());
      assertEquals("up", Json.object(Json.decode(health.body())).get("status"));
      var denied = http.send(request(port, "/api/boot-upgrade-fixture")
          .header("X-Actor", "fixture")
          .header("X-Roles", "superadmin")
          .GET().build(), HttpResponse.BodyHandlers.ofString());
      assertEquals(401, denied.statusCode());
    }
  }

  private HttpRequest.Builder request(int port, String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
  }
}
