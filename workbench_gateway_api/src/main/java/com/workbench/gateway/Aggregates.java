package com.workbench.gateway;

import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class Aggregates {
  final GatewayController gateway;

  public Aggregates(GatewayController gateway) {
    this.gateway = gateway;
  }

  @GetMapping("/api/aggregate/{name}")
  public ResponseEntity<?> aggregate(@PathVariable String name, HttpServletRequest request) {
    Map<String, Object> definition =
        Json.objects(gateway.registry.get("aggregates")).stream()
            .filter(d -> ("/" + name).equals(d.get("path")))
            .findFirst()
            .orElseThrow(() -> new ApiException(404, "Not found"));
    if (Json.array(definition.get("roles")).stream()
        .noneMatch(r -> User.from(request).has(Json.text(r))))
      throw new ApiException(403, "Insufficient role");
    List<Map<String, Object>> calls = Json.objects(definition.get("calls"));
    List<CompletableFuture<Map<String, Object>>> pending = new ArrayList<>();
    for (Map<String, Object> call : calls)
      pending.add(CompletableFuture.supplyAsync(() -> call(call, definition, request)));
    Map<String, Object> results = new LinkedHashMap<>();
    int successes = 0;
    for (int i = 0; i < calls.size(); i++) {
      Map<String, Object> result = pending.get(i).join();
      results.put(Json.text(calls.get(i).get("key")), result);
      if ("ok".equals(result.get("status"))) successes++;
    }
    if (successes == 0)
      return ResponseEntity.status(502)
          .body(
              Json.map(
                  "error",
                  "No upstream service responded",
                  "message",
                  "No upstream service responded",
                  "code",
                  "ALL_UPSTREAMS_FAILED",
                  "requestId",
                  request.getAttribute("requestId"),
                  "results",
                  results));
    return ResponseEntity.ok(Json.map("partial", successes < calls.size(), "results", results));
  }

  Map<String, Object> call(
      Map<String, Object> call, Map<String, Object> definition, HttpServletRequest request) {
    String key = Json.text(call.get("serviceKey"));
    if (NotificationRoute.SERVICE.equals(key))
      return Json.map("status", "error", "code", NotificationRoute.FORBIDDEN_CODE);
    Map<String, Object> route =
        gateway.routes.stream()
            .filter(r -> key.equals(r.get("serviceKey")))
            .findFirst()
            .orElse(null);
    if (route == null) return Json.map("status", "error", "code", "NOT_CONFIGURED");
    Map<String, Object> breakerConfig = Json.object(route.get("breaker"));
    GatewayController.Breaker breaker =
        gateway.breakers.computeIfAbsent(key, k -> new GatewayController.Breaker());
    if (!breaker.allow(Json.integer(breakerConfig.get("resetMs"), 15000)))
      return Json.map("status", "error", "code", "CIRCUIT_OPEN");
    try {
      HttpRequest.Builder upstream =
          HttpRequest.newBuilder(URI.create(route.get("target") + Json.text(call.get("path"))))
              .timeout(
                  Duration.ofMillis(
                      Json.integer(
                          definition.get("timeoutMs"),
                          Json.integer(route.get("timeoutMs"), 10000))))
              .GET();
      gateway.identity(upstream, request, key, key.startsWith("workflow-platform"));
      gateway.authorization(upstream, request, route);
      HttpResponse<String> response =
          gateway.client.send(upstream.build(), HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() < 200 || response.statusCode() >= 300)
        throw new IllegalStateException();
      breaker.result(true, Json.integer(breakerConfig.get("failureThreshold"), 5));
      return Json.map("status", "ok", "data", Json.decode(response.body()));
    } catch (Exception failure) {
      breaker.result(false, Json.integer(breakerConfig.get("failureThreshold"), 5));
      return Json.map(
          "status",
          "error",
          "code",
          failure instanceof ApiException ? "UPSTREAM_AUTH_FAILED" : "UPSTREAM_ERROR");
    }
  }
}
