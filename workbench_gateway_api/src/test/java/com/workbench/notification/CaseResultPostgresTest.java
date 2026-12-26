package com.workbench.notification;

import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class CaseResultPostgresTest {
    @Test void creatorResultIsPersonalDurableDeduplicatedAndDoesNotReappearAfterClearAll() throws Exception {
        try(var fixture=new ClientNotificationsPostgresTest.Fixture()) {
            var controller=new CaseResultController(fixture.env,fixture.inbox);
            var body=Json.map("eventId",UUID.randomUUID().toString(),"caseId","7","caseNumber","FIX-7","creatorId","keycloak:creator","status","COMPLETED");
            var creator=new User("keycloak","creator","Fixture","fixture@example.invalid",List.of("sup"),Map.of(),"creator");
            assertEquals(201,controller.accept(body).getStatusCode().value());
            assertEquals(200,controller.accept(body).getStatusCode().value());
            assertEquals(1,Json.array(fixture.inbox.list(creator,30,0)).size());assertEquals(0,Json.array(fixture.inbox.list(fixture.bob,30,0)).size());
            fixture.inbox.clear(creator);assertEquals(200,controller.accept(body).getStatusCode().value());
            assertEquals(0,Json.array(fixture.inbox.list(creator,30,0)).size());
            assertEquals(1,fixture.count("notifications","workbench_case_notification_receipts"));
        }
    }
    @Test void failedInsertRollsBackTheReceiptSoDeliveryCanRetry() throws Exception {
        try(var fixture=new ClientNotificationsPostgresTest.Fixture()) {
            var controller=new CaseResultController(fixture.env,fixture.inbox);
            var body=Json.map("eventId",UUID.randomUUID().toString(),"caseId","7","caseNumber","FIX-7","creatorId","keycloak:creator","status","REJECTED");
            fixture.db.update("notifications","create function reject_case_result_fixture() returns trigger language plpgsql as 'begin raise exception ''fixture unavailable''; end'; create trigger reject_case_result_fixture before insert on workbench_notifications for each row execute function reject_case_result_fixture()");
            assertThrows(RuntimeException.class,()->controller.accept(body));assertEquals(0,fixture.count("notifications","workbench_case_notification_receipts"));
            fixture.db.update("notifications","drop trigger reject_case_result_fixture on workbench_notifications");assertEquals(201,controller.accept(body).getStatusCode().value());
        }
    }
}
