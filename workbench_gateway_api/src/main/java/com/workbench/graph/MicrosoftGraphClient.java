package com.workbench.graph;

import com.workbench.shared.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.stereotype.Service;

/** Read-only directory catalogue. It does not assign roles or change module access. */
@Service
public class MicrosoftGraphClient {
  static final String UUID_PATTERN = "(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
  static final URI GRAPH = URI.create("https://graph.microsoft.com/v1.0/groups");
  static final String SELECT = "id,displayName,securityEnabled,mailEnabled,groupTypes";
  static final int MAX_RESPONSE_BYTES = 1_048_576;
  final Env env;
  final Transport transport;
  final Clock clock;
  final Sleeper sleeper;
  final URI groups;
  final String authority;
  String cachedToken, credentialKey;
  Instant tokenExpires = Instant.EPOCH, catalogueExpires = Instant.EPOCH;
  Catalogue cachedCatalogue;
  final Map<String, GroupUsers> memberCache = new LinkedHashMap<>(16, 0.75f, true);

  public record GroupUsers(
      Map<String, Object> group,
      List<Map<String, Object>> items,
      List<Map<String, Object>> nestedGroups,
      String tenantId,
      Instant fetchedAt,
      Instant cacheExpiresAt,
      boolean cached) {
    public Map<String, Object> json() {
      long limited =
          items.stream()
              .filter(
                  user ->
                      List.of("displayName", "userPrincipalName", "mail").stream()
                          .allMatch(field -> Json.text(user.get(field)).isBlank()))
              .count();
      return Json.map(
          "group",
          group,
          "items",
          items,
          "total",
          items.size(),
          "groups",
          nestedGroups,
          "groupCount",
          nestedGroups.size(),
          "tenantId",
          tenantId,
          "source",
          "microsoft-graph",
          "membership",
          "direct",
          "limitedProfileCount",
          limited,
          "fetchedAt",
          fetchedAt.toString(),
          "cacheExpiresAt",
          cacheExpiresAt.toString(),
          "cached",
          cached);
    }
  }

  record Credentials(String tenant, String client, String secret) {
    @Override
    public String toString() {
      return "[Graph credentials redacted]";
    }
  }

  record Reply(int status, Map<String, List<String>> headers, String body) {
    String header(String name) {
      return headers.entrySet().stream()
          .filter(e -> e.getKey().equalsIgnoreCase(name))
          .findFirst()
          .map(e -> e.getValue().getFirst())
          .orElse("");
    }
  }

  interface Transport {
    Reply send(HttpRequest request) throws IOException, InterruptedException;
  }

  interface Sleeper {
    void sleep(long milliseconds) throws InterruptedException;
  }

  public record Catalogue(
      List<Map<String, Object>> items,
      String tenantId,
      Instant fetchedAt,
      Instant cacheExpiresAt,
      boolean cached) {
    public Map<String, Object> json() {
      return Json.map(
          "items",
          items,
          "total",
          items.size(),
          "tenantId",
          tenantId,
          "source",
          "microsoft-graph",
          "fetchedAt",
          fetchedAt.toString(),
          "cacheExpiresAt",
          cacheExpiresAt.toString(),
          "cached",
          cached);
    }
  }

  @org.springframework.beans.factory.annotation.Autowired
  public MicrosoftGraphClient(Env env) {
    this(
        env,
        realTransport(),
        Clock.systemUTC(),
        Thread::sleep,
        GRAPH,
        "https://login.microsoftonline.com/");
  }

  // Test seam only. Endpoint overrides are not exposed through runtime configuration.
  MicrosoftGraphClient(
      Env env, Transport transport, Clock clock, Sleeper sleeper, URI groups, String authority) {
    this.env = env;
    this.transport = transport;
    this.clock = clock;
    this.sleeper = sleeper;
    this.groups = groups;
    this.authority = authority;
  }

  static Transport realTransport() {
    HttpClient http =
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    return request -> {
      CompletableFuture<HttpResponse<String>> future =
          http.sendAsync(request, info -> new LimitedBody());
      try {
        HttpResponse<String> response =
            future.get(
                request.timeout().orElse(Duration.ofSeconds(15)).toMillis(), TimeUnit.MILLISECONDS);
        return new Reply(response.statusCode(), response.headers().map(), response.body());
      } catch (TimeoutException failure) {
        future.cancel(true);
        throw new HttpTimeoutException("Graph request exceeded its timeout");
      } catch (InterruptedException failure) {
        future.cancel(true);
        throw failure;
      } catch (ExecutionException failure) {
        if (failure.getCause() instanceof ApiException known) throw known;
        if (failure.getCause() instanceof IOException io) throw io;
        throw new IOException("Graph transport failed");
      }
    };
  }

  static class LimitedBody implements HttpResponse.BodySubscriber<String> {
    final CompletableFuture<String> result = new CompletableFuture<>();
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    Flow.Subscription subscription;

    public CompletionStage<String> getBody() {
      return result;
    }

    public void onSubscribe(Flow.Subscription value) {
      subscription = value;
      value.request(1);
    }

    public void onNext(List<ByteBuffer> buffers) {
      for (ByteBuffer buffer : buffers) {
        if (bytes.size() + buffer.remaining() > MAX_RESPONSE_BYTES) {
          subscription.cancel();
          result.completeExceptionally(
              error(
                  502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned an oversized response"));
          return;
        }
        byte[] chunk = new byte[buffer.remaining()];
        buffer.get(chunk);
        bytes.writeBytes(chunk);
      }
      subscription.request(1);
    }

    public void onError(Throwable failure) {
      result.completeExceptionally(failure);
    }

    public void onComplete() {
      result.complete(bytes.toString(StandardCharsets.UTF_8));
    }
  }

  static ApiException error(int status, String code, String text) {
    return new ApiException(status, code, text);
  }

  int setting(String name, int fallback, int min, int max) {
    return Math.max(min, Math.min(max, env.number(name, fallback)));
  }

  Credentials credentials() {
    if (!env.flag("ENTRA_GRAPH_ENABLED"))
      throw error(503, "GRAPH_NOT_CONFIGURED", "Microsoft Graph directory access is not enabled");
    String tenant = env.get("ENTRA_GRAPH_TENANT_ID", env.get("ENTRA_TENANT_ID")),
        client = env.get("ENTRA_GRAPH_CLIENT_ID");
    String secret = env.get("ENTRA_GRAPH_CLIENT_SECRET"),
        file = env.get("ENTRA_GRAPH_CLIENT_SECRET_FILE");
    if (!file.isBlank() && !secret.isBlank())
      throw error(
          503, "GRAPH_NOT_CONFIGURED", "Configure only one Microsoft Graph credential source");
    if (!file.isBlank())
      try {
        if (Files.size(Path.of(file)) > 16384) throw new IOException();
        secret = Files.readString(Path.of(file)).trim();
      } catch (Exception failure) {
        throw error(
            503, "GRAPH_NOT_CONFIGURED", "The Microsoft Graph credential file is unavailable");
      }
    if (!tenant.matches(UUID_PATTERN) || !client.matches(UUID_PATTERN) || secret.isBlank())
      throw error(
          503,
          "GRAPH_NOT_CONFIGURED",
          "Microsoft Graph tenant, client and credential configuration is incomplete");
    if (!env.get("ENTRA_TENANT_ID").isBlank()
        && !tenant.equalsIgnoreCase(env.get("ENTRA_TENANT_ID")))
      throw error(
          503,
          "GRAPH_TENANT_MISMATCH",
          "The Microsoft Graph tenant must match the Workbench tenant");
    return new Credentials(tenant, client, secret);
  }

  public Map<String, Object> configuration() {
    try {
      Credentials c = credentials();
      return Json.map(
          "enabled",
          true,
          "configured",
          true,
          "tenantId",
          c.tenant,
          "authentication",
          "client_credentials",
          "permissionVerified",
          false);
    } catch (ApiException failure) {
      return Json.map(
          "enabled",
          env.flag("ENTRA_GRAPH_ENABLED"),
          "configured",
          false,
          "code",
          failure.code,
          "message",
          failure.getMessage());
    }
  }

  Duration remaining(Instant deadline) {
    Duration value = Duration.between(clock.instant(), deadline);
    if (value.isNegative() || value.isZero())
      throw error(504, "GRAPH_TIMEOUT", "Microsoft Graph directory retrieval timed out");
    return value.compareTo(Duration.ofSeconds(15)) > 0 ? Duration.ofSeconds(15) : value;
  }

  Reply send(HttpRequest request) {
    try {
      return transport.send(request);
    } catch (HttpTimeoutException failure) {
      throw error(504, "GRAPH_TIMEOUT", "Microsoft Graph request timed out");
    } catch (InterruptedException failure) {
      Thread.currentThread().interrupt();
      throw error(503, "GRAPH_UNAVAILABLE", "Microsoft Graph request was interrupted");
    } catch (IOException failure) {
      throw error(502, "GRAPH_UNAVAILABLE", "Microsoft Graph could not be reached");
    }
  }

  Map<String, Object> payload(Reply response) {
    try {
      Object parsed = Json.decode(response.body);
      if (!(parsed instanceof Map<?, ?>)) throw new IllegalArgumentException();
      return Json.object(parsed);
    } catch (Exception failure) {
      throw error(502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned an invalid response");
    }
  }

  static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  String token(Credentials credentials, Instant deadline) {
    String key = Json.hash(List.of(credentials.tenant, credentials.client, credentials.secret));
    if (!key.equals(credentialKey)) {
      credentialKey = key;
      cachedToken = null;
      cachedCatalogue = null;
      catalogueExpires = Instant.EPOCH;
      memberCache.clear();
    }
    if (cachedToken != null && tokenExpires.isAfter(clock.instant().plusSeconds(60)))
      return cachedToken;
    String body =
        "grant_type=client_credentials&client_id="
            + encode(credentials.client)
            + "&client_secret="
            + encode(credentials.secret)
            + "&scope="
            + encode("https://graph.microsoft.com/.default");
    Reply result =
        send(
            HttpRequest.newBuilder(
                    URI.create(authority + credentials.tenant + "/oauth2/v2.0/token"))
                .timeout(remaining(deadline))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build());
    if (result.status != 200)
      throw error(
          503,
          "GRAPH_AUTHENTICATION_FAILED",
          "The backend could not authenticate to Microsoft Graph; check its application"
              + " credentials");
    Map<String, Object> data = payload(result);
    String value = Json.text(data.get("access_token"));
    int lifetime = Json.integer(data.get("expires_in"), 0);
    if (value.isBlank()
        || lifetime < 1
        || lifetime > 86400
        || !"Bearer".equalsIgnoreCase(Json.text(data.get("token_type"))))
      throw error(502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph token response is invalid");
    cachedToken = value;
    tokenExpires = clock.instant().plusSeconds(lifetime);
    return value;
  }

  URI continuation(String value) {
    return continuation(value, groups);
  }

  URI continuation(String value, URI resource) {
    try {
      URI next = URI.create(value);
      if (!Objects.equals(next.getScheme(), resource.getScheme())
          || !Objects.equals(next.getHost(), resource.getHost())
          || next.getPort() != resource.getPort()
          || !Objects.equals(next.getPath(), resource.getPath())
          || next.getRawUserInfo() != null
          || next.getRawFragment() != null) throw new IllegalArgumentException();
      return next;
    } catch (Exception failure) {
      throw error(
          502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned an unsafe continuation link");
    }
  }

  Reply page(URI uri, Credentials credentials, Instant deadline) {
    boolean refreshed = false;
    for (int attempt = 0; attempt < 3; attempt++) {
      String bearer = token(credentials, deadline);
      var request =
          HttpRequest.newBuilder(uri)
              .timeout(remaining(deadline))
              .header("Authorization", "Bearer " + bearer)
              .header("Accept", "application/json");
      if (uri.getPath().contains("/members/microsoft.graph."))
        request.header("ConsistencyLevel", "eventual");
      Reply response = send(request.GET().build());
      if (response.status == 200) return response;
      if (response.status == 404 && uri.getPath().startsWith(groups.getPath() + "/"))
        throw error(
            404, "GRAPH_GROUP_NOT_FOUND", "The selected Entra group is no longer available");
      if (response.status == 401 && !refreshed) {
        cachedToken = null;
        refreshed = true;
        continue;
      }
      if (response.status == 403)
        throw error(
            503,
            "GRAPH_PERMISSION_DENIED",
            "The backend Graph application lacks approved directory-read permissions or admin"
                + " consent");
      if (response.status == 429) {
        int seconds = Json.integer(response.header("Retry-After"), 1);
        if (attempt >= 2
            || seconds > 2
            || seconds < 0
            || clock.instant().plusSeconds(Math.max(1, seconds)).isAfter(deadline))
          throw error(503, "GRAPH_THROTTLED", "Microsoft Graph is busy; try again later");
        try {
          sleeper.sleep(Math.max(1, seconds) * 1000L);
        } catch (InterruptedException failure) {
          Thread.currentThread().interrupt();
          throw error(503, "GRAPH_UNAVAILABLE", "Microsoft Graph request was interrupted");
        }
        continue;
      }
      throw error(
          502,
          response.status == 401 ? "GRAPH_AUTHENTICATION_FAILED" : "GRAPH_UNAVAILABLE",
          "Microsoft Graph directory retrieval failed");
    }
    throw error(503, "GRAPH_UNAVAILABLE", "Microsoft Graph directory retrieval could not complete");
  }

  public synchronized Catalogue groups() {
    Credentials credentials = credentials();
    String key = Json.hash(List.of(credentials.tenant, credentials.client, credentials.secret));
    if (key.equals(credentialKey)
        && cachedCatalogue != null
        && catalogueExpires.isAfter(clock.instant()))
      return new Catalogue(
          cachedCatalogue.items,
          credentials.tenant,
          cachedCatalogue.fetchedAt,
          catalogueExpires,
          true);
    Instant deadline =
        clock.instant().plusSeconds(setting("ENTRA_GRAPH_TIMEOUT_SECONDS", 30, 5, 120));
    Map<String, Map<String, Object>> records = new LinkedHashMap<>();
    Set<URI> visited = new HashSet<>();
    URI next = URI.create(groups + "?$select=" + SELECT + "&$top=999");
    int maximum = setting("ENTRA_GRAPH_MAX_GROUPS", 50000, 1, 100000),
        pages = setting("ENTRA_GRAPH_MAX_PAGES", 200, 1, 1000);
    while (next != null) {
      if (visited.size() >= pages || !visited.add(next))
        throw error(
            502,
            "GRAPH_RESULT_LIMIT",
            "Group retrieval exceeded its page limit or returned a repeated page");
      Map<String, Object> body = payload(page(next, credentials, deadline));
      if (!(body.get("value") instanceof List<?>))
        throw error(502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph group response is invalid");
      for (Object object : Json.array(body.get("value"))) {
        Map<String, Object> group = Json.object(object);
        String id = Json.text(group.get("id"));
        if (!id.matches(UUID_PATTERN))
          throw error(
              502,
              "GRAPH_RESPONSE_INVALID",
              "Microsoft Graph returned an invalid group identifier");
        Object name = group.get("displayName"),
            security = group.get("securityEnabled"),
            mail = group.get("mailEnabled");
        if ((name != null && !(name instanceof String))
            || (security != null && !(security instanceof Boolean))
            || (mail != null && !(mail instanceof Boolean)))
          throw error(
              502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned invalid group metadata");
        List<Object> types = Json.array(group.get("groupTypes"));
        if (types.stream().anyMatch(t -> !(t instanceof String)))
          throw error(
              502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned invalid group types");
        records.put(
            id.toLowerCase(Locale.ROOT),
            Collections.unmodifiableMap(
                Json.map(
                    "id",
                    id,
                    "displayName",
                    name,
                    "securityEnabled",
                    security,
                    "mailEnabled",
                    mail,
                    "groupTypes",
                    List.copyOf(types))));
        if (records.size() > maximum)
          throw error(
              502,
              "GRAPH_RESULT_LIMIT",
              "Group retrieval exceeded its configured limit; no partial result returned");
      }
      Object link = body.get("@odata.nextLink");
      if (link != null && (!(link instanceof String) || Json.text(link).isBlank()))
        throw error(
            502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned an invalid continuation link");
      next = link == null ? null : continuation(Json.text(link));
    }
    List<Map<String, Object>> items = new ArrayList<>(records.values());
    items.sort(
        Comparator.comparing(
                (Map<String, Object> g) -> Json.text(g.get("displayName")),
                String.CASE_INSENSITIVE_ORDER)
            .thenComparing(g -> Json.text(g.get("id"))));
    Instant fetched = clock.instant();
    catalogueExpires = fetched.plusSeconds(setting("ENTRA_GRAPH_CACHE_SECONDS", 300, 0, 3600));
    cachedCatalogue =
        new Catalogue(List.copyOf(items), credentials.tenant, fetched, catalogueExpires, false);
    return cachedCatalogue;
  }

  /** Direct users and child groups only; no transitive traversal, other object types or writes. */
  public synchronized GroupUsers groupUsers(String requestedId) {
    if (requestedId == null || !requestedId.matches(UUID_PATTERN))
      throw error(400, "GRAPH_GROUP_ID_INVALID", "A valid Entra group Object ID is required");
    String id = requestedId.toLowerCase(Locale.ROOT);
    Credentials credentials = credentials();
    String key = Json.hash(List.of(credentials.tenant, credentials.client, credentials.secret));
    memberCache.values().removeIf(value -> !value.cacheExpiresAt.isAfter(clock.instant()));
    GroupUsers cached = memberCache.get(id);
    if (key.equals(credentialKey) && cached != null)
      return new GroupUsers(
          cached.group,
          cached.items,
          cached.nestedGroups,
          cached.tenantId,
          cached.fetchedAt,
          cached.cacheExpiresAt,
          true);
    Instant deadline =
        clock.instant().plusSeconds(setting("ENTRA_GRAPH_TIMEOUT_SECONDS", 30, 5, 120));
    Map<String, Object> metadata =
        payload(
            page(
                URI.create(groups + "/" + id + "?$select=id,displayName,groupTypes"),
                credentials,
                deadline));
    if (!id.equalsIgnoreCase(Json.text(metadata.get("id")))
        || (metadata.get("displayName") != null
            && !(metadata.get("displayName") instanceof String)))
      throw error(502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned invalid group metadata");
    if (!(metadata.get("groupTypes") instanceof List<?>)
        || Json.array(metadata.get("groupTypes")).stream()
            .anyMatch(type -> !(type instanceof String)))
      throw error(502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned invalid group types");
    List<Object> groupTypes = List.copyOf(Json.array(metadata.get("groupTypes")));
    Map<String, Object> group =
        Collections.unmodifiableMap(
            Json.map(
                "id", id, "displayName", metadata.get("displayName"), "groupTypes", groupTypes));
    URI resource = URI.create(groups + "/" + id + "/members/microsoft.graph.user");
    URI next =
        URI.create(
            resource + "?$select=id,displayName,mail,userPrincipalName&$top=999&$count=true");
    Set<URI> visited = new HashSet<>();
    Map<String, Map<String, Object>> records = new LinkedHashMap<>();
    int maximum = setting("ENTRA_GRAPH_MAX_MEMBERS", 10000, 1, 50000);
    int pages = setting("ENTRA_GRAPH_MAX_PAGES", 200, 1, 1000);
    while (next != null) {
      if (visited.size() >= pages || !visited.add(next))
        throw error(
            502,
            "GRAPH_RESULT_LIMIT",
            "User retrieval exceeded its page limit or returned a repeated page");
      Map<String, Object> body = payload(page(next, credentials, deadline));
      if (!(body.get("value") instanceof List<?>))
        throw error(502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph user response is invalid");
      for (Object object : Json.array(body.get("value"))) {
        Map<String, Object> user = Json.object(object);
        String userId = Json.text(user.get("id"));
        if (!userId.matches(UUID_PATTERN)
            || (user.get("@odata.type") != null
                && !"#microsoft.graph.user".equals(user.get("@odata.type"))))
          throw error(
              502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned an invalid user object");
        Map<String, Object> projected = Json.map("id", userId);
        for (String field : List.of("displayName", "mail", "userPrincipalName")) {
          Object value = user.get(field);
          if (value != null && !(value instanceof String))
            throw error(
                502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned invalid user metadata");
          projected.put(field, value);
        }
        records.put(userId.toLowerCase(Locale.ROOT), Collections.unmodifiableMap(projected));
        if (records.size() > maximum)
          throw error(
              502,
              "GRAPH_RESULT_LIMIT",
              "User retrieval exceeded its configured limit; no partial result returned");
      }
      Object link = body.get("@odata.nextLink");
      if (link != null && (!(link instanceof String) || Json.text(link).isBlank()))
        throw error(
            502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph returned an invalid continuation link");
      next = link == null ? null : continuation(Json.text(link), resource);
    }
    List<Map<String, Object>> items = new ArrayList<>(records.values());
    items.sort(
        Comparator.comparing(
                (Map<String, Object> user) -> Json.text(user.get("displayName")),
                String.CASE_INSENSITIVE_ORDER)
            .thenComparing(user -> Json.text(user.get("id"))));
    List<Map<String, Object>> nestedGroups = new ArrayList<>();
    // Microsoft 365 groups cannot contain groups; that cast is unsupported by Graph.
    if (!groupTypes.contains("Unified")) {
      URI nestedResource = URI.create(groups + "/" + id + "/members/microsoft.graph.group");
      URI nestedPage = URI.create(nestedResource + "?$select=id,displayName&$top=999&$count=true");
      Set<URI> nestedVisited = new HashSet<>();
      Map<String, Map<String, Object>> nested = new LinkedHashMap<>();
      while (nestedPage != null) {
        if (nestedVisited.size() >= pages || !nestedVisited.add(nestedPage))
          throw error(
              502,
              "GRAPH_RESULT_LIMIT",
              "Nested-group retrieval exceeded its page limit or returned a repeated page");
        Map<String, Object> body = payload(page(nestedPage, credentials, deadline));
        if (!(body.get("value") instanceof List<?>))
          throw error(
              502, "GRAPH_RESPONSE_INVALID", "Microsoft Graph nested-group response is invalid");
        for (Object object : Json.array(body.get("value"))) {
          Map<String, Object> child = Json.object(object);
          String childId = Json.text(child.get("id"));
          if (!childId.matches(UUID_PATTERN)
              || (child.get("@odata.type") != null
                  && !"#microsoft.graph.group".equals(child.get("@odata.type")))
              || (child.get("displayName") != null
                  && !(child.get("displayName") instanceof String)))
            throw error(
                502,
                "GRAPH_RESPONSE_INVALID",
                "Microsoft Graph returned invalid nested-group metadata");
          nested.put(
              childId.toLowerCase(Locale.ROOT),
              Collections.unmodifiableMap(
                  Json.map("id", childId, "displayName", child.get("displayName"))));
          if (items.size() + nested.size() > maximum)
            throw error(
                502,
                "GRAPH_RESULT_LIMIT",
                "Membership retrieval exceeded its configured limit; no partial result returned");
        }
        Object link = body.get("@odata.nextLink");
        if (link != null && (!(link instanceof String) || Json.text(link).isBlank()))
          throw error(
              502,
              "GRAPH_RESPONSE_INVALID",
              "Microsoft Graph returned an invalid continuation link");
        nestedPage = link == null ? null : continuation(Json.text(link), nestedResource);
      }
      nestedGroups.addAll(nested.values());
      nestedGroups.sort(
          Comparator.comparing(
                  (Map<String, Object> child) -> Json.text(child.get("displayName")),
                  String.CASE_INSENSITIVE_ORDER)
              .thenComparing(child -> Json.text(child.get("id"))));
    }
    Instant fetched = clock.instant();
    GroupUsers result =
        new GroupUsers(
            group,
            List.copyOf(items),
            List.copyOf(nestedGroups),
            credentials.tenant,
            fetched,
            fetched.plusSeconds(setting("ENTRA_GRAPH_CACHE_SECONDS", 300, 0, 3600)),
            false);
    memberCache.put(id, result);
    int limit = setting("ENTRA_GRAPH_MEMBER_CACHE_GROUPS", 8, 1, 32);
    while (memberCache.size() > limit) memberCache.remove(memberCache.keySet().iterator().next());
    return result;
  }
}
