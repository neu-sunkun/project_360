package com.workbench.tools;

import com.workbench.graph.MicrosoftGraphClient;
import com.workbench.shared.*;
import org.springframework.core.env.StandardEnvironment;

/** Read-only operator check. Prints counts only; does not save or log member profiles. */
public class VerifyEntraGroupUsers {
  public static void main(String[] args) {
    try {
      if (args.length != 1) throw new IllegalArgumentException();
      Env.loadLocalFile();
      var result = new MicrosoftGraphClient(new Env(new StandardEnvironment())).groupUsers(args[0]);
      System.out.println(
          "Retrieved "
              + result.items().size()
              + " direct users and "
              + result.nestedGroups().size()
              + " direct nested groups; "
              + result.json().get("limitedProfileCount")
              + " profiles have no readable name/sign-in/email details.");
    } catch (ApiException failure) {
      System.err.println(failure.code + ": " + failure.getMessage());
      System.exit(1);
    } catch (Exception failure) {
      System.err.println(
          "Group user verification did not complete. Supply a valid group Object ID.");
      System.exit(1);
    }
  }
}
