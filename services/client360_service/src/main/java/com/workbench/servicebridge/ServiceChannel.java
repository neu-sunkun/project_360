package com.workbench.servicebridge;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jwt.*;
import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;

/** Feature protocol v2. Only the gateway may assert a user; peers have narrow service duties. */
@Component
public class ServiceChannel {
  public static final String AUTHORIZATION = "X-Workbench-Feature-Authorization";
  // Names retained for detecting/rejecting the retired protocol, never authenticating it.
  public static final String KEY = "X-Workbench-Service-Key", IDENTITY = "X-Workbench-Identity";
  static final JOSEObjectType TYPE = new JOSEObjectType("workbench-feature+jwt");
  static final Set<String> SERVICES = Set.of("gateway", "client360", "mastersearch", "inhousesystems", "export", "pif-service");
  private final Env env;
  private volatile Credentials credentials;
  record Credentials(String id, ECKey signing, Map<String, ECKey> trusted) {}

  public ServiceChannel(Env env) { this.env = env; }

  private synchronized Credentials credentials() {
    if (credentials != null) return credentials;
    try {
      String id = env.get("FEATURE_SERVICE_ID");
      if (!SERVICES.contains(id)) throw new IllegalArgumentException();
      ECKey signing = ECKey.parse(Files.readString(Path.of(env.get("FEATURE_SIGNING_KEY_FILE"))));
      if (!signing.isPrivate() || !Curve.P_256.equals(signing.getCurve())) throw new IllegalArgumentException();
      var keys = new LinkedHashMap<String, ECKey>();
      var document = Json.object(Json.decode(Files.readString(Path.of(env.get("FEATURE_TRUST_FILE")))));
      if (!document.keySet().equals(SERVICES)) throw new IllegalArgumentException();
      var thumbprints = new HashSet<String>();
      for (var entry : document.entrySet()) {
        ECKey publicKey = ECKey.parse(Json.encode(entry.getValue()));
        if (publicKey.isPrivate() || !Curve.P_256.equals(publicKey.getCurve())
            || !thumbprints.add(publicKey.computeThumbprint().toString())) throw new IllegalArgumentException();
        keys.put(entry.getKey(), publicKey);
      }
      if (!signing.toPublicJWK().computeThumbprint().equals(keys.get(id).computeThumbprint()))
        throw new IllegalArgumentException();
      credentials = new Credentials(id, signing, Map.copyOf(keys));
      return credentials;
    } catch (Exception unavailable) {
      throw new ApiException(503, "Feature signing credentials are not configured");
    }
  }

  public void ready() { credentials(); }

  /** Mint a fresh, one-minute assertion for this destination and HTTP operation. */
  public String token(String audience, String method, String target, User user) {
    var c = credentials();
    String path = target.split("\\?", 2)[0];
    if (!allowed(c.id(), audience, method, path)) throw new ApiException(403, "Feature operation is not permitted");
    if (user != null && !"gateway".equals(c.id()))
      throw new ApiException(403, "Only the gateway may forward a user");
    try {
      Instant now = Instant.now();
      var claims = new JWTClaimsSet.Builder().issuer("workbench-feature:" + c.id()).subject(c.id())
          .audience(audience).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
          .expirationTime(Date.from(now.plusSeconds(60))).jwtID(UUID.randomUUID().toString())
          .claim("method", method).claim("target", target);
      if (user != null) claims.claim("actor", actor(user));
      var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(TYPE).keyID(c.id()).build(), claims.build());
      jwt.sign(new ECDSASigner(c.signing()));
      return jwt.serialize();
    } catch (Exception failed) { throw new ApiException(503, "Feature authentication unavailable"); }
  }

  /** Returns the verified actor, or null for an explicitly allowed service-only operation. */
  public User authenticate(HttpServletRequest request) {
    try {
      if (request.getHeader(KEY) != null || request.getHeader(IDENTITY) != null) throw new IllegalArgumentException();
      var headers = Collections.list(request.getHeaders(AUTHORIZATION));
      if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ") || headers.getFirst().length() > 16000)
        throw new IllegalArgumentException();
      var c = credentials();
      var jwt = SignedJWT.parse(headers.getFirst().substring(7));
      var h = jwt.getHeader();
      if (!JWSAlgorithm.ES256.equals(h.getAlgorithm()) || !TYPE.equals(h.getType())
          || !Set.of("alg", "typ", "kid").containsAll(h.toJSONObject().keySet())) throw new IllegalArgumentException();
      ECKey key = c.trusted().get(h.getKeyID());
      if (key == null || !jwt.verify(new ECDSAVerifier(key))) throw new IllegalArgumentException();
      var claims = jwt.getJWTClaimsSet();
      String sender = h.getKeyID();
      Instant now = Instant.now(), issued = claims.getIssueTime().toInstant(), expires = claims.getExpirationTime().toInstant();
      String target = request.getRequestURI() + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
      if (!("workbench-feature:" + sender).equals(claims.getIssuer()) || !sender.equals(claims.getSubject())
          || !List.of(c.id()).equals(claims.getAudience()) || claims.getJWTID() == null
          || issued.isAfter(now.plusSeconds(5)) || claims.getNotBeforeTime().toInstant().isAfter(now.plusSeconds(5))
          || !expires.isAfter(now) || !expires.isAfter(issued) || expires.isAfter(issued.plusSeconds(60))
          || !request.getMethod().equals(claims.getStringClaim("method")) || !target.equals(claims.getStringClaim("target")))
        throw new IllegalArgumentException();
      if (!allowed(sender, c.id(), request.getMethod(), request.getRequestURI()))
        throw new ApiException(403, "Feature operation is not permitted");
      Object actor = claims.getClaim("actor");
      if ("gateway".equals(sender) && request.getRequestURI().startsWith("/api/")) {
        if (!(actor instanceof Map)) throw new IllegalArgumentException();
        return principal(Json.object(actor));
      }
      if (actor != null) throw new IllegalArgumentException();
      return null;
    } catch (ApiException rejected) { throw rejected; }
    catch (Exception invalid) { throw new ApiException(401, "Signed feature authentication required"); }
  }

  public void verify(HttpServletRequest request) { authenticate(request); }

  private static boolean under(String path, String root) { return path.equals(root) || path.startsWith(root + "/"); }

  static boolean allowed(String sender, String receiver, String method, String path) {
    String lower = path.toLowerCase(Locale.ROOT);
    if (lower.matches(".*%(2f|5c|2e|3b).*" ) || path.contains("\\") || path.contains(";") || path.contains("//") || path.contains("..")) return false;
    if ("gateway".equals(sender)) return switch (receiver) {
      case "client360" -> ("POST".equals(method) && "/internal/daily-processing".equals(path))
          || under(path, "/api/client-information")
          || ("GET".equals(method) && path.equals("/internal/business-date"));
      case "mastersearch" -> under(path, "/api/master-search");
      case "inhousesystems" -> under(path, "/api/inhouse-systems/pdpa") || under(path, "/api/inhouse-systems/rws");
      case "export" -> under(path, "/api/exports");
      default -> false;
    };
    if ("export".equals(sender) && Set.of("mastersearch", "inhousesystems").contains(receiver))
      return "POST".equals(method) && Set.of("validate", "columns", "cutoff", "count", "rows")
          .stream().anyMatch(action -> path.equals("/internal/reports/" + action));
    if ("mastersearch".equals(sender) && "client360".equals(receiver))
      return "GET".equals(method) && path.equals("/internal/account-scope");
    // Account contact (name and email) lookup; read-only and service-only, never on behalf of a user.
    if ("pif-service".equals(sender) && "client360".equals(receiver))
      return "GET".equals(method) && path.matches("/internal/accounts/[^/]+/contact");
    return "gateway".equals(receiver) && "POST".equals(method)
        && ("export".equals(sender) && path.equals("/internal/features/export-notification")
            || "inhousesystems".equals(sender) && path.equals("/internal/features/pdpa-notification"));
  }

  static Map<String,Object> actor(User user) {
    return Json.map("provider", user.provider(), "oid", user.oid(), "name", user.name(), "username", user.username(),
        "roles", user.roles(), "claims", Json.map("tid", user.claims().get("tid")));
  }

  static User principal(Map<String,Object> p) {
    String provider = Json.text(p.get("provider")), oid = Json.text(p.get("oid"));
    var roles = Json.array(p.get("roles"));
    if (!provider.matches("[a-z][a-z0-9-]{0,39}") || oid.isBlank() || oid.length() > 200 || roles.size() > 100
        || roles.stream().anyMatch(r -> !(r instanceof String) || Json.text(r).length() > 100))
      throw new ApiException(401, "Invalid signed feature identity");
    return new User(provider, oid, Json.nullableText(p.get("name")), Json.nullableText(p.get("username")),
        roles.stream().map(Json::text).toList(), Json.object(p.get("claims")), "");
  }
}
