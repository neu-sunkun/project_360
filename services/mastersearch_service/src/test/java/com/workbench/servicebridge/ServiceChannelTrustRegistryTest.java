package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import com.workbench.shared.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;

/** pif-service is a required registry member, but it is trusted for no operation on this service. */
class ServiceChannelTrustRegistryTest {
  @TempDir Path temp;
  FeatureTestCredentials fixture;
  @BeforeEach void setup() throws Exception { fixture=new FeatureTestCredentials(temp); }

  @Test void eachRegistryMemberLoadsWithItsOwnKey() {
    for (String id : ServiceChannel.SERVICES) {
      assertDoesNotThrow(fixture.channel(id)::ready, id);
    }
  }

  @Test void fiveEntryRegistryWithoutPifServiceFailsClosed() throws Exception {
    var t=trust();t.remove("pif-service");write(t);unavailable();
  }

  @Test void registryMissingAnyOtherMemberFailsClosed() throws Exception {
    var t=trust();t.remove("export");write(t);unavailable();
  }

  @Test void registryWithAnExtraEntryFailsClosed() throws Exception {
    addEntry("reporting",new ECKeyGenerator(Curve.P_256).generate().toPublicJWK().toJSONObject());unavailable();
  }

  @Test void pifServiceEntryMustStillBePublicP256AndDistinct() throws Exception {
    addEntry("pif-service",pif().toJSONObject());unavailable();
    addEntry("pif-service",new ECKeyGenerator(Curve.P_384).generate().toPublicJWK().toJSONObject());unavailable();
    addEntry("pif-service",fixture.keys.get("gateway").toPublicJWK().toJSONObject());unavailable();
  }

  @Test void signingKeyMustMatchTheConfiguredIdentity() throws Exception {
    Files.writeString(temp.resolve("mastersearch.jwk"), fixture.keys.get("export").toJSONString());
    unavailable();
  }

  @Test void validPifServiceAssertionIsRefusedOnEveryRoute() throws Exception {
    for(var route:List.of(
        List.of("GET","/internal/pif/dealers?email=dealer%40example.invalid"),
        List.of("GET","/internal/pif/accounts/12345"),
        List.of("POST","/internal/reports/rows"),
        List.of("GET","/api/master-search/history"),
        List.of("GET","/internal/account-scope"))){
      var r=pifRequest(route.get(0),route.get(1));
      assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("mastersearch").authenticate(r)).status,route.toString());
    }
  }

  @Test void thisServiceNeverSignsToPifService(){
    assertFalse(ServiceChannel.allowed("mastersearch","pif-service","GET","/internal/pif/dealers"));
    assertFalse(ServiceChannel.allowed("pif-service","mastersearch","GET","/internal/pif/dealers"));
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("mastersearch").token("pif-service","GET","/internal/pif/dealers",null)).status);
  }

  ECKey pif(){return fixture.keys.get("pif-service");}
  MockHttpServletRequest pifRequest(String method,String target) throws Exception {
    Instant now=Instant.now();
    var claims=new JWTClaimsSet.Builder().issuer("workbench-feature:pif-service").subject("pif-service").audience("mastersearch")
        .issueTime(Date.from(now)).notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
        .jwtID(UUID.randomUUID().toString()).claim("method",method).claim("target",target).build();
    var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(ServiceChannel.TYPE).keyID("pif-service").build(),claims);
    jwt.sign(new ECDSASigner(pif()));
    var r=new MockHttpServletRequest(method,target.split("\\?",2)[0]);
    if(target.contains("?"))r.setQueryString(target.split("\\?",2)[1]);
    r.addHeader(ServiceChannel.AUTHORIZATION,"Bearer "+jwt.serialize());return r;
  }
  void unavailable(){assertEquals(503,assertThrows(ApiException.class,()->fixture.channel("mastersearch").ready()).status);}
  Map<String,Object> trust() throws Exception {return Json.object(Json.decode(Files.readString(temp.resolve("trust.json"))));}
  void write(Map<String,Object> trust) throws Exception {Files.writeString(temp.resolve("trust.json"),Json.encode(trust));}
  void addEntry(String id,Map<String,Object> key) throws Exception {var t=trust();t.put(id,key);write(t);}
}
