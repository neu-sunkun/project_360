package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.SerializationException;

class SessionSecurityTest {
  @Test void sessionTokensAreEncryptedAuthenticatedAndCanBeReadByAnotherReplica() {
    byte[] key=new byte[32];Arrays.fill(key,(byte)7);
    var first=new SessionSecurity.EncryptedSerializer(key);var other=new SessionSecurity.EncryptedSerializer(key);
    var record=new LinkedHashMap<>(Map.of("accessToken","synthetic-sensitive-token","refreshToken","synthetic-refresh"));
    byte[] encrypted=first.serialize(record);
    assertFalse(new String(encrypted,StandardCharsets.ISO_8859_1).contains("synthetic-sensitive-token"));
    assertEquals(record,other.deserialize(encrypted));
    encrypted[encrypted.length-1]^=1;
    assertThrows(SerializationException.class,()->other.deserialize(encrypted));
    assertThrows(SerializationException.class,()->other.deserialize(new byte[]{1,2,3}));
  }
  @Test void returnTargetsStayOnRegisteredApplication() {
    for(String unsafe:List.of("https://elsewhere.test","//elsewhere.test","/\\elsewhere","/\r\nLocation: bad"))assertEquals("/",LoginConfiguration.safeReturn(unsafe));
    assertEquals("/workflow/cases?status=OPEN#case",LoginConfiguration.safeReturn("/workflow/cases?status=OPEN#case"));
  }
  @Test void graphPaginationCannotEscapeMicrosoftOrTheAllowedResourcePaths() {
    assertDoesNotThrow(()->GraphClient.allowed("https://graph.microsoft.com/v1.0/users/delta?$deltatoken=opaque"));
    for(String url:List.of("https://graph.microsoft.com.evil.test/v1.0/users/delta","http://graph.microsoft.com/v1.0/users/delta","https://user@graph.microsoft.com/v1.0/users/delta","https://graph.microsoft.com/v1.0/me/messages","https://graph.microsoft.com/v1.0/users/delta#fragment"))
      assertThrows(Settings.Failure.class,()->GraphClient.allowed(url));
  }
  @Test void partialUpdatesPreserveOtherPropertiesAndExplicitDeletionRemainsDistinct() {
    String id="20000000-0000-0000-0000-000000000001";
    var merged=GraphClient.merge(List.of(Map.of("id",id,"displayName","First","accountEnabled",true),Map.of("id",id,"displayName","Second")));
    assertEquals(true,merged.getFirst().get("accountEnabled"));assertEquals("Second",merged.getFirst().get("displayName"));
    assertTrue(GraphClient.merge(List.of(merged.getFirst(),Map.of("id",id,"@removed",Map.of("reason","changed")))).getFirst().containsKey("@removed"));
  }
}
