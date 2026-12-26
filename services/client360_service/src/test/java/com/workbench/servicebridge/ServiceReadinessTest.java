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
    when(env.list(eq("SERVICE_DATABASES"),anyString())).thenReturn(List.of("centralised_address"));
    assertNotNull(new ServiceHealth(db,env,channel).ready());verify(channel).ready();
    verify(db).query("centralised_address","select 1 from ca.dim_account limit 1");
    verifyNoMoreInteractions(db);
  }
}
