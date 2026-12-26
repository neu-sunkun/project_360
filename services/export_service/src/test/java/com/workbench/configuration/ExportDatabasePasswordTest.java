package com.workbench.configuration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.shared.Env;
import com.workbench.shared.ApiException;
import com.zaxxer.hikari.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class ExportDatabasePasswordTest {
  @TempDir Path temporary;
  static final String URL = "postgresql://fixture_export@database.invalid:5432/sharedservices?sslmode=verify-full";

  @Test void mountedSecretPasswordIsPassedExactlyAndNeverPutInJdbcUrl() throws Exception {
    Path file = temporary.resolve("password");
    String password = " fixture:@/?#%+&=\"'\\with spaces ";
    Files.writeString(file, password);
    var environment = new MockEnvironment().withProperty("EXPORT_STORE_URL", URL)
        .withProperty("EXPORT_DB_PASSWORD_FILE", file.toString());
    try (var construction = mockConstruction(HikariDataSource.class, (mock, context) -> {
      var config = (HikariConfig) context.arguments().getFirst();
      assertEquals(password, config.getPassword());
      assertEquals("fixture_export", config.getUsername());
      assertEquals("jdbc:postgresql://database.invalid:5432/sharedservices?sslmode=verify-full", config.getJdbcUrl());
      assertFalse(config.getJdbcUrl().contains(password));
    })) {
      var database = new Database(new Env(environment));
      database.pool("exports");
      assertEquals(1, construction.constructed().size());
      database.close();
    }
  }

  @Test void existingPasswordBearingLocalUrlsRemainSupported() {
    var environment = new MockEnvironment().withProperty("EXPORT_STORE_URL",
        "postgresql://fixture_export:fixture%3A%40%2B@database.invalid:5432/sharedservices");
    try (var construction = mockConstruction(HikariDataSource.class, (mock, context) -> {
      var config = (HikariConfig) context.arguments().getFirst();
      assertEquals("fixture:@+", config.getPassword());
      assertFalse(config.getJdbcUrl().contains("fixture"));
    })) {
      var database = new Database(new Env(environment)); database.pool("exports");
      assertEquals(1, construction.constructed().size()); database.close();
    }
  }

  @Test void missingOrEmptyPasswordFilesFailWithoutPrintingFileContents() throws Exception {
    Path file = temporary.resolve("password");
    var environment = new MockEnvironment().withProperty("EXPORT_STORE_URL", URL)
        .withProperty("EXPORT_DB_PASSWORD_FILE", file.toString());
    for (boolean exists : new boolean[] {false, true}) {
      if (exists) Files.writeString(file, "");
      var failure = assertThrows(ApiException.class, () -> new Database(new Env(environment)).pool("exports"));
      assertEquals("Export database password file unavailable", failure.getMessage());
    }
  }
}
