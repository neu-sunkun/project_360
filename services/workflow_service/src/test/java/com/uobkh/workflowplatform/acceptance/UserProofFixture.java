package com.uobkh.workflowplatform.acceptance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import org.springframework.test.context.DynamicPropertyRegistry;

final class UserProofFixture {
    private static final ECKey KEY;
    private static final Path TRUST;
    static {
        try {
            KEY = new ECKeyGenerator(Curve.P_256).generate();
            TRUST = Files.createTempFile("workflow-user-proof-trust-", ".json");
            TRUST.toFile().deleteOnExit();
            new ObjectMapper().writeValue(TRUST.toFile(), Map.of("gateway", KEY.toPublicJWK().toJSONObject()));
        } catch (Exception failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    static void configure(DynamicPropertyRegistry registry) {
        registry.add("workflow-task-delegation.gateway-trust-file", TRUST::toString);
    }

    static String proof(String actor, String reference) {
        return proofForTarget(actor, "/api/pif-test/reviews/orders/" + reference + "/submit");
    }

    static String proofForTarget(String actor, String target) {
        try {
            Instant now = Instant.now();
            var claims = new JWTClaimsSet.Builder().issuer("workbench-feature:gateway").subject("gateway")
                    .audience("workflow-service").jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now)).notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
                    .claim("actor", Map.of("tid", actor.substring(6, 42), "oid", actor.substring(43), "application", "workbench"))
                    .claim("action", Map.of("method", "POST", "target", target)).build();
            var header = new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("gateway")
                    .type(new JOSEObjectType("workbench-user-proof+jwt")).build();
            var token = new SignedJWT(header, claims);
            token.sign(new ECDSASigner(KEY));
            return "Bearer " + token.serialize();
        } catch (Exception failure) {
            throw new AssertionError("Could not sign test proof", failure);
        }
    }

    private UserProofFixture() { }
}
