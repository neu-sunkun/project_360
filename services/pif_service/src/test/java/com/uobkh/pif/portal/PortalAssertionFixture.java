package com.uobkh.pif.portal;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

/** Synthetic ephemeral credentials only. Never reads live keys or trust files. */
class PortalAssertionFixture {
    final Map<String,ECKey> keys=new LinkedHashMap<>();
    final MockEnvironment env=new MockEnvironment();
    final JsonMapper json=JsonMapper.builder().build();
    final Path trustFile;
    PortalAssertionFixture(Path root) throws Exception {
        for(String id:List.of("gateway","export"))
            keys.put(id,new ECKeyGenerator(Curve.P_256).keyID(id).generate());
        trustFile=Files.writeString(root.resolve("trust.json"),json.writeValueAsString(
                Map.of("gateway",keys.get("gateway").toPublicJWK().toJSONObject())));
        env.withProperty("FEATURE_TRUST_FILE",trustFile.toString());
    }
    PortalAssertions verifier() {return new PortalAssertions(env,json);}
    static Map<String,Object> actor(String portal,String provider,String tenant,String oid) {
        return Map.of("application","pif-"+portal,"provider",provider,"oid",oid,"name","Synthetic TR","roles",List.of(),"claims",Map.of("tid",tenant));
    }
    JWTClaimsSet.Builder claims(String method,String target,Map<String,Object> actor) {
        Instant now=Instant.now();
        return new JWTClaimsSet.Builder().issuer("workbench-feature:gateway").subject("gateway").audience("pif-service")
                .jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(60))).claim("method",method).claim("target",target).claim("actor",actor);
    }
    String token(String method,String target,Map<String,Object> actor) throws Exception {
        return sign(claims(method,target,actor),new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("workbench-feature+jwt")).keyID("gateway").build(),keys.get("gateway"));
    }
    String sign(JWTClaimsSet.Builder claims,JWSHeader header,ECKey signer) throws Exception {
        var jwt=new SignedJWT(header,claims.build());jwt.sign(new ECDSASigner(signer));return jwt.serialize();
    }
}
