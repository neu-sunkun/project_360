package com.workbench.rbac;
import com.workbench.configuration.Database;
import com.workbench.security.TokenVerifier;
import com.workbench.shared.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class WorkflowRbacControllerTest{
    @Test void taskRolesRequiresServiceCredential() {
        var environment=new org.springframework.mock.env.MockEnvironment().withProperty("SERVICE_AUTH_MODE","jwt");
        var db=mock(Database.class);var users=mock(TokenVerifier.class);
        var controller=new WorkflowRbacController(db,new Env(environment),users);
        controller.serviceTokens=mock(com.workbench.security.ServiceTokens.class);
        doThrow(new ApiException(403,"Service token required")).when(controller.serviceTokens).requireRequest("rbac.context");
        var failure=assertThrows(ApiException.class,()->controller.lookup(null,null,Map.of("action","task-roles")));
        assertEquals(403,failure.status);
        verifyNoInteractions(db,users);
        verify(controller.serviceTokens).requireRequest("rbac.context");
    }
    @Test void jwtModeDoesNotFallBackToOldKeyOrUserToken() {
        var environment=new org.springframework.mock.env.MockEnvironment().withProperty("SERVICE_AUTH_MODE","jwt");
        var db=mock(Database.class);var users=mock(TokenVerifier.class);
        var controller=new WorkflowRbacController(db,new Env(environment),users);
        controller.serviceTokens=mock(com.workbench.security.ServiceTokens.class);
        doThrow(new ApiException(403,"Service token required")).when(controller.serviceTokens).requireRequest("rbac.identity");
        assertThrows(ApiException.class,()->controller.lookup("old-valid-key","Bearer user-token",Map.of("action","identity")));
        verifyNoInteractions(db,users);
        verify(controller.serviceTokens).requireRequest("rbac.identity");
    }
    @Test void privateLookupsRequireServiceCredentialBeforeAnyDatabaseOrTokenCall()throws Exception{
        Path key=Files.createTempFile("workflow-rbac-fixture-",".key");Files.writeString(key,"synthetic_workflow_service_key_12345678901234567890");
        try{
            var environment=new StandardEnvironment();environment.getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("EXECUTION_RECOVERY_GATEWAY_KEY_FILE",key.toString())));
            var db=mock(Database.class);var tokens=mock(TokenVerifier.class);var controller=new WorkflowRbacController(db,new Env(environment),tokens);
            assertThrows(ApiException.class,()->controller.lookup(null,"Bearer fixture",Map.of("action","identity")));
            assertThrows(ApiException.class,()->controller.lookup("spoofed",null,Map.of("action","groups")));
            verifyNoInteractions(db,tokens);
        }finally{Files.deleteIfExists(key);}
    }
}
