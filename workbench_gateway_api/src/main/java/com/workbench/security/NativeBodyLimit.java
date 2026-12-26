package com.workbench.security;

import com.workbench.shared.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(2)
public class NativeBodyLimit extends OncePerRequestFilter {
  final Env env;

  public NativeBodyLimit(Env env) {
    this.env = env;
  }

  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    String path = request.getRequestURI();
    boolean nativeApi =
        path.startsWith("/api/")
            && (!path.startsWith("/api/services/")
                || path.startsWith("/api/services/pif/")
                || path.startsWith("/api/services/reporting/"));
    if (!nativeApi
        || !(request.getContentType() != null
            && request.getContentType().startsWith("application/json"))) {
      chain.doFilter(request, response);
      return;
    }
    String configured = env.get("GATEWAY_BODY_LIMIT", "1mb").toLowerCase();
    int maximum;
    try {
      String number = configured.replaceAll("[^0-9]", "");
      maximum =
          Math.multiplyExact(
              Integer.parseInt(number),
              configured.endsWith("mb") ? 1048576 : configured.endsWith("kb") ? 1024 : 1);
    } catch (Exception failure) {
      throw new IllegalStateException("Invalid GATEWAY_BODY_LIMIT");
    }
    byte[] bytes = request.getInputStream().readNBytes(maximum + 1);
    if (bytes.length > maximum) {
      response.setStatus(413);
      response.setContentType("application/json");
      response.getWriter().write(Json.encode(Json.map("error", "Request body too large")));
      return;
    }
    chain.doFilter(
        new HttpServletRequestWrapper(request) {
          public ServletInputStream getInputStream() {
            ByteArrayInputStream source = new ByteArrayInputStream(bytes);
            return new ServletInputStream() {
              public int read() {
                return source.read();
              }

              public boolean isFinished() {
                return source.available() == 0;
              }

              public boolean isReady() {
                return true;
              }

              public void setReadListener(ReadListener listener) {
                throw new UnsupportedOperationException();
              }
            };
          }

          public BufferedReader getReader() {
            return new BufferedReader(
                new InputStreamReader(getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
          }
        },
        response);
  }
}
