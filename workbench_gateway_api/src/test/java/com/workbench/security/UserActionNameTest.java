package com.workbench.security;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class UserActionNameTest {
  User user(String name) {
    return new User("entra", "fixture-object-id", name, "signin@example.invalid",
        List.of("reviewer"), Map.of("email", "contact@example.invalid"), "fixture-session");
  }

  @Test void stampsVerifiedDisplayNameWithoutChangingIdentityOrContact() {
    User user = user("  Fixture 操作员  ");
    assertEquals("Fixture 操作员", user.actionName());
    assertEquals("signin@example.invalid", user.username());
    assertEquals("entra:fixture-object-id", user.ownerKey());
    assertEquals("contact@example.invalid", user.claims().get("email"));
  }

  @Test void missingDisplayNameFallsBackToStableIdNeverEmail() {
    for (String name : Arrays.asList(null, "", " \t "))
      assertEquals("fixture-object-id", user(name).actionName());
  }
}
