package com.workbench.entra;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * The gateway's private channel: every /internal/** route names its application last and carries that app's key.
 * The one exception is the exact directory lookup route, which is authorised by a service JWT in its controller.
 */
final class GatewayChannelFilter extends OncePerRequestFilter {
  private static final PathPattern INTERNAL=PathPatternParser.defaultInstance.parse("/internal/**");
  private final Settings settings;
  GatewayChannelFilter(Settings settings){this.settings=settings;}

  @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException {
    if(INTERNAL.matches(ServletRequestPathUtils.parse(request).pathWithinApplication()) && !DirectoryLookupController.ROUTE.equals(request.getRequestURI())) {
      String[] path=request.getRequestURI().split("/");var app=settings.apps.get(path[path.length-1]);
      String supplied=request.getHeader("X-Entra-Service-Key");
      if(app==null || supplied==null || !MessageDigest.isEqual(supplied.getBytes(StandardCharsets.UTF_8),Settings.secret(app.gatewayKeyFile()).getBytes(StandardCharsets.UTF_8))) {
        response.setStatus(403);return;
      }
    }
    chain.doFilter(request,response);
  }
}
