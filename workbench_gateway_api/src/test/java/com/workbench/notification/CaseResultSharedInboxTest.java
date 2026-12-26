package com.workbench.notification;

import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercises the unchanged deployed shared-inbox image against isolated fixture persistence. */
@EnabledIfEnvironmentVariable(named="CASE_RESULT_TEST_INBOX_URL",matches="http://.*")
class CaseResultSharedInboxTest {
    @TempDir Path directory;
    @Test @SuppressWarnings("unchecked") void resultUsesSharedInboxReceiptsAndSurvivesGatewayRecreationAndClearAll() throws Exception {
        Path key=directory.resolve("inbox.key");Files.writeString(key,"fixture-case-result-inbox-key-000000000000");
        var env=new Env(new MockEnvironment().withProperty("INBOX_SERVICE_URL",System.getenv("CASE_RESULT_TEST_INBOX_URL"))
                .withProperty("INBOX_SERVICE_KEY_FILE",key.toString()));
        var client=new InboxServiceClient(env);ObjectProvider<InboxServiceClient> provider=mock(ObjectProvider.class);when(provider.getIfAvailable()).thenReturn(client);
        var inbox=new Notifications(null,new ModuleRegistry(env));inbox.remote(provider);
        String owner=UUID.randomUUID().toString();var creator=new User("keycloak",owner,"Fixture","fixture@example.invalid",List.of("sup"),Map.of(),owner);
        var controller=new CaseResultController(env,inbox);
        var event=Json.map("eventId",UUID.randomUUID().toString(),"caseId","7","caseNumber","FIX-7","creatorId","keycloak:"+owner,"status","COMPLETED");
        assertEquals(201,controller.accept(event).getStatusCode().value());assertEquals(200,controller.accept(event).getStatusCode().value());
        assertEquals(1,Json.array(inbox.list(creator,30,0)).size());
        var other=new User("keycloak",UUID.randomUUID().toString(),"Other","fixture@example.invalid",List.of("sup"),Map.of(),"other");
        assertEquals(0,Json.array(inbox.list(other,30,0)).size());
        inbox.clear(creator);
        var restarted=new Notifications(null,new ModuleRegistry(env));restarted.remote(provider);
        assertEquals(200,new CaseResultController(env,restarted).accept(event).getStatusCode().value());
        assertEquals(0,Json.array(restarted.list(creator,30,0)).size());
    }
}
