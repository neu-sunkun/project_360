package com.workbench.tools;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.core.env.StandardEnvironment;

/** Operator-only read check; not an HTTP endpoint, creates no jobs or business records. */
public class VerifyData {
  public static void main(String[] args) {
    Env.loadLocalFile();
    Database db = new Database(new Env(new StandardEnvironment()));
    boolean healthy = true;
    try {
      for (String name : List.of("gold", "centralised_address")) {
        Map<String, Object> status = db.status(name);
        boolean connected = Boolean.TRUE.equals(status.get("connected"));
        healthy &= connected;
        System.out.println(name + ": " + (connected ? "connected" : "FAILED"));
      }
      for (String name : List.of("workbench", "exports", "notifications")) {
        db.query(name, "select 1");
        System.out.println(name + ": connected");
      }
      db.query("gold", "select account_number from gold.dim_account limit 1");
      System.out.println(
          "PASS gateway-owned pools and read-only client sources; verify PDPA through its service");
    } catch (Exception failure) {
      healthy = false;
      System.err.println("FAIL read-only verification: " + failure.getClass().getSimpleName());
    } finally {
      db.close();
    }
    if (!healthy) System.exit(1);
  }
}
