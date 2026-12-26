package com.workbench.security;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class BoundSessionsTest {
  User user(String oid){return new User("entra",oid,"Synthetic",null,List.of("reviewer"),Map.of("tid","tenant"),"token-session");}
  @Test void reloadsKeepCanonicalSessionButRevocationCannotRecreateIt() {
    var sessions=new Sessions(new Env(new MockEnvironment()));var user=user("alice");String id=UUID.randomUUID().toString();
    var initial=sessions.authenticateBound(user,id,false);
    assertEquals(id,initial.get("sessionId"));assertEquals(id,sessions.authenticateBound(user,id,false).get("sessionId"));
    sessions.revoke(id);
    assertEquals(401,assertThrows(ApiException.class,()->sessions.authenticateBound(user,id,false)).status);
    assertDoesNotThrow(()->sessions.authenticateBound(user,UUID.randomUUID().toString(),false));
  }
  @Test void streamsNeverCreateSessionsTouchIdleOrCrossOwners() {
    var sessions=new Sessions(new Env(new MockEnvironment()));String id=UUID.randomUUID().toString();var alice=user("alice");
    assertThrows(ApiException.class,()->sessions.authenticateBound(alice,id,true));
    var record=sessions.authenticateBound(alice,id,false);record.put("lastActivityAt",System.currentTimeMillis()-2000);
    Object before=record.get("lastActivityAt");sessions.authenticateBound(alice,id,true);assertEquals(before,record.get("lastActivityAt"));
    assertThrows(ApiException.class,()->sessions.authenticateBound(user("bob"),id,false));
    record.put("absoluteExpiresAt",System.currentTimeMillis()-1);
    assertThrows(ApiException.class,()->sessions.authenticateBound(alice,id,false));
  }
  @Test void redisSharesCanonicalBindingAndRevocationAcrossGatewayInstances() {
    String url=System.getenv("JAVA_TEST_REDIS_URL");org.junit.jupiter.api.Assumptions.assumeTrue(url!=null&&!url.isBlank());
    var env=new Env(new MockEnvironment().withProperty("REDIS_URL",url));
    var first=new Sessions(env);var second=new Sessions(env);String id=UUID.randomUUID().toString();var alice=user("redis-"+id);
    try {
      first.authenticateBound(alice,id,false);
      assertEquals(id,second.authenticateBound(alice,id,false).get("sessionId"));
      var prior=second.read(id).get("lastActivityAt");
      first.authenticateBound(alice,id,true);assertEquals(prior,second.read(id).get("lastActivityAt"));
      assertThrows(ApiException.class,()->second.authenticateBound(user("someone-else"),id,false));
      second.revokeAll("entra:tenant:"+alice.oid());
      assertNull(first.read(id));
      assertEquals(401,assertThrows(ApiException.class,()->first.authenticateBound(alice,id,false)).status);
      assertEquals(401,assertThrows(ApiException.class,()->second.authenticateBound(alice,id,false)).status);
    } finally {first.revoke(id);first.redis().sync().del("wb:session:bound-issued:"+id,"wb:session:user:entra:tenant:"+alice.oid());first.close();second.close();}
  }
}
