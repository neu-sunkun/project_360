package com.workbench.notification;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class InboxOutboxPostgresTest {
  @Test void leasesRecoverWithoutConcurrentClaimsAndIntentsRollback() throws Exception {
    try (var f = new ClientNotificationsPostgresTest.Fixture()) {
      f.db.update("notifications", Resources.text("sql/inbox-rabbitmq.sql"));
      var repository = new InboxOutboxRepository(f.db);
      assertThrows(IllegalStateException.class, () -> f.db.transaction("notifications", false, q -> {
        q.update("insert into workbench_inbox_outbox(id,request_hash,payload) values('rollback','hash','{}')");
        throw new IllegalStateException("fixture rollback");
      }));
      assertNull(repository.claim(UUID.randomUUID().toString()));
      assertEquals(1, repository.enqueue("fixture", "hash", Map.of()));
      String old = UUID.randomUUID().toString(), next = UUID.randomUUID().toString();
      assertNotNull(repository.claim(old));
      assertNull(repository.claim(next));
      f.db.update("notifications", "update workbench_inbox_outbox set lease_until=now()-interval '1 second'");
      assertNotNull(repository.claim(next));
      repository.published("fixture", old); // A worker with an expired lease cannot complete it.
      assertNull(f.db.query("notifications", "select published_at from workbench_inbox_outbox").getFirst().get("published_at"));
      repository.retry("fixture", next, 2);
      assertNull(repository.claim(UUID.randomUUID().toString()));
    }
  }


}