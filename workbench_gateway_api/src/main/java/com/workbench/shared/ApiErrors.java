package com.workbench.shared;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ApiErrors {
  @ExceptionHandler(ApiException.class)
  ResponseEntity<?> known(ApiException error, HttpServletRequest request) {
    if (request.getRequestURI().startsWith("/api/portal/")
        || request.getRequestURI().matches("/api/auth/entra/callback/pif-(tr|eam)"))
      return ResponseEntity.status(error.status).body(portalError(error));
    var body = Json.map("error", error.getMessage());
    if (error.code != null) {
      body.put("code", error.code);
      body.put("requestId", request.getAttribute("requestId"));
    }
    if (request.getRequestURI().startsWith("/api/services/workflow-platform")) {
      body.put("message", error.getMessage());
      body.put("requestId", request.getAttribute("requestId"));
      if (error.code == null)
        body.put(
            "code",
            switch (error.status) {
              case 403 -> "FORBIDDEN";
              case 404 -> "NOT_FOUND";
              case 429 -> "RATE_LIMITED";
              case 502 -> "UPSTREAM_UNAVAILABLE";
              case 504 -> "UPSTREAM_TIMEOUT";
              default -> "SERVICE_UNAVAILABLE";
            });
    }
    return ResponseEntity.status(error.status).body(body);
  }

  public static java.util.Map<String,Object> portalError(ApiException error) {
    return Json.map("timestamp",java.time.Instant.now().toString(),"status",error.status,"code",error.code,
        "message",error.getMessage(),"details",java.util.List.of());
  }

  @ExceptionHandler({
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
  })
  ResponseEntity<?> malformed(Exception error) {
    return ResponseEntity.badRequest().body(Json.map("error", "Invalid request"));
  }

  @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
  ResponseEntity<?> notFound(HttpServletRequest request) {
    return known(new ApiException(404, "NOT_FOUND", "Not found"), request);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> unexpected(Exception error, HttpServletRequest request) {
    org.slf4j.LoggerFactory.getLogger(ApiErrors.class)
        .warn(
            "Request failed: type={}, requestId={}",
            error.getClass().getSimpleName(),
            request.getAttribute("requestId"));
    return ResponseEntity.status(503)
        .body(
            Json.map(
                "error",
                "Service temporarily unavailable",
                "requestId",
                request.getAttribute("requestId")));
  }
}
