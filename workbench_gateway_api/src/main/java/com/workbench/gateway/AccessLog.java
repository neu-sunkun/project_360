package com.workbench.gateway;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(0)
public class AccessLog extends OncePerRequestFilter {
  final Metrics metrics;

  public AccessLog(Metrics metrics) {
    this.metrics = metrics;
  }

  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long start = System.nanoTime();
    try {
      chain.doFilter(request, response);
    } finally {
      long ms = (System.nanoTime() - start) / 1_000_000;
      // Never log query strings, request bodies, tokens or client identifiers.
      String path = request.getRequestURI();
      String route =
          path.startsWith("/api/services/")
              ? "service:" + path.split("/")[3]
              : path.startsWith("/api/") ? "api:" + path.split("/")[2] : "probe";
      metrics.observe(route, request.getMethod(), response.getStatus(), ms);
      org.slf4j.LoggerFactory.getLogger(AccessLog.class)
          .info(
              "requestId={} route={} method={} status={} durationMs={}",
              request.getAttribute("requestId"),
              route,
              request.getMethod(),
              response.getStatus(),
              ms);
    }
  }
}
