package com.workbench.inbox;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import org.springframework.stereotype.Component;

@Component
public class ServiceSecurity {
  final String key;
  public ServiceSecurity(Settings settings) throws Exception {
    key = Files.readString(Path.of(settings.get("INBOX_GATEWAY_KEY_FILE"))).trim();
    if (!key.matches("[A-Za-z0-9_-]{32,200}")) throw new IllegalStateException("Invalid inbox service key file");
  }
  void require(String supplied) {
    if (supplied == null || !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8)))
      throw new InboxException(401, "Service credential required");
  }
}
