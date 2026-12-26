package com.workbench;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.User;
import com.workbench.shared.Env;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ModuleRegistryTest {
  @Test void cachedMountReloadsOnReplacementAndSnapshotsDoNotShareMutableData(
      @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
    var path = java.nio.file.Files.writeString(directory.resolve("modules.json"),
        "{\"modules\":[{\"key\":\"cases\",\"roles\":[\"*\"]}]}");
    var registry = new ModuleRegistry(new Env(new MockEnvironment().withProperty("MODULES_CONFIG_PATH", path.toString())));
    var user = new User("entra", "fixture", null, null, List.of("reviewer"), Map.of(), "fixture");
    com.workbench.shared.Json.array(registry.all().getFirst().get("roles")).clear();
    assertTrue(registry.allows(user, Set.of("cases")));
    var replacement = java.nio.file.Files.writeString(directory.resolve("replacement.json"),
        "{\"modules\":[{\"key\":\"cases\",\"roles\":[\"admin\"]}]}");
    java.nio.file.Files.move(replacement, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    assertFalse(registry.allows(user, Set.of("cases")));
  }

  @Test void mountedRegistriesRetainUrlsButDoNotShareAuthoringRoles(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
    var path=directory.resolve("modules.json");
    java.nio.file.Files.writeString(path,"""
      {"modules":[{"key":"admin-decisions","path":"/workflow/decisions","manifestUrl":"/kept/manifest.json","roles":["superadmin","workflow-editor","workflow-publisher"]},
      {"key":"admin-workflows","path":"/workflow/workflows","roles":["superadmin","decision-editor"]}]}
      """);
    var modules=new ModuleRegistry(new Env(new MockEnvironment().withProperty("MODULES_CONFIG_PATH",path.toString()))).all();
    assertEquals(List.of("superadmin","decision-editor","decision-publisher"),modules.get(0).get("roles"));
    assertEquals("/kept/manifest.json",modules.get(0).get("manifestUrl"));
    assertEquals(List.of("superadmin","workflow-editor","workflow-publisher"),modules.get(1).get("roles"));
  }
  @Test void oldBusinessRolesAreRestrictedToSuperadmin() {
    assertEquals(List.of("superadmin"),ModuleRegistry.roleCodes(List.of("sup","ta","fin","cus","tr","pwm")));
    assertEquals(List.of("*"),ModuleRegistry.roleCodes(List.of("*")));
    assertEquals(List.of("maker","checker"),ModuleRegistry.roleCodes(List.of("maker","checker")));
    var registry=new ModuleRegistry(new Env(new MockEnvironment())).load();
    assertFalse(registry.containsKey("personas"));
    assertTrue(com.workbench.shared.Json.objects(registry.get("modules")).stream().flatMap(m->com.workbench.shared.Json.array(m.get("roles")).stream())
        .allMatch(role->List.of("*","admin","superadmin","workflow-editor","workflow-publisher","decision-editor","decision-publisher",
            "case-configuration-editor","case-configuration-publisher","email-template-editor","email-template-publisher").contains(role)));
  }
  @Test
  void accessIsFederatedAndOnlyManageModulesIsRemovedFromAdministration() {
    var modules = new ModuleRegistry(new Env(new MockEnvironment())).all();
    var access =
        modules.stream().filter(m -> "access".equals(m.get("key"))).findFirst().orElseThrow();
    assertEquals("federated", access.get("type"));
    assertEquals("/admin/access", access.get("path"));
    assertEquals("/ui/admin/manifest.json", access.get("manifestUrl"));
    assertEquals(List.of("admin", "superadmin"), access.get("roles"));
    assertFalse(modules.stream().anyMatch(m -> "admin-modules".equals(m.get("key"))));
    var protectedRoutes =
        Map.of(
            "admin-executions", "/workflow/executions",
            "admin-dead-letters", "/workflow/dead-letters",
            "admin-workflows", "/workflow/workflows",
            "admin-decisions", "/workflow/decisions",
            "admin-email-templates", "/workflow/email-templates",
            "admin-case-configuration", "/workflow/case-configuration",
            "admin-business-calendars", "/workflow/business-calendars");
    protectedRoutes.forEach(
        (key, path) -> {
          var existing =
              modules.stream().filter(m -> key.equals(m.get("key"))).findFirst().orElseThrow();
          assertEquals(path, existing.get("path"));
          assertEquals("local", existing.get("type"));
          assertEquals("workflow-platform", existing.get("appId"));
          String prefix=Map.of("admin-workflows","workflow","admin-decisions","decision",
              "admin-case-configuration","case-configuration","admin-email-templates","email-template").get(key);
          // Workflow operations pages are read-only for admin; the Workflow Service enforces the same roles.
          var operations=Set.of("admin-executions","admin-dead-letters");
          assertEquals(operations.contains(key)?List.of("admin","superadmin"):prefix==null?List.of("superadmin"):List.of("superadmin",prefix+"-editor",prefix+"-publisher"),existing.get("roles"));
        });
    var hidden =
        modules.stream()
            .filter(m -> "admin-processes".equals(m.get("key")))
            .findFirst()
            .orElseThrow();
    assertEquals(false, hidden.get("showInNavigation"));
    assertEquals(List.of("admin", "superadmin"), hidden.get("roles"));
  }

  @Test void mountedConfigurationModulesRetainUrlsAndIsolateTheirRolePairs(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
    var path=directory.resolve("modules.json");
    java.nio.file.Files.writeString(path,"""
      {"modules":[{"key":"admin-case-configuration","path":"/workflow/case-configuration","manifestUrl":"/kept/cases.json",
      "roles":["superadmin","workflow-editor","email-template-editor"]},
      {"key":"admin-email-templates","path":"/workflow/email-templates","roles":["superadmin","case-configuration-publisher"]}]}
      """);
    var modules=new ModuleRegistry(new Env(new MockEnvironment().withProperty("MODULES_CONFIG_PATH",path.toString()))).all();
    assertEquals(List.of("superadmin","case-configuration-editor","case-configuration-publisher"),modules.get(0).get("roles"));
    assertEquals("/kept/cases.json",modules.get(0).get("manifestUrl"));
    assertEquals(List.of("superadmin","email-template-editor","email-template-publisher"),modules.get(1).get("roles"));
  }
}
