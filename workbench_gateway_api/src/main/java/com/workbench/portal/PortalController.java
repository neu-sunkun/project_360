package com.workbench.portal;

import com.workbench.security.User;
import com.workbench.servicebridge.FeatureProxyController;
import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** Portal identities never enter Workbench RBAC or create Workbench sessions. */
@RestController
public class PortalController {
    private final PortalAuthentication auth;
    private final FeatureProxyController pif;
    public PortalController(PortalAuthentication auth,FeatureProxyController pif) { this.auth=auth;this.pif=pif; }
    @GetMapping("/api/portal/{portal}/auth/login")
    public void login(@PathVariable String portal,HttpServletRequest r,HttpServletResponse s) { auth.login(portal,r,s,false); }
    @PostMapping("/api/portal/{portal}/auth/logout")
    public Object logout(@PathVariable String portal,HttpServletRequest r,HttpServletResponse s) { auth.logout(portal,r,s);return Map.of("signedOut",true); }
    @PostMapping("/api/portal/{portal}/auth/switch")
    public void switchAccount(@PathVariable String portal,HttpServletRequest r,HttpServletResponse s) { auth.switchAccount(portal,r,s); }
    @RequestMapping("/api/portal/{portal}/**")
    public void data(@PathVariable String portal,HttpServletRequest r,HttpServletResponse s) throws Exception {
        // Authentication and exact-Origin/CSRF precede every downstream operation, even unknown routes.
        var actor=auth.identity(portal,r,s);
        r.setAttribute("user",new User("entra",actor.object().toString(),actor.name(),null,List.of(),
                Map.of("tid",actor.tenant().toString(),"application","pif-"+portal),""));
        r.setAttribute("portal.identity",actor);
        pif.proxy(r,s);
    }
}
