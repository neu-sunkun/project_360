package com.workbench.notification;

import com.workbench.shared.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CaseResultControllerTest {
    @TempDir Path directory;
    final String tenant="11111111-1111-4111-8111-111111111111",oid="22222222-2222-4222-8222-222222222222";
    final String key="fixture-case-result-service-key-000000000000";
    Notifications inbox;Env env;CaseResultController controller;
    Map<String,Object> event() {return Json.map("eventId",UUID.randomUUID().toString(),"caseId","7","caseNumber","FIX-7","creatorId","entra-"+tenant+"-"+oid,"status","COMPLETED");}
    @BeforeEach void setup() throws Exception {
        Path file=directory.resolve("gateway.key");Files.writeString(file,key);
        env=mock(Env.class);when(env.get("EXECUTION_RECOVERY_GATEWAY_KEY_FILE")).thenReturn(file.toString());when(env.get("ENTRA_TENANT_ID")).thenReturn(tenant);
        inbox=mock(Notifications.class);when(inbox.normalize(anyMap())).thenAnswer(call->call.getArgument(0));when(inbox.cases(anyList())).thenReturn(1);
        controller=new CaseResultController(env,inbox);
    }
    @Test void missingOrWrongPrivateKeyCannotPublishEvenWithAnActorHeader() {
        var request=new MockHttpServletRequest();request.addHeader("X-Actor","superadmin");
        assertThrows(ApiException.class,()->controller.receive(event(),request));
        request.addHeader("X-Workflow-Service-Key","wrong");assertThrows(ApiException.class,()->controller.receive(event(),request));verifyNoInteractions(inbox);
    }
    @Test void originalTenantCreatorIsTheOnlyRecipientAndResultHasANamespacedStableId() {
        var event=event();var request=new MockHttpServletRequest();request.addHeader("X-Workflow-Service-Key",key);
        assertEquals(201,controller.receive(event,request).getStatusCode().value());
        var capture=org.mockito.ArgumentCaptor.forClass(Map.class);verify(inbox).normalize(capture.capture());
        var n=capture.getValue();assertEquals("case-result:"+event.get("eventId"),n.get("eventId"));assertEquals("case-result",n.get("eventType"));
        assertEquals(Json.map("provider","entra","oid",oid),n.get("recipient"));assertEquals("/workflow/cases/7",n.get("targetPath"));
    }
    @Test void allFinalStatusesAreAcceptedAndNonfinalOrForeignIdentitiesAreRejected() {
        for(String status:List.of("APPROVED","REJECTED","COMPLETED","CANCELLED")){var e=event();e.put("status",status);controller.accept(e);}
        var nonfinal=event();nonfinal.put("status","PENDING_APPROVAL");assertThrows(ApiException.class,()->controller.accept(nonfinal));
        var foreign=event();foreign.put("creatorId","entra-33333333-3333-4333-8333-333333333333-"+oid);assertThrows(ApiException.class,()->controller.accept(foreign));
        var legacy=event();legacy.put("creatorId","default-actor");assertThrows(ApiException.class,()->controller.accept(legacy));
    }
}
