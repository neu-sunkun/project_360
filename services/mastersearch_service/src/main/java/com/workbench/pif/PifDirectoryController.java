package com.workbench.pif;

import com.workbench.servicebridge.ServiceTokenVerifier;
import com.workbench.shared.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

/**
 * Private lookups for pif-service, authorised only by its platform service JWT (ServiceAuthentication). The gateway
 * proxies only /api/master-search/**, so these routes are never reachable from the browser.
 */
@RestController
@RequestMapping("/internal/pif")
public class PifDirectoryController {
  final PifDirectoryRepository directory;

  public PifDirectoryController(PifDirectoryRepository directory) { this.directory = directory; }

  @GetMapping("/dealers")
  public Object dealers(@RequestParam(required = false) String email,
      @RequestParam(required = false) String trUserId, HttpServletRequest request) {
    requireCaller(request);
    if (email != null && trUserId != null)
      throw ApiException.bad("Provide either email or trUserId, not both");
    if (trUserId != null) return directory.dealersByTrUserId(trUserId);
    return directory.dealers(email);
  }

  @GetMapping("/accounts/{accountNumber}")
  public Object account(@PathVariable String accountNumber, HttpServletRequest request) {
    requireCaller(request);
    return directory.account(accountNumber);
  }

  /** Defence in depth: a feature-key request normalised onto this route never carries the verified caller. */
  static void requireCaller(HttpServletRequest request) {
    if (!(request.getAttribute(ServiceTokenVerifier.CALLER) instanceof String caller) || caller.isBlank())
      throw new ApiException(401, "Valid service credential required");
  }
}
