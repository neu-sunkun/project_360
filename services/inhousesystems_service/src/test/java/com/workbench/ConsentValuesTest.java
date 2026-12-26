package com.workbench;

import static org.junit.jupiter.api.Assertions.*;


import com.workbench.pdpa.ConsentValues;
import com.workbench.shared.*;
import org.junit.jupiter.api.Test;

class ConsentValuesTest {
  @Test
  void datesAndUtf8Limits() {
    assertEquals("29/02/2024", ConsentValues.date("2024-02-29"));
    assertEquals("30/09/2026", ConsentValues.date("30/09/2026"));
    assertThrows(ApiException.class, () -> ConsentValues.date("2025-02-29"));
    assertThrows(ApiException.class, () -> ConsentValues.bounded("姓名姓名", "Name", 7, false, 422));
  }

  @Test
  void revisionSerializationPreservesNullsAndOrder() {
    assertEquals("[\"001\",null,1]", Json.encode(java.util.Arrays.asList("001", null, 1)));
    assertEquals(64, Json.hash(java.util.Arrays.asList("001", null, 1)).length());
  }
}
