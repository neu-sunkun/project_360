package com.workbench.servicebridge;
import static org.junit.jupiter.api.Assertions.*;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.workbench.shared.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CdbExportChannelTest {
 @TempDir Path root;
 @Test void pinnedExportPeerGetsOnlyExactReadOnlyReportOperations()throws Exception{
   var fixture=new FeatureTestCredentials(root);var key=new ECKeyGenerator(Curve.P_256).keyID("export").generate();
   Files.writeString(root.resolve("export.jwk"),key.toJSONString());var trust=Json.object(Json.decode(Files.readString(root.resolve("trust.json"))));trust.put("export",key.toPublicJWK().toJSONObject());Files.writeString(root.resolve("trust.json"),Json.encode(trust));
   for(String action:List.of("validate","columns","cutoff","count","rows"))assertNull(fixture.channel("cdb").authenticate(fixture.request("export","cdb","POST","/internal/reports/"+action,null)));
   for(String path:List.of("/api/cdb/accounts","/api/cdb/accounts/individual","/internal/reports/import","/internal/reports/rows/extra"))assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("export").token("cdb","POST",path,null)).status);
   assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("export").token("cdb","GET","/internal/reports/rows",null)).status);
   var signed=fixture.request("export","cdb","POST","/internal/reports/rows",null);signed.setQueryString("changed=1");assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("cdb").authenticate(signed)).status);
   var valid=fixture.request("export","cdb","POST","/internal/reports/rows",null);trust.remove("export");Files.writeString(root.resolve("trust.json"),Json.encode(trust));assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("cdb").authenticate(valid)).status);
 }
}
