package com.workbench.security;

import jakarta.servlet.http.*;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
public class EntraLoginController {
  private final EntraServiceClient entra;
  private final com.workbench.portal.PortalAuthentication portals;
  public EntraLoginController(EntraServiceClient entra){this(entra,null);}
  @org.springframework.beans.factory.annotation.Autowired
  public EntraLoginController(EntraServiceClient entra,com.workbench.portal.PortalAuthentication portals){this.entra=entra;this.portals=portals;}
  @GetMapping("/api/auth/config") public Object configuration(){return Map.of("mode",entra.enabled()?"backend":"msal","application",entra.application());}
  @GetMapping("/api/auth/entra/login") public void login(HttpServletRequest request,HttpServletResponse response)throws Exception{entra.login(request,response,false);}
  @GetMapping("/api/auth/entra/status") public Object status(HttpServletRequest request,HttpServletResponse response){
    if(!entra.configured())return Map.of("configured",false,"authenticated",false);
    try{entra.resolve(request,response);return Map.of("configured",true,"authenticated",true);}
    catch(com.workbench.shared.ApiException error){if(error.status==401)return Map.of("configured",true,"authenticated",false);throw error;}
  }
  @GetMapping("/api/auth/entra/callback/{app}") public void callback(@PathVariable String app,HttpServletRequest request,HttpServletResponse response)throws Exception{
    if(java.util.Set.of("pif-tr","pif-eam").contains(app)) {portals.callback(app,request,response);return;}
    if(!app.equals(entra.application()))throw com.workbench.shared.ApiException.bad("Application not permitted");entra.login(request,response,true);
  }
  @PostMapping("/api/entra-sync/notifications/{tenant}") public void webhook(@PathVariable String tenant,HttpServletRequest request,HttpServletResponse response)throws Exception{entra.webhook(tenant,request,response);}
}
