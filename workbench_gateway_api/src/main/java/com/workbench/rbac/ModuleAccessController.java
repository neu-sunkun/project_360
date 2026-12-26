package com.workbench.rbac;

import com.workbench.security.User;
import com.workbench.shared.Json;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/rbac/module-access")
public class ModuleAccessController {
  private final ModuleAccessService service;
  public ModuleAccessController(ModuleAccessService service){this.service=service;}
  @GetMapping public Object list(HttpServletRequest request){return service.list(User.from(request));}
  @PatchMapping("/{key}") public Object update(HttpServletRequest request,@PathVariable String key,@RequestBody Map<String,Object> body){
    return service.update(User.from(request),Json.text(request.getAttribute("requestId")),key,body);
  }
}
