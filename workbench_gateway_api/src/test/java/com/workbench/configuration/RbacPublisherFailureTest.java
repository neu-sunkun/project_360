package com.workbench.configuration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.workbench.rbac.RbacService;
import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class RbacPublisherFailureTest {
  @ParameterizedTest
  @ValueSource(strings = {"40001", "40P01", "55P03", "22P02", "23503", "08006"})
  void publisherResolutionTreatsDatabaseFailuresAsUnavailable(String state) {
    var env = new Env(new MockEnvironment()
        .withProperty("ENTRA_ACCESS_DATABASE_URL", "postgresql://localhost/fixture")
        .withProperty("ENTRA_TENANT_ID", "10000000-0000-0000-0000-000000000001"));
    var db = mock(Database.class);
    when(db.query(eq("entra_access"), anyString(), any(Object[].class)))
        .thenThrow(new Database.DatabaseFailure(state));
    var rbac = new RbacService(db, env);
    assertEquals(503,
        assertThrows(ApiException.class, () -> rbac.publisherRecipients("workflow-publisher", List.of())).status);
  }
}
