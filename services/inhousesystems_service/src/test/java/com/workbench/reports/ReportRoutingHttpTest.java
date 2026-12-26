package com.workbench.reports;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.Json;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Starts both actual domains in one Boot 4 HTTP context; no application DB or user data. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReportRoutingHttpTest {
  static final Path keyDirectory = fixtureDirectory();
  static final com.workbench.servicebridge.FeatureTestCredentials credentials = fixtureCredentials();
  @Autowired Environment environment;
  @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
    registry.add("FEATURE_SERVICE_ID", () -> "inhousesystems");
    registry.add("FEATURE_SIGNING_KEY_FILE", () -> keyDirectory.resolve("inhousesystems.jwk").toString());
    registry.add("FEATURE_TRUST_FILE", () -> keyDirectory.resolve("trust.json").toString());
  }
  static Path fixtureDirectory(){try{return Files.createTempDirectory("feature-http-fixture");}catch(Exception e){throw new IllegalStateException(e);}}
  static com.workbench.servicebridge.FeatureTestCredentials fixtureCredentials(){try{return new com.workbench.servicebridge.FeatureTestCredentials(keyDirectory);}catch(Exception e){throw new IllegalStateException(e);}}
  @AfterAll static void cleanup() throws Exception {try(var files=Files.list(keyDirectory)){for(var file:files.toList())Files.delete(file);}Files.delete(keyDirectory);}

  @Test void bothDomainsResolveWithExplicitAndOlderWorkerPayloads() throws Exception {
    try (var http = HttpClient.newHttpClient()) {
      for (String type : new String[]{"pdpa-audit", "rws-accounts"}) {
        String action = type.equals("pdpa-audit") ? "CREATE" : "OPENING";
        var spec = Json.map("action", action, "endDate", "2099-01-01");
        for (boolean legacy : new boolean[]{false, true}) {
          var body = Json.map("parameters", spec);
          if (!legacy) body.put("reportType", type);
          var result = http.send(request("validate", body, true), HttpResponse.BodyHandlers.ofString());
          assertEquals(200, result.statusCode());
          assertEquals(action, Json.object(Json.object(Json.decode(result.body())).get("value")).get("action"));
        }
        var columns = http.send(request("columns", Json.map("reportType", type, "parameters", spec), true),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(200, columns.statusCode());
        assertFalse(Json.array(Json.object(Json.decode(columns.body())).get("value")).isEmpty());
      }
    }
  }

  @Test void invalidCrossDomainAndUnauthenticatedRequestsStayRejected() throws Exception {
    try (var http = HttpClient.newHttpClient()) {
      for (String type : new String[]{"pdpa-audit", "rws-accounts"}) {
        String wrongAction = type.equals("pdpa-audit") ? "OPENING" : "CREATE";
        var body = Json.map("reportType", type, "parameters",
            Json.map("action", wrongAction, "endDate", "2099-01-01"));
        assertEquals(400, http.send(request("validate", body, true),
            HttpResponse.BodyHandlers.discarding()).statusCode());
      }
      var body = Json.map("reportType", "unknown", "parameters", Map.of());
      assertEquals(400, http.send(request("validate", body, true),
          HttpResponse.BodyHandlers.discarding()).statusCode());
      assertEquals(401, http.send(request("validate", body, false),
          HttpResponse.BodyHandlers.discarding()).statusCode());
    }
  }
  HttpRequest request(String action, Map<String,Object> body, boolean authenticated) {
    int port = environment.getRequiredProperty("local.server.port", Integer.class);
    var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/internal/reports/" + action))
        .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json");
    if (authenticated) builder.header(com.workbench.servicebridge.ServiceChannel.AUTHORIZATION, "Bearer "+credentials.channel("export").token("inhousesystems","POST","/internal/reports/"+action,null));
    return builder.POST(HttpRequest.BodyPublishers.ofString(Json.encode(body))).build();
  }
}
