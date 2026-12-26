package com.workbench.rbac;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ModuleAccessStoreTest {
  @Test void missingMigrationOrMalformedPolicyNeverFallsBackToPermissiveDefaults() {
    var env=new Env(new MockEnvironment().withProperty("ENTRA_ACCESS_DATABASE_URL","postgresql://fixture:fixture@localhost/entra_access"));
    var db=mock(Database.class);var cache=new RbacAccessCache(db,env);
    var store=new ModuleAccessStore(db,env,cache);
    var user=new User("entra","20000000-0000-0000-0000-000000000001","Fixture",null,List.of("reviewer"),Map.of("tid","10000000-0000-0000-0000-000000000001"),"fixture");
    when(db.query(eq("entra_access"),anyString(),any())).thenThrow(mock(Database.DatabaseFailure.class));
    assertEquals(503,assertThrows(ApiException.class,()->store.forUser(user)).status);
    for(Object corrupt:List.of("not-an-object",Json.map("private",Json.map("roles",List.of("*","reviewer"))),Json.map("private",Json.map("roles",List.of(1)))))
      assertEquals(503,assertThrows(ApiException.class,()->ModuleAccessStore.rules(corrupt)).status);
  }
}
