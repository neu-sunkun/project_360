package com.workbench.cdb;

import com.workbench.security.User;
import com.workbench.shared.Json;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

/** Authenticated CDB/GOLD reads and deployment capability metadata. */
@RestController
public class WorkspaceController {
  final CdbRepository repository;
  final CdbHistory history;
  final WriteDatabase writes;
  public WorkspaceController(CdbRepository repository,CdbHistory history,WriteDatabase writes){this.repository=repository;this.history=history;this.writes=writes;}
  @GetMapping("/api/cdb/workspace")
  public Object workspace(HttpServletRequest request) {
    User.from(request);
    boolean operational=writes!=null&&writes.configured();
    return Json.map("service", "cdb", "contractVersion", 1, "mode", operational?"LIVE_OPERATIONS":"LIVE_READ_ONLY",
        "operationalFeatures", operational, "accountTypes",
        List.of("individual", "joint", "corporate", "third-party", "estate-trustee", "da-sub"));
  }
  @GetMapping("/api/cdb/accounts")
  public Object accounts(HttpServletRequest request, @RequestParam String type, @RequestParam(defaultValue="") String query,
      @RequestParam(defaultValue="all") String aml, @RequestParam(defaultValue="all") String tax,
      @RequestParam(defaultValue="all") String status, @RequestParam(defaultValue="25") int limit,
      @RequestParam(defaultValue="0") int offset, @RequestParam(defaultValue="") String riskTags,
      @RequestParam(defaultValue="false") boolean includeRiskTags) {
    User.from(request);
    return repository.accounts(type, query, aml, tax, status, limit, offset, riskTags, includeRiskTags);
  }
  @GetMapping("/api/cdb/accounts/{type}/{id}")
  public Object detail(HttpServletRequest request,@PathVariable String type,@PathVariable String id){User.from(request);return repository.detail(type,CdbQuery.id(id));}
  @GetMapping("/api/cdb/accounts/{type}/{id}/related")
  public Object related(HttpServletRequest request,@PathVariable String type,@PathVariable String id,@RequestParam String holder,@RequestParam(defaultValue="25")int limit,@RequestParam(defaultValue="0")int offset){User.from(request);return repository.related(type,CdbQuery.id(id),CdbQuery.id(holder),limit,offset);}
  @GetMapping({"/api/cdb/history","/api/cdb/reports"})
  public Object history(HttpServletRequest request,@RequestParam String type,@RequestParam(required=false)String accountId,@RequestParam(defaultValue="all")String event,@RequestParam(defaultValue="all")String subject,@RequestParam(required=false)String from,@RequestParam(required=false)String to,@RequestParam(defaultValue="25")int limit,@RequestParam(defaultValue="0")int offset,@RequestParam(required=false)String cutoff,@RequestParam(defaultValue="false")boolean grouped){User.from(request);UUID id=accountId==null||accountId.isBlank()?null:CdbQuery.id(accountId);boolean report=request.getRequestURI().endsWith("/reports");return grouped&&!report?history.grouped(type,id,event,subject,from,to,limit,offset,cutoff):history.read(type,id,event,subject,from,to,limit,offset,report,cutoff);}
}

