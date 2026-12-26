package com.workbench.rbac;

import com.workbench.security.User;
import com.workbench.shared.Json;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/rbac")
public class RbacController {
  private final RbacService service;
  public RbacController(RbacService service) { this.service=service; }
  @GetMapping("/dashboard") public Object dashboard(HttpServletRequest request) { return service.dashboard(User.from(request)); }
  @GetMapping("/{type}") public Object list(HttpServletRequest request,@PathVariable String type,
      @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="1") int page,
      @RequestParam(defaultValue="25") int size,@RequestParam(defaultValue="") String groupId,@RequestParam(defaultValue="") String userId,@RequestParam(defaultValue="") String source) {
    return service.list(User.from(request),type,search,page,size,groupId,userId,source);
  }
  @PostMapping("/{type}") public Object create(HttpServletRequest request,@PathVariable String type,@RequestBody Map<String,Object> body) {
    return service.create(User.from(request),Json.text(request.getAttribute("requestId")),type,body);
  }
  @PatchMapping("/{type}/{id}") public Object update(HttpServletRequest request,@PathVariable String type,@PathVariable String id,@RequestBody Map<String,Object> body) {
    return service.update(User.from(request),Json.text(request.getAttribute("requestId")),type,id,body);
  }
  @DeleteMapping("/{type}/{id}") public Object remove(HttpServletRequest request,@PathVariable String type,@PathVariable String id,@RequestBody Map<String,Object> body) {
    return service.remove(User.from(request),Json.text(request.getAttribute("requestId")),type,id,body);
  }
}
