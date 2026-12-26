package com.workbench.servicebridge;
import com.workbench.shared.Json;
import org.springframework.web.bind.annotation.*;
import com.workbench.cdb.ReadDatabase;
import com.workbench.cdb.WriteDatabase;

@RestController
public class ServiceHealth {
  private final ServiceChannel channel;
  private final ReadDatabase db;
  private final WriteDatabase writes;
  public ServiceHealth(ServiceChannel channel,ReadDatabase db,WriteDatabase writes) { this.channel = channel; this.db=db;this.writes=writes; }
  @GetMapping("/health") public Object health() { return Json.map("status", "up", "service", "cdb"); }
  @GetMapping("/ready") public Object ready() { channel.ready(); db.ready(); if(writes.configured())writes.ready(); return health(); }
}
