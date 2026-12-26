package com.workbench.rbac;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.workbench.security.User;
import com.workbench.shared.Json;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ModuleAccessControllerTest {
  @Test void staticModuleEndpointsDoNotFallThroughToGenericRbacResources()throws Exception {
    var policies=mock(ModuleAccessService.class);var rbac=mock(RbacService.class);
    var user=new User("entra","fixture","Fixture",null,List.of(),Map.of(),"fixture");
    var mvc=MockMvcBuilders.standaloneSetup(new RbacController(rbac),new ModuleAccessController(policies)).build();
    when(policies.list(user)).thenReturn(Json.map("items",List.of(),"canManage",true));
    var body=Json.map("auditNote","Fixture","version","fixture","reset",true);
    when(policies.update(eq(user),eq("request-fixture"),eq("private"),anyMap())).thenReturn(Json.map("saved",true));
    mvc.perform(get("/api/rbac/module-access").requestAttr("user",user)).andExpect(status().isOk()).andExpect(jsonPath("$.canManage").value(true));
    mvc.perform(patch("/api/rbac/module-access/private").requestAttr("user",user).requestAttr("requestId","request-fixture").contentType("application/json").content(Json.encode(body))).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true));
    verify(policies).update(eq(user),eq("request-fixture"),eq("private"),eq(body));verifyNoInteractions(rbac);
  }
}
