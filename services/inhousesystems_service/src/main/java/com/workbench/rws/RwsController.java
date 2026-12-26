package com.workbench.rws;

import com.workbench.security.User;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inhouse-systems/rws")
public class RwsController {
  final RwsRepository rws;
  final RwsReportDefinition reports;
  public RwsController(RwsRepository rws,RwsReportDefinition reports) { this.rws=rws; this.reports=reports; }
  @PostMapping("/reports/preview") public Object preview(@RequestBody Map<String,Object> body,HttpServletRequest request) { return reports.preview(body,User.from(request)); }
  @GetMapping("/channels") public Object channels() { return rws.channels(); }
  @GetMapping("/accounts") public Object accounts(@RequestParam Map<String,String> query) { return rws.accounts(query); }
  @GetMapping("/clients/{id}/acknowledgments") public Object client(@PathVariable String id,@RequestParam(defaultValue="0") int page) { return rws.clientAcknowledgments(id,page); }
  @GetMapping("/available-accounts") public Object available(@RequestParam(defaultValue="") String prefix) { return rws.suggestions(prefix.trim(),false); }
  @GetMapping("/available-accounts/{account}") public Object availableDetail(@PathVariable String account) { return rws.available(account); }
  @GetMapping("/existing-accounts") public Object existing(@RequestParam(defaultValue="") String prefix) { return rws.suggestions(prefix.trim(),true); }
  @GetMapping("/existing-accounts/record") public Object record(@RequestParam String accountNumber,@RequestParam String revision) { return rws.existing(accountNumber,revision); }
  @GetMapping("/history") public Object history() { return rws.history(); }
  @PostMapping("/inputs") public Object create(@RequestBody Map<String,Object> body,HttpServletRequest request) { return rws.write("CREATE",body,User.from(request)); }
  @PutMapping("/inputs") public Object update(@RequestBody Map<String,Object> body,HttpServletRequest request) { return rws.write("UPDATE",body,User.from(request)); }
  @DeleteMapping("/inputs") public Object delete(@RequestBody Map<String,Object> body,HttpServletRequest request) { return rws.write("DELETE",body,User.from(request)); }
}
