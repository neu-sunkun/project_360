package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Each run creates and drops its own disposable database on the opt-in fixture server; never a live database. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_BOOTSTRAP_DATABASE_URL",matches=".+")
class DirectoryLookupRepositoryTest {
  static final String TENANT="10000000-0000-0000-0000-000000000001",OTHER_TENANT="10000000-0000-0000-0000-000000000002";
  static final String ACTIVE="30000000-0000-0000-0000-000000000001";
  Connection admin,connection;
  String base,name;
  JdbcTemplate db;
  DirectoryLookupRepository directory;

  @BeforeEach void createDatabase()throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_BOOTSTRAP_DATABASE_URL"));String[] auth=uri.getUserInfo().split(":",2);
    base="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";name="entra_lookup_"+UUID.randomUUID().toString().replace("-","");
    admin=DriverManager.getConnection(base+"postgres",auth[0],auth[1]);
    admin.createStatement().execute("CREATE DATABASE "+name);
    connection=DriverManager.getConnection(base+name,auth[0],auth[1]);
    for(String resource:List.of("rbac-fixture.sql","freshness-fixture.sql")) {
      String sql=new String(getClass().getResourceAsStream("/"+resource).readAllBytes(),StandardCharsets.UTF_8).replace("﻿","").replaceAll("(?m)^\\\\.*$","");
      connection.createStatement().execute(sql);
    }
    db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
    db.update("INSERT INTO rbac.sync_state(tenant_id) VALUES(?::uuid),(?::uuid)",TENANT,OTHER_TENANT);
    directory=new DirectoryLookupRepository(db);
  }
  @AfterEach void dropDatabase()throws Exception {
    connection.close();
    admin.createStatement().execute("DROP DATABASE "+name+" WITH (FORCE)");admin.close();
  }

  void user(String tenant,String objectId,String name,String upn,String mail,Boolean enabled) {
    db.update("INSERT INTO rbac.users(tenant_id,entra_object_id,display_name,user_principal_name,mail,account_enabled) VALUES(?::uuid,?::uuid,?,?,?,?)",
      tenant,objectId,name,upn,mail,enabled);
  }

  @Test void findsAnActiveUserByMailIgnoringLetterCase() {
    user(TENANT,ACTIVE,"Jess Sia Jia Wen","jesssia@uobkayhian.com","jesssia@uobkh.com",true);
    var found=directory.lookup(TENANT,"JessSia@UOBKH.com").orElseThrow();
    assertEquals(ACTIVE,found.entraObjectId());
    assertEquals("Jess Sia Jia Wen",found.name());
    assertEquals("jesssia@uobkh.com",found.email());
    assertEquals("jesssia@uobkayhian.com",found.userPrincipalName());
    assertEquals("ACTIVE",found.status());
    assertNull(found.reason());
  }

  @Test void findsAUserBySignInNameWhenItDiffersFromMail() {
    user(TENANT,ACTIVE,"Jess Sia Jia Wen","jesssia@uobkayhian.com","jesssia@uobkh.com",true);
    assertEquals(ACTIVE,directory.lookup(TENANT,"JESSSIA@uobkayhian.com").orElseThrow().entraObjectId());
  }

  @Test void reportsWhyAnAccountCannotBeUsed() {
    user(TENANT,"30000000-0000-0000-0000-000000000002","Disabled","disabled@uobkayhian.com","disabled@uobkh.com",false);
    user(TENANT,"30000000-0000-0000-0000-000000000003","Unreported","unreported@uobkayhian.com","unreported@uobkh.com",null);
    user(TENANT,"30000000-0000-0000-0000-000000000004","Suspended","suspended@uobkayhian.com","suspended@uobkh.com",true);
    db.update("UPDATE rbac.users SET is_suspended=true,suspension_reason='Left the dealing team' WHERE mail='suspended@uobkh.com'");
    user(TENANT,"30000000-0000-0000-0000-000000000005","Removed","removed@uobkayhian.com","removed@uobkh.com",false);
    db.update("UPDATE rbac.users SET directory_deleted_at=now(),is_suspended=true,suspension_reason='Offboarded' WHERE mail='removed@uobkh.com'");

    var disabled=directory.lookup(TENANT,"disabled@uobkh.com").orElseThrow();
    assertEquals("DISABLED",disabled.status());
    assertEquals("Account is disabled in Entra",disabled.reason());
    var unreported=directory.lookup(TENANT,"unreported@uobkh.com").orElseThrow();
    assertEquals("DISABLED",unreported.status(),"an account Entra has not reported as enabled is not usable");
    assertEquals("Account is not reported as enabled in Entra",unreported.reason());
    var suspended=directory.lookup(TENANT,"suspended@uobkh.com").orElseThrow();
    assertEquals("SUSPENDED",suspended.status());
    assertEquals("Left the dealing team",suspended.reason());
    var removed=directory.lookup(TENANT,"removed@uobkh.com").orElseThrow();
    assertEquals("DELETED",removed.status(),"removal outranks disabled and suspended");
    assertEquals("Account was removed from the Entra directory",removed.reason());
  }

  @Test void findsNothingForUnknownEmailsOrUsersOfAnotherTenant() {
    user(OTHER_TENANT,ACTIVE,"Elsewhere","elsewhere@uobkayhian.com","elsewhere@uobkh.com",true);
    assertTrue(directory.lookup(TENANT,"nobody@uobkh.com").isEmpty());
    assertTrue(directory.lookup(TENANT,"elsewhere@uobkh.com").isEmpty());
  }

  @Test void prefersTheLiveAccountOverARemovedOneAndRefusesToGuessBetweenLiveAccounts() {
    user(TENANT,"30000000-0000-0000-0000-000000000006","Rehired (old)","rehire.old@uobkayhian.com","rehire@uobkh.com",false);
    db.update("UPDATE rbac.users SET directory_deleted_at=now() WHERE entra_object_id='30000000-0000-0000-0000-000000000006'");
    user(TENANT,"30000000-0000-0000-0000-000000000007","Rehired","rehire@uobkayhian.com","rehire@uobkh.com",true);
    var live=directory.lookup(TENANT,"rehire@uobkh.com").orElseThrow();
    assertEquals("30000000-0000-0000-0000-000000000007",live.entraObjectId());
    assertEquals("ACTIVE",live.status());

    // One account's mail is another account's sign-in name: neither is the obvious answer.
    user(TENANT,"30000000-0000-0000-0000-000000000008","Shared A","shared.a@uobkayhian.com","shared@uobkh.com",true);
    user(TENANT,"30000000-0000-0000-0000-000000000009","Shared B","shared@uobkh.com","shared.b@uobkh.com",true);
    var ambiguous=assertThrows(Settings.Failure.class,()->directory.lookup(TENANT,"shared@uobkh.com"));
    assertEquals(409,ambiguous.status);
    assertEquals("AMBIGUOUS_EMAIL",ambiguous.code);
  }
}
