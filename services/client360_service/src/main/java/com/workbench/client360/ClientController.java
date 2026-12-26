package com.workbench.client360;

import com.workbench.configuration.Database;
import com.workbench.shared.ApiException;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/client-information")
public class ClientController {
  final ClientRepository clients;
  final GoldHistory history;
  final Database db;

  public ClientController(ClientRepository clients, GoldHistory history, Database db) {
    this.clients = clients;
    this.history = history;
    this.db = db;
  }

  @GetMapping("/source-status")
  public Object status() {
    return db.status("gold");
  }

  @GetMapping("/clients")
  public Object list(@RequestParam Map<String, String> params) {
    return clients.list(params);
  }

  @GetMapping("/account-categories")
  public Object categories() {
    return clients.categories();
  }

  @GetMapping("/accounts/{id}")
  public Object account(@PathVariable String id) {
    return found(clients.account(id), "Account not found");
  }

  @GetMapping("/accounts/{id}/history")
  public Object accountHistory(@PathVariable String id, @RequestParam Map<String, String> params) {
    return history.account(id, ClientRepository.page(params, "page", 0, 100000));
  }

  @GetMapping("/clients/by-account/{id}")
  public Object byAccount(@PathVariable String id) {
    return found(clients.client(id, true), "Client profile not found");
  }

  @GetMapping("/clients/{id}")
  public Object client(@PathVariable String id) {
    return found(clients.client(id, false), "Client profile not found");
  }

  @GetMapping("/clients/{id}/activity")
  public Object clientActivity(@PathVariable String id, @RequestParam Map<String, String> params) {
    return history.client(id, ClientRepository.page(params, "page", 0, 100000));
  }

  static Object found(Object record, String message) {
    if (record == null) throw new ApiException(404, message);
    return record;
  }
}
