package com.workbench.mailbox;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GraphMailValidationController {
  private final byte[] gatewayKey;

  GraphMailValidationController(@Value("${MAIL_WEBHOOK_GATEWAY_KEY_FILE}") String keyFile) throws IOException {
    String key = Files.readString(Path.of(keyFile)).trim();
    if (!key.matches("[A-Za-z0-9_-]{43,200}"))
      throw new IllegalStateException("Invalid mailbox intake gateway key");
    gatewayKey = key.getBytes(StandardCharsets.UTF_8);
  }

  @GetMapping("/health")
  ResponseEntity<Void> health() {
    return ResponseEntity.ok().build();
  }

  @PostMapping("/internal/webhooks/graph/mail")
  ResponseEntity<byte[]> validate(
      @RequestHeader(name = "X-Workbench-Service-Key", required = false) String suppliedKey,
      HttpServletRequest request) {
    if (suppliedKey == null || !MessageDigest.isEqual(gatewayKey, suppliedKey.getBytes(StandardCharsets.UTF_8)))
      return ResponseEntity.status(401).build();
    String[] tokens = request.getParameterValues("validationToken");
    if (tokens == null) return ResponseEntity.status(503).build();
    if (tokens.length != 1) return ResponseEntity.badRequest().build();
    String token = tokens[0];
    if (token.isBlank() || token.length() > 2048 || token.codePoints().anyMatch(Character::isISOControl))
      return ResponseEntity.badRequest().build();
    return ResponseEntity.ok().contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
        .header("Cache-Control", "no-store").header("X-Content-Type-Options", "nosniff")
        .body(token.getBytes(StandardCharsets.UTF_8));
  }
}
