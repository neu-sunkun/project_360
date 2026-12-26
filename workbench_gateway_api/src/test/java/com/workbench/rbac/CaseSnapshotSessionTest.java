package com.workbench.rbac;
import com.workbench.configuration.Database;
import com.workbench.security.*;
import com.workbench.shared.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CaseSnapshotSessionTest {
    @TempDir Path directory;
    String key="fixture_case_snapshot_key_000000000000000000000";
    String tenant="11111111-1111-4111-8111-111111111111",oid="22222222-2222-4222-8222-222222222222";
    Sessions sessions;WorkflowRbacController controller;User user;Map<String,Object> record;
    @BeforeEach void setup() throws Exception {
        Path file=directory.resolve("gateway.key");Files.writeString(file,key);
        var env=new Env(new MockEnvironment().withProperty("EXECUTION_RECOVERY_GATEWAY_KEY_FILE",file.toString()).withProperty("ENTRA_TENANT_ID",tenant));
        sessions=spy(new Sessions(env));user=new User("entra",oid,"Fixture","",List.of(),Map.of(),oid);
        record=sessions.authenticate(user,null,false);controller=new WorkflowRbacController(mock(Database.class),env,mock(TokenVerifier.class));controller.sessions=sessions;
    }
    Map<String,Object> body(){return Json.map("action","case-session","actor","entra-"+tenant+"-"+oid,"sessionId",record.get("sessionId"));}
    @Test void sessionReadDoesNotTouchIdleActivityAndExpiryOrRevocationReturnsInvalid(){
        Object before=record.get("lastActivityAt");var result=Json.object(controller.lookup(key,null,body()));
        assertEquals(true,result.get("valid"));assertEquals(before,record.get("lastActivityAt"));
        verify(sessions,times(1)).authenticate(any(),any(),anyBoolean());
        record.put("lastActivityAt",0);assertEquals(false,Json.object(controller.lookup(key,null,body())).get("valid"));
        sessions.revoke(Json.text(record.get("sessionId")));assertEquals(false,Json.object(controller.lookup(key,null,body())).get("valid"));
    }
    @Test void wrongOwnerOrPrivateKeyCannotAuthorizeASnapshot(){
        var body=body();body.put("actor","entra-"+tenant+"-33333333-3333-4333-8333-333333333333");
        assertEquals(false,Json.object(controller.lookup(key,null,body)).get("valid"));
        assertThrows(ApiException.class,()->controller.lookup(null,null,body()));
    }
}
