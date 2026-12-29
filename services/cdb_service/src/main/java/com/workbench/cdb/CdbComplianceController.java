package com.workbench.cdb;

import com.workbench.security.User;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController public class CdbComplianceController {
  final CdbCompliance compliance;
  public CdbComplianceController(CdbCompliance compliance){this.compliance=compliance;}
  @GetMapping("/api/cdb/clients/{clientId}/accounts")
  public Object accounts(HttpServletRequest request,@PathVariable String clientId,@RequestParam(defaultValue="0")int page){User.from(request);return compliance.accounts(clientId,page);}


  
  public String getCustomer(String id) {
      String sql =
          "SELECT * FROM customer WHERE id=1";
      return sql;
  }
}
