package com.workbench.gateway;

import com.workbench.security.*;
import com.workbench.shared.*;
import com.workbench.rbac.RbacService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;

@Component
@RestController
public class Metrics {
  final Env env;
  final TokenVerifier verifier;
  final Sessions sessions;
  final Map<String, long[]> requests = new ConcurrentHashMap<>();
  final Map<String, long[]> latency = new ConcurrentHashMap<>();
  final GatewayController gateway;
  final RbacService rbac;

  public Metrics(Env env, TokenVerifier verifier, Sessions sessions, GatewayController gateway, RbacService rbac) {
    this.env = env;
    this.verifier = verifier;
    this.sessions = sessions;
    this.gateway = gateway;
    this.rbac = rbac;
  }

  public void observe(String route, String method, int status, long milliseconds) {
    requests.compute(
        route + "|" + method + "|" + status,
        (key, old) -> new long[] {old == null ? 1 : old[0] + 1});
    latency.compute(
        route,
        (key, old) ->
            old == null
                ? new long[] {1, milliseconds, milliseconds}
                : new long[] {old[0] + 1, old[1] + milliseconds, Math.max(old[2], milliseconds)});
  }

  static String escaped(String text) {
    return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
  }

  @GetMapping(value = "/metrics", produces = "text/plain;version=0.0.4")
  public String render(HttpServletRequest request) {
    String bearer = ApiSecurity.bearer(request.getHeader("Authorization"));
    String expected = env.get("GATEWAY_METRICS_TOKEN");
    if (expected.isBlank()
        || !MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8), bearer.getBytes(StandardCharsets.UTF_8))) {
      User user = rbac.applicationUser(verifier.verify(bearer, true));
      if (!user.has("superadmin")) throw new ApiException(403, "Insufficient role");
      sessions.authenticate(user, request.getHeader("x-session-id"), false);
    }
    StringBuilder output = new StringBuilder("# TYPE gateway_requests_total counter\n");
    requests.forEach(
        (key, value) -> {
          String[] parts = key.split("\\|");
          output
              .append("gateway_requests_total{route=\"")
              .append(escaped(parts[0]))
              .append("\",method=\"")
              .append(parts[1])
              .append("\",status=\"")
              .append(parts[2])
              .append("\"} ")
              .append(value[0])
              .append('\n');
        });
    output.append(
        "# TYPE gateway_request_duration_ms_sum counter\n"
            + "# TYPE gateway_request_duration_ms_count counter\n"
            + "# TYPE gateway_request_duration_ms_max gauge\n");
    latency.forEach(
        (route, value) -> {
          for (int i = 0; i < 3; i++)
            output
                .append("gateway_request_duration_ms_")
                .append(new String[] {"count", "sum", "max"}[i])
                .append("{route=\"")
                .append(escaped(route))
                .append("\"} ")
                .append(value[i])
                .append('\n');
        });
    output.append("# TYPE gateway_circuit_open gauge\n");
    gateway.breakers.forEach(
        (key, value) ->
            output
                .append("gateway_circuit_open{route=\"")
                .append(escaped(key))
                .append("\"} ")
                .append(value.state.equals("CLOSED") ? 0 : 1)
                .append('\n'));
    return output
        .append("# TYPE gateway_uptime_seconds gauge\ngateway_uptime_seconds ")
        .append(java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 1000)
        .append('\n')
        .toString();
  }
}
