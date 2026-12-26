package com.workbench.tools;

import com.workbench.graph.MicrosoftGraphClient;
import com.workbench.shared.*;
import java.nio.file.*;
import org.springframework.core.env.StandardEnvironment;

/** Local operator command, not an authentication bypass or a public HTTP route. */
public class ListEntraGroups {
  public static void main(String[] args) {
    try {
      if (args.length != 1) throw new IllegalArgumentException();
      Path destination = Path.of(args[0]).toAbsolutePath().normalize();
      Path allowed = Path.of(".local").toAbsolutePath().normalize();
      if (!destination.startsWith(allowed)
          || !destination.getFileName().toString().endsWith(".json"))
        throw new IllegalArgumentException();
      if (Files.exists(destination)) throw new IllegalArgumentException();
      Env.loadLocalFile();
      var client = new MicrosoftGraphClient(new Env(new StandardEnvironment()));
      var result = client.groups();
      Files.createDirectories(destination.getParent());
      Files.writeString(
          destination,
          Json.encode(result.json()),
          StandardOpenOption.CREATE_NEW,
          StandardOpenOption.WRITE);
      System.out.println(
          "Retrieved "
              + result.items().size()
              + " groups. Saved the complete catalogue to "
              + destination
              + ". No RBAC changes were applied.");
    } catch (ApiException failure) {
      System.err.println(failure.code + ": " + failure.getMessage());
      System.exit(1);
    } catch (Exception failure) {
      System.err.println(
          "Group retrieval did not complete. Choose a new JSON file under .local; existing output"
              + " is never overwritten.");
      System.exit(1);
    }
  }
}
