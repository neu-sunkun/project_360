package com.workbench.inbox;

import java.nio.file.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class InboxApplication {
  public static void main(String[] args) throws Exception {
    String path = System.getenv("INBOX_DB_PASSWORD_FILE");
    if (!"iam".equals(System.getenv("DATABASE_AUTH")) && path != null) System.setProperty("spring.datasource.password", Files.readString(Path.of(path)).trim());
    SpringApplication.run(InboxApplication.class, args);
  }
}
