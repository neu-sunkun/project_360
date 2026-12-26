import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.ECGenParameterSpec;
import java.math.BigInteger;
import java.util.*;

/** Operator tool: generates independent P-256 keys, never writes private material to stdout. */
class GenerateFeatureCredentials {
  static final String PIF = "pif-service";

  record Service(String id, Path path) {
    Path signing() { return path.resolve("signing.jwk"); }
    Path trust() { return path.resolve("trust.json"); }
  }

  record Jwk(String publicJson, String privateJson) {}

  static String encoded(BigInteger value) {
    byte[] source=value.toByteArray(), fixed=new byte[32];
    System.arraycopy(source,Math.max(0,source.length-32),fixed,Math.max(0,32-source.length),Math.min(32,source.length));
    return Base64.getUrlEncoder().withoutPadding().encodeToString(fixed);
  }
  static Service service(Path root, String id, String... folders) {
    for (String folder : folders) {
      Path checkout = root.resolve(folder);
      if (Files.isRegularFile(checkout.resolve("pom.xml")))
        return new Service(id, checkout.resolve(".local/feature-auth"));
    }
    throw new IllegalArgumentException("Missing " + id + " service checkout");
  }

  static Jwk generate(String id) throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    KeyPair pair = generator.generateKeyPair();
    ECPublicKey pub = (ECPublicKey) pair.getPublic();
    ECPrivateKey key = (ECPrivateKey) pair.getPrivate();
    String base = "{\"kty\":\"EC\",\"crv\":\"P-256\",\"kid\":\"" + id
        + "\",\"x\":\"" + encoded(pub.getW().getAffineX()) + "\",\"y\":\"" + encoded(pub.getW().getAffineY()) + "\"";
    return new Jwk(base + "}", base + ",\"d\":\"" + encoded(key.getS()) + "\"}");
  }

  // The existing local generator writes one canonical JWK per service.
  static Jwk loadGeneratedKey(Service service) throws Exception {
    String signing = Files.readString(service.signing()).strip();
    String coordinate = "[A-Za-z0-9_-]{43}";
    String format = "\\{\"kty\":\"EC\",\"crv\":\"P-256\",\"kid\":\"" + service.id()
        + "\",\"x\":\"" + coordinate + "\",\"y\":\"" + coordinate + "\",\"d\":\"" + coordinate + "\"\\}";
    if (!signing.matches(format))
      throw new IllegalStateException("Migrate the custom " + service.id() + " credentials explicitly.");
    return new Jwk(signing.substring(0, signing.lastIndexOf(",\"d\":")) + "}", signing);
  }

  static String registry(Map<String, Jwk> keys) {
    StringJoiner entries = new StringJoiner(",", "{", "}");
    keys.forEach((id, key) -> entries.add("\"" + id + "\":" + key.publicJson()));
    return entries.toString();
  }

  static void writeSigning(Service service, Jwk key) throws Exception {
    Files.createDirectories(service.path());
    Files.writeString(service.signing(), key.privateJson() + "\n", StandardOpenOption.CREATE_NEW);
  }

  static void replaceTrust(Service service, String trust) throws Exception {
    Path temp = Files.createTempFile(service.path(), "trust-", ".json");
    try {
      Files.writeString(temp, trust + "\n");
      Files.move(temp, service.trust(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  public static void main(String[] args) throws Exception {
    if (args.length != 1) throw new IllegalArgumentException("Supply the workspace root");
    Path root = Path.of(args[0]).toAbsolutePath().normalize();
    List<Service> peers = List.of(
        service(root, "gateway", "workbench_gateway_api", "workbench_backend"),
        service(root, "client360", "services/client360_service"),
        service(root, "mastersearch", "services/mastersearch_service"),
        service(root, "inhousesystems", "services/inhousesystems_service"),
        service(root, "export", "services/export_service"));
    Service pif = service(root, PIF, "services/pif_service");
    List<Service> services = new ArrayList<>(peers);
    services.add(pif);

    boolean existing = services.stream().anyMatch(s -> Files.exists(s.signing()) || Files.exists(s.trust()));
    if (existing && !peers.stream().allMatch(s -> Files.isRegularFile(s.signing()) && Files.isRegularFile(s.trust()))) {
      throw new IllegalStateException("Incomplete existing feature credentials. Restore the missing files.");
    }

    Map<String, Jwk> keys = new LinkedHashMap<>();
    for (Service peer : peers)
      keys.put(peer.id(), existing ? loadGeneratedKey(peer) : generate(peer.id()));
    String legacyTrust = registry(keys);
    boolean existingPifKey = Files.isRegularFile(pif.signing());
    keys.put(PIF, existingPifKey ? loadGeneratedKey(pif) : generate(PIF));
    String trust = registry(keys);
    List<Service> needsTrust = new ArrayList<>();
    for (Service service : services) {
      if (!Files.exists(service.trust())) {
        needsTrust.add(service);
        continue;
      }
      String current = Files.readString(service.trust()).strip();
      if (current.equals(trust)) continue;
      if (!service.id().equals(PIF) && current.equals(legacyTrust)) {
        needsTrust.add(service);
        continue;
      }
      throw new IllegalStateException("Migrate the custom " + service.id() + " registry explicitly.");
    }

    if (!existing)
      for (Service peer : peers) writeSigning(peer, keys.get(peer.id()));
    if (!existingPifKey) writeSigning(pif, keys.get(PIF));
    for (Service service : needsTrust) replaceTrust(service, trust);
    System.out.println("Six feature signing keys and public trust registries are ready in ignored .local/feature-auth directories.");
  }
}
