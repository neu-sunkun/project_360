package com.workbench.servicebridge;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.configuration.Database;
import com.workbench.shared.Env;
import java.util.List;
import org.junit.jupiter.api.Test;
class ServiceReadinessTest {
  @Test void readinessChecksConnectionsWithoutRequiringMigrationMetadata() {
    var db=mock(Database.class);var env=mock(Env.class);var channel=mock(ServiceChannel.class);
    assertNotNull(new ServiceHealth(db,env,channel).ready());verify(channel).ready();
    verify(db).query("mastersearch","select 1");
    verify(db).query("mastersearch","select 1 from gold.dim_account limit 1");
    verifyNoMoreInteractions(db);
  }
}
