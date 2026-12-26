package com.workbench.tools;

import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.workbench.shared.Json;
import java.nio.file.*;
import java.util.*;

/** Local operator tool. Pins the existing gateway public key; never changes another service's registry/key. */
public final class ProvisionCdbIdentity {
  public static void main(String[] args) throws Exception {
    if (args.length != 2) throw new IllegalArgumentException("Supply gateway public registry and CDB identity directory");
    var publicRegistry = Json.object(Json.decode(Files.readString(Path.of(args[0]))));
    ECKey gateway = ECKey.parse(Json.encode(publicRegistry.get("gateway")));
    if (gateway.isPrivate() || !Curve.P_256.equals(gateway.getCurve())) throw new IllegalArgumentException("Invalid gateway public pin");
    Path directory = Path.of(args[1]); Files.createDirectories(directory);
    Path privateFile = directory.resolve("signing.jwk"), trustFile = directory.resolve("trust.json");
    if (Files.exists(privateFile) || Files.exists(trustFile)) {
      ECKey existing = ECKey.parse(Files.readString(privateFile));
      var trust = Json.object(Json.decode(Files.readString(trustFile)));
      ECKey pin = ECKey.parse(Json.encode(trust.get("gateway")));
      ECKey own = ECKey.parse(Json.encode(trust.get("cdb")));
      if (!existing.isPrivate() || pin.isPrivate() || own.isPrivate()
          || !gateway.computeThumbprint().equals(pin.computeThumbprint())
          || !existing.toPublicJWK().computeThumbprint().equals(own.computeThumbprint()))
        throw new IllegalStateException("Existing identity does not match; no implicit rotation");
      System.out.println("Preserved existing CDB identity and gateway public pin."); return;
    }
    ECKey key = new ECKeyGenerator(Curve.P_256).keyID("cdb").generate();
    Files.writeString(privateFile, key.toJSONString(), StandardOpenOption.CREATE_NEW);
    Files.writeString(trustFile, Json.encode(Json.map("gateway", gateway.toJSONObject(), "cdb", key.toPublicJWK().toJSONObject())), StandardOpenOption.CREATE_NEW);
    System.out.println("Created independent CDB identity with gateway-only inbound permission. Existing peer identities are unchanged.");
  }
}
