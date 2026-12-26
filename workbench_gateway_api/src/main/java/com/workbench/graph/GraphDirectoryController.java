package com.workbench.graph;

import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/entra/groups")
public class GraphDirectoryController {
  final MicrosoftGraphClient graph;
  final Env env;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  com.workbench.security.EntraServiceClient entra;

  public GraphDirectoryController(MicrosoftGraphClient graph, Env env) {
    this.graph = graph;
    this.env = env;
  }

  void requireAdmin(HttpServletRequest request) {
    User user = User.from(request);
    if (!"entra".equals(user.provider()) || !user.has("superadmin"))
      throw new ApiException(
          403,
          "FORBIDDEN",
          "An authenticated Entra superadmin is required to view the group directory");
    List<String> allowed = env.list("ENTRA_GRAPH_ADMIN_OIDS", "");
    if (!allowed.isEmpty() && allowed.stream().noneMatch(id -> id.equalsIgnoreCase(user.oid())))
      throw new ApiException(
          403, "FORBIDDEN", "This account is not permitted to view the group directory");
  }

  @GetMapping
  public Object groups(HttpServletRequest request) {
    requireAdmin(request);
    return entra!=null&&entra.enabled()?entra.privateJson("GET","groups",request,null):graph.groups().json();
  }

  @GetMapping("/status")
  public Object status(HttpServletRequest request) {
    requireAdmin(request);
    return entra!=null&&entra.enabled()?entra.privateJson("GET","graph-status",request,null):graph.configuration();
  }

  @GetMapping("/{groupId}/users")
  public Object users(@PathVariable String groupId, HttpServletRequest request) {
    requireAdmin(request);
    String id;try{id=java.util.UUID.fromString(groupId).toString();}catch(Exception invalid){throw new ApiException(400,"A valid Entra group Object ID is required");}
    return entra!=null&&entra.enabled()?entra.privateQuery("GET","group-users","?groupId="+id,request,null):graph.groupUsers(groupId).json();
  }
  @PostMapping("/sync") public Object sync(HttpServletRequest request){requireAdmin(request);if(entra==null||!entra.enabled())throw new ApiException(503,"Shared Entra service is not enabled");return entra.privateJson("POST","sync-request",request,null);}
  @GetMapping("/sync-status") public Object syncStatus(HttpServletRequest request){requireAdmin(request);if(entra==null||!entra.enabled())throw new ApiException(503,"Shared Entra service is not enabled");return entra.privateJson("GET","sync-status",request,null);}
}
