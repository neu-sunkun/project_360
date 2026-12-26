package com.workbench;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.mastersearch.SearchRepository;

import com.workbench.shared.*;
import org.junit.jupiter.api.Test;

class SearchValuesTest {
  @Test
  void searchPatternAndDefinition() {
    assertEquals("AB%", SearchRepository.pattern("AB*"));
    assertEquals("AB^%^^^_", SearchRepository.pattern("AB%^_"));
    var body =
        Json.map(
            "criteria",
            java.util.List.of(
                Json.map("column", "accountStatus", "matchType", "EXACT", "value", " CLOSED ")),
            "resultColumns",
            java.util.List.of("clientName"),
            "sortColumn",
            "clientName");
    assertEquals(
        "CLOSED",
        Json.objects(SearchRepository.definition(body).get("criteria")).getFirst().get("value"));
    body.put("resultColumns", java.util.List.of("clientName", "clientName"));
    assertThrows(ApiException.class, () -> SearchRepository.definition(body));
  }

  @Test
  void revisionSerializationPreservesNullsAndOrder() {
    assertEquals("[\"001\",null,1]", Json.encode(java.util.Arrays.asList("001", null, 1)));
    assertEquals(64, Json.hash(java.util.Arrays.asList("001", null, 1)).length());
  }
}
