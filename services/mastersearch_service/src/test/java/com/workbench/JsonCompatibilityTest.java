package com.workbench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.workbench.shared.Json;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class JsonCompatibilityTest {
  @Test
  void preservesStoredPayloadBytesAndReceiptHashesAcrossBootUpgrade() {
    var payload = Json.map(
        "eventId", "fixture",
        "at", OffsetDateTime.parse("2026-10-28T09:30:00+08:00"),
        "amount", new BigDecimal("12.50"),
        "note", "雪 / <>&",
        "optional", null);
    String stored = "{\"eventId\":\"fixture\",\"at\":\"2026-10-28T09:30:00+08:00\","
        + "\"amount\":12.50,\"note\":\"雪 / <>&\",\"optional\":null}";

    assertEquals(stored, Json.encode(payload));
    assertEquals("3cb35f85154bc5ceecfb70b0b1d9844f6ac15c1d6d500db494013521ad5357f5",
        Json.hash(payload));
    var restored = Json.object(Json.decode(stored));
    assertEquals("2026-10-28T09:30:00+08:00", restored.get("at"));
    assertEquals("雪 / <>&", restored.get("note"));
    assertNull(restored.get("optional"));
  }
}
