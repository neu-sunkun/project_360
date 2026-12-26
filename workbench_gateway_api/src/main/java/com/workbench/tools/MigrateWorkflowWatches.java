package com.workbench.tools;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import org.springframework.core.env.StandardEnvironment;

/** Explicit deployment command: adds only the workflow watch and receipt tables. */
public final class MigrateWorkflowWatches {
  private MigrateWorkflowWatches() { }
  public static void main(String[] args) {
    if (!new Env(new StandardEnvironment()).get("INBOX_SERVICE_URL").isBlank()) {
      System.out.println("Workflow subscriptions are owned by the shared inbox service"); return;
    }
    Database db=new Database(new Env(new StandardEnvironment()));
    try {
      db.transaction("notifications",false,q->{q.update(Resources.text("sql/workflow-watches.sql"));return null;});
      System.out.println("Workflow watch schema is ready");
    } finally { db.close(); }
  }
}
