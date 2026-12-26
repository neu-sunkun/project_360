package com.workbench.shared;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class ErrorController implements org.springframework.boot.webmvc.error.ErrorController {
  @RequestMapping("/error")
  public ResponseEntity<?> error(HttpServletRequest request) {
    Object raw = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
    int status = raw instanceof Integer value ? value : 500;
    String code =
        status == 404 ? "NOT_FOUND" : status == 405 ? "METHOD_NOT_ALLOWED" : "INTERNAL_ERROR";
    String message =
        status == 404
            ? "No route for "
                + request.getMethod()
                + " "
                + request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI)
            : status == 405 ? "Method not allowed" : "Internal server error";
    return ResponseEntity.status(status)
        .body(
            Json.map(
                "error", message, "code", code, "requestId", request.getAttribute("requestId")));
  }
}
