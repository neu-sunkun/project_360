package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.net.URI;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Optional operator check against a disposable restored copy; never a live application database. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_CLONED_DATABASE_URL",matches=".+/entra_local_clone_[a-z0-9_]+")
class DirectoryCloneTest {
  @Test void completePublicationOnRestoredVolume()throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_CLONED_DATABASE_URL"));String[] auth=uri.getUserInfo().split(":",2);
    try(var c=DriverManager.getConnection("jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+uri.getPath(),auth[0],auth[1])) {
      var db=new JdbcTemplate(new SingleConnectionDataSource(c,true));
      String tenant=db.queryForObject("SELECT tenant_id::text FROM rbac.sync_state LIMIT 1",String.class);
      var users=rows(db,"SELECT jsonb_build_object('id',entra_object_id,'displayName',display_name,'userPrincipalName',user_principal_name,'mail',mail,'accountEnabled',account_enabled)::text FROM rbac.users WHERE directory_deleted_at IS NULL");
      var groups=rows(db,"SELECT jsonb_build_object('id',entra_object_id,'displayName',display_name,'description',description,'securityEnabled',security_enabled,'mailEnabled',mail_enabled,'groupTypes',group_types)::text FROM rbac.groups WHERE source='ENTRA' AND directory_deleted_at IS NULL");
      var members=rows(db,"SELECT jsonb_build_object('groupId',g.entra_object_id,'userId',u.entra_object_id)::text FROM rbac.memberships m JOIN rbac.groups g ON g.id=m.group_id JOIN rbac.users u ON u.id=m.user_id WHERE m.source='ENTRA'");
      var settings=mock(Settings.class);when(settings.number("ENTRA_SYNC_INTERVAL_SECONDS",300)).thenReturn(300);
      long before=System.nanoTime();c.createStatement().execute("SET ROLE workbench_entra_sync");
      new DirectoryPublisher(settings).publish(c,tenant,new GraphClient.Snapshot(users,groups,members,"https://graph.microsoft.com/v1.0/users/delta?$deltatoken=fixture","https://graph.microsoft.com/v1.0/groups/delta?$deltatoken=fixture",true,true,UUID.randomUUID().toString(),Instant.now()),0);
      assertEquals("SUCCEEDED",db.queryForObject("SELECT last_run_status FROM rbac.sync_state",String.class));
      System.out.printf("Restored-copy publication: %d users, %d groups, %d memberships, %.2f seconds%n",users.size(),groups.size(),members.size(),(System.nanoTime()-before)/1e9);
    }
  }
  private List<Map<String,Object>> rows(JdbcTemplate db,String sql) {
    return db.query(sql,(row,index)->{try{return GraphClient.JSON.readValue(row.getString(1),Map.class);}catch(java.io.IOException error){throw new SQLException("Invalid fixture JSON",error);}});
  }
}
