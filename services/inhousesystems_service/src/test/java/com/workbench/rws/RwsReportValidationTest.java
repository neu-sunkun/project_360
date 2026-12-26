package com.workbench.rws;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import org.junit.jupiter.api.Test;

class RwsReportValidationTest {
  @Test void datesTypesAndSingleDayDefaults() {
    var report=new RwsReportDefinition(null);
    var spec=report.validate(Json.map("action","OPENING","endDate","2026-10-23"),null);
    assertEquals("2026-10-23",spec.get("startDate"));
    assertEquals("2026-10-22T16:00:00Z",report.query(spec).parameters().get(0));
    assertEquals("2026-10-23T16:00:00Z",report.query(spec).parameters().get(1));
    for(var invalid:new java.util.Map[]{
      Json.map("action","UPDATE","endDate","2026-10-23"),
      Json.map("action","OPENING","endDate","2026-02-30"),
      Json.map("action","OPENING","startDate","2026-10-24","endDate","2026-10-23"),
      Json.map("action","OPENING","endDate",""),
      Json.map("action","OPENING","endDate","2026-10-23","table","arbitrary")})
      assertThrows(ApiException.class,()->report.validate(invalid,null));
  }
}
