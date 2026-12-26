package com.workbench.rbac;

import com.workbench.security.User;
import com.workbench.shared.Json;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/rbac/request-type-access")
public class RequestTypeAccessController {
  private final RequestTypeAccessService service;

  public RequestTypeAccessController(RequestTypeAccessService service) {
    this.service = service;
  }

  @GetMapping
  public Object list(HttpServletRequest request) {
    return service.list(User.from(request));
  }

  @PatchMapping("/{roleCode}")
  public Object update(HttpServletRequest request, @PathVariable String roleCode, @RequestBody Map<String,Object> body) {
    return service.update(User.from(request), Json.text(request.getAttribute("requestId")), roleCode, body);
  }
}
