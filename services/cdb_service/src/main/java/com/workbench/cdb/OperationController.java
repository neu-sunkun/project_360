package com.workbench.cdb;
import com.workbench.security.User;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController public class OperationController {
  final CdbOperations operations;
  public OperationController(CdbOperations operations){this.operations=operations;}
  @GetMapping("/api/cdb/editor") public Object createModel(@RequestParam String type,HttpServletRequest r){User.from(r);return operations.editor(type,null);}
  @GetMapping("/api/cdb/accounts/{type}/{id}/editor") public Object editModel(@PathVariable String type,@PathVariable String id,HttpServletRequest r){User.from(r);return operations.editor(type,CdbQuery.id(id));}
  @GetMapping("/api/cdb/lookup") public Object lookup(@RequestParam String kind,@RequestParam String query,@RequestParam(required=false)String type,HttpServletRequest r){User.from(r);return operations.lookup(kind,query,type);}
  @GetMapping("/api/cdb/gold-accounts/{id}/preview") public Object goldAccount(@PathVariable int id,@RequestParam(required=false)String type,HttpServletRequest r){User.from(r);if(id<1)throw com.workbench.shared.ApiException.bad("Invalid GOLD account");return operations.goldPreview(id,type);}
  @GetMapping("/api/cdb/gold-customers/{id}/preview") public Object goldCustomer(@PathVariable int id,@RequestParam String type,@RequestParam String entity,HttpServletRequest r){User.from(r);if(id<1)throw com.workbench.shared.ApiException.bad("Invalid GOLD person");return operations.customerPreview(type,entity,id);}
  @PostMapping("/api/cdb/accounts/{type}") public Object create(@PathVariable String type,@RequestBody Map<String,Object> body,HttpServletRequest r){return operations.save(type,null,body,User.from(r));}
  @PostMapping("/api/cdb/accounts/{type}/{id}/changes") public Object edit(@PathVariable String type,@PathVariable String id,@RequestBody Map<String,Object> body,HttpServletRequest r){return operations.save(type,CdbQuery.id(id),body,User.from(r));}
  @GetMapping("/api/cdb/commands/{id}") public Object status(@PathVariable String id,HttpServletRequest r){return operations.commandStatus(CdbQuery.id(id),User.from(r));}
}
