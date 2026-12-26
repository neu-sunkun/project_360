package com.workbench.pif;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.security.User;
import com.workbench.shared.Json;
import java.util.*;
import org.junit.jupiter.api.Test;

class PifActionNameTest {
  @Test void statusAndAuditUseDisplayNameAndRetainObjectId() {
    var user = new User("entra", "fixture-oid", "Fixture Operator", "signin@example.invalid",
        List.of(), Map.of("email", "contact@example.invalid"), "fixture");
    var record = Json.map("statusHistory", new ArrayList<>(), "auditLog", new ArrayList<>());
    PifController.status(record, "Verified", PifController.actor(user), "Fixture verification");
    PifController.audit(record, "verification_decision", PifController.actor(user), Map.of());
    for (String key : List.of("statusHistory", "auditLog")) {
      var entry = Json.objects(record.get(key)).getFirst();
      assertEquals("Fixture Operator", entry.get("byName"));
      assertEquals("fixture-oid", entry.get("byOid"));
    }
  }
}
