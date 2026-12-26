package com.workbench.client360;

import com.workbench.configuration.Database;
import com.workbench.shared.Json;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BusinessDateController {
  private final Database db;

  public BusinessDateController(Database db) {
    this.db = db;
  }

  @GetMapping("/internal/business-date")
  public Object businessDate() {
    var rows = db.query("gold", "select lbusdt from ca.subs8_datepf limit 2");
    return Json.map("businessDate", rows.size() == 1 ? rows.getFirst().get("lbusdt") : null);
  }
}
