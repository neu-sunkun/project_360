package com.workbench.navigation;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.rbac.RbacService;
import com.workbench.security.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

class NavigationRbacTest {
  @Test void moduleVisibilityAndProfilesUseResolvedRolesAndDatabaseCatalogue() {
    var env=new Env(new MockEnvironment());var rbac=mock(RbacService.class);
    var catalogue=List.of(Json.map("key","reviewer","label","Reviewer"),Json.map("key","custom_role","label","Custom role"));
    when(rbac.roleCatalogue(any())).thenReturn(catalogue);
    var controller=new NavigationController(env,mock(Sessions.class),new ModuleRegistry(env),rbac);
    for(String role:List.of("reviewer","admin","superadmin","workflow-editor","workflow-publisher","decision-editor","decision-publisher",
        "case-configuration-editor","case-configuration-publisher","email-template-editor","email-template-publisher")) {
      var user=new User("entra","fixture","Fixture",null,List.of(role),Map.of(),"fixture");
      var request=new MockHttpServletRequest();request.setAttribute("user",user);request.setAttribute("session",Json.map("sessionId","fixture"));
      var response=Json.object(controller.modules(request));var modules=Json.objects(response.get("modules"));
      assertEquals(catalogue,response.get("personas"));
      assertEquals(List.of(role),Json.object(controller.me(request)).get("roles"));
      assertEquals(List.of("admin","superadmin").contains(role),modules.stream().anyMatch(m->"access".equals(m.get("key"))));
      assertEquals(List.of("superadmin","workflow-editor","workflow-publisher").contains(role),modules.stream().anyMatch(m->"admin-workflows".equals(m.get("key"))));
      assertEquals(List.of("superadmin","decision-editor","decision-publisher").contains(role),modules.stream().anyMatch(m->"admin-decisions".equals(m.get("key"))));
      assertEquals(List.of("superadmin","case-configuration-editor","case-configuration-publisher").contains(role),modules.stream().anyMatch(m->"admin-case-configuration".equals(m.get("key"))));
      assertEquals(List.of("superadmin","email-template-editor","email-template-publisher").contains(role),modules.stream().anyMatch(m->"admin-email-templates".equals(m.get("key"))));
      for(String operations:List.of("admin-executions","admin-processes","admin-dead-letters"))
        assertEquals(List.of("admin","superadmin").contains(role),modules.stream().anyMatch(m->operations.equals(m.get("key"))),operations+" for "+role);
      assertTrue(modules.stream().anyMatch(m->"cases".equals(m.get("key"))));
    }
  }
}
