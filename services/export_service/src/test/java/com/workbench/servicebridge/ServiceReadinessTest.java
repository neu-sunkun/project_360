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
    when(env.list(eq("SERVICE_DATABASES"),anyString())).thenReturn(List.of("workbench","rws","exports"));
    assertNotNull(new ServiceHealth(db,env,channel).ready());verify(channel).ready();
    for(String pool:List.of("workbench","rws","exports"))verify(db).query(pool,"select 1");
    verifyNoMoreInteractions(db);
  }
}
