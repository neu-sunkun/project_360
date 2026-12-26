package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class BootstrapDiagnosticsTest {
  private static final String PRIVATE="synthetic-private-value-jdbc-password";
  @Test void databaseFailureReportsOnlyStepStateAndStaticHint() {
    String result=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("APPLY_DIRECTORY_MIGRATION",new SQLException(PRIVATE,"42501")));
    assertTrue(result.contains("step=APPLY_DIRECTORY_MIGRATION"));
    assertTrue(result.contains("code=DATABASE_PERMISSION_DENIED"));assertTrue(result.contains("sqlstate=42501"));
    assertFalse(result.contains(PRIVATE));
  }
  @Test void missingOrUnreadableFilesDoNotExposeTheirPaths() {
    String missing=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("READ_OWNER_USERNAME",new NoSuchFileException(PRIVATE)));
    String denied=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("READ_SYNC_PASSWORD",new AccessDeniedException(PRIVATE)));
    assertTrue(missing.contains("code=REQUIRED_FILE_MISSING"));assertTrue(denied.contains("code=SECRET_FILE_ACCESS_DENIED"));
    assertFalse(missing.contains(PRIVATE));assertFalse(denied.contains(PRIVATE));
  }
  @Test void schemaAndTenantPrerequisitesHaveDistinctCodes() {
    String schema=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("VERIFY_RBAC_SCHEMA",new DatabaseBootstrap.Prerequisite("RBAC_TABLE_COUNT_MISMATCH",0)));
    String tenant=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("VERIFY_ACTIVE_TENANT",new DatabaseBootstrap.Prerequisite("ACTIVE_TENANT_MISSING")));
    assertTrue(schema.contains("observed_tables=0 expected_tables=7"));assertTrue(tenant.contains("code=ACTIVE_TENANT_MISSING"));
  }
  @Test void tlsAndConnectionCausesAreIdentifiedWithoutTheirMessages() {
    var sql=new SQLException(PRIVATE,"08001",new javax.net.ssl.SSLHandshakeException(PRIVATE));
    String result=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("CONNECT_OWNER",sql));
    assertTrue(result.contains("code=DATABASE_TLS_FAILED"));assertFalse(result.contains(PRIVATE));
    result=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("CONNECT_OWNER",new java.net.UnknownHostException(PRIVATE)));
    assertTrue(result.contains("code=DATABASE_DNS_FAILED"));assertFalse(result.contains(PRIVATE));
  }
  @Test void retainedSyncPasswordFailureDoesNotSuggestRotationOrExposeValues() {
    String result=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("AUTHENTICATE_EXISTING_SYNC_LOGIN",new SQLException(PRIVATE,"28P01")));
    assertTrue(result.contains("code=DATABASE_AUTHENTICATION_FAILED"));assertTrue(result.contains("do not rotate"));assertFalse(result.contains(PRIVATE));
    result=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("CONNECT_OWNER",new SQLException(PRIVATE,PRIVATE)));
    assertTrue(result.contains("sqlstate=NONE"));assertFalse(result.contains(PRIVATE));
  }
  @Test void syncConnectionPermissionFailurePointsToConnectRatherThanRoleCreation() {
    String result=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("AUTHENTICATE_EXISTING_SYNC_LOGIN",new SQLException(PRIVATE,"42501")));
    assertTrue(result.contains("CONNECT privilege"));assertFalse(result.contains("create the restricted sync login"));assertFalse(result.contains(PRIVATE));
    result=DatabaseBootstrap.diagnostic(new DatabaseBootstrap.Failure("GRANT_SYNC_DATABASE_CONNECT",new SQLException(PRIVATE,"42501")));
    assertTrue(result.contains("grant CONNECT"));assertFalse(result.contains(PRIVATE));
  }
}
