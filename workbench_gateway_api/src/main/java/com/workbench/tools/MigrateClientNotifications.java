package com.workbench.tools;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import org.springframework.core.env.StandardEnvironment;

/**
 * Add legacy inbox receipts when explicitly selected; domain outboxes are service-owned.
 * Export queue initialization belongs to the independently deployed shared export service.
 */
public final class MigrateClientNotifications {
  private MigrateClientNotifications() {}

  public static void main(String[] args) {
    boolean workflowCasesOnly=workflowCasesOnly(args);
    Database database = open();
    try {
      migrate(database,workflowCasesOnly);
    } finally {
      database.close();
    }
  }

  static boolean workflowCasesOnly(String[] args) {
    if(args.length==0)return false;
    if(args.length==1&&"--workflow-cases-only".equals(args[0]))return true;
    throw new IllegalArgumentException("Use no arguments or --workflow-cases-only");
  }

  static void migrate(Database database,boolean workflowCasesOnly) {
      if (!new Env(new StandardEnvironment()).get("INBOX_SERVICE_URL").isBlank()) {
        System.out.println("Inbox/export persistence is owned by sharedservices; verify owning-service readiness"); return;
      }
      database.transaction(
          "notifications",
          false,
          q -> {
            if (new Env(new StandardEnvironment()).get("INBOX_SERVICE_URL").isBlank())
              q.update(Resources.text("sql/client-notifications.sql"));
            return null;
          });
      // The shared export service initializes its queue. Retain the common deployment
      // gate as a read-only readiness check; never recreate its schema in the gateway.
      database.query("exports", "select id from export_jobs limit 0");
      System.out.println("Client notification inbox/export checks ready; domain outboxes are service-owned");
  }

  private static Database open() {
    return new Database(new Env(new StandardEnvironment()));
  }
}
