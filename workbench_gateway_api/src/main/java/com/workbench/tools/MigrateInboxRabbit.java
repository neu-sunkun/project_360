package com.workbench.tools;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import org.springframework.core.env.StandardEnvironment;

/** Additive inbox-only gate; does not start Spring, broker consumers or business workers. */
public final class MigrateInboxRabbit {
  private MigrateInboxRabbit() {}
  public static void main(String[] args) {
    if (!new Env(new StandardEnvironment()).get("INBOX_SERVICE_URL").isBlank()) {
      System.out.println("Notification schema/outbox are owned by sharedservices"); return;
    }
    Database db = new Database(new Env(new StandardEnvironment()));
    try {
      db.transaction("notifications", false, q -> {
        if (System.getenv("INBOX_SERVICE_URL") == null || System.getenv("INBOX_SERVICE_URL").isBlank())
          q.update(Resources.text("sql/client-notifications.sql"));
        q.update(Resources.text("sql/inbox-rabbitmq.sql"));
        return null;
      });
      System.out.println("Inbox RabbitMQ outbox schema ready");
    } finally { db.close(); }
  }
}
