package com.workbench.client360;

import com.workbench.shared.*;
import org.springframework.web.bind.annotation.*;

/** Service-only routes over the feature channel (permissions in ServiceChannel.allowed); never proxied by the gateway. */
@RestController
public class AccountScopeController {
  final ClientRepository clients;

  public AccountScopeController(ClientRepository clients) {
    this.clients = clients;
  }

  @GetMapping("/internal/account-scope")
  public Object scope() {
    return Json.map("value", Resources.text("sql/clientdata-eligible.sql"));
  }

  @GetMapping("/internal/accounts/{accountNumber}/contact")
  public Object contact(@PathVariable String accountNumber) {
    return clients.contact(accountNumber);
  }
}
