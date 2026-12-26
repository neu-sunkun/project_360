package com.workbench.export;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.security.User;
import com.workbench.shared.Json;
import java.util.*;
import java.util.function.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class ReportRegistryTest {
  @Test
  void featureReportBeanCarriesVersionAndPrincipal() {
    ReportDefinition feature =
        new ReportDefinition() {
          public String key() {
            return "fixture-report";
          }

          public int version() {
            return 2;
          }

          public Map<String, Object> validate(Map<String, Object> input, User user) {
            assertTrue(user.has("sup"));
            return input;
          }

          public List<Map<String, Object>> columns(Map<String, Object> input) {
            return List.of(Json.map("key", "number", "label", "Number"));
          }

          public void rows(
              Map<String, Object> input,
              Map<String, Object> principal,
              Consumer<Map<String, Object>> sink,
              BooleanSupplier cancelled) {
            assertEquals("fixture", principal.get("oid"));
            if (!cancelled.getAsBoolean()) sink.accept(Json.map("number", 1));
          }
        };
    var beans = new StaticListableBeanFactory(Map.of("report", feature));
    ReportAdapters adapters =
        new ReportAdapters(null, null, beans.getBeanProvider(ReportDefinition.class));
    assertEquals(2, adapters.version("fixture-report"));
    var user =
        new User("keycloak", "fixture", "Fixture", null, List.of("sup"), Map.of(), "fixture");
    var spec = adapters.validate("fixture-report", Map.of(), user);
    var rows = new ArrayList<Map<String, Object>>();
    adapters.execute(
        "fixture-report", spec, null, rows::add, () -> false, Json.map("oid", "fixture"));
    assertEquals(1, rows.size());
    assertEquals("Number", adapters.columns("fixture-report", spec).getFirst().get("label"));
  }
}
