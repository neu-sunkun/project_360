package com.workbench.gateway;

import com.workbench.navigation.NavigationController;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.ServiceTokens;
import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.*;
import java.io.InputStream;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.bind.annotation.*;

@RestController
public class GatewayController {
  final Env env;
  final MachineTokens tokens;
  private final ModuleRegistry modules;
  @org.springframework.beans.factory.annotation.Autowired
  com.workbench.security.Sessions sessions;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  ServiceTokens serviceTokens;
  final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  volatile List<Map<String, Object>> routes = List.of();
  volatile Map<String, Object> registry = Map.of();
  final Map<String, Breaker> breakers = new ConcurrentHashMap<>();
  final Map<String, long[]> limits = new ConcurrentHashMap<>();

  static class Breaker {
    int failures;
    long opened, probe;
    String state = "CLOSED";

    synchronized boolean allow(int reset) {
      long now = System.currentTimeMillis();
      if (state.equals("CLOSED")) return true;
      if (state.equals("OPEN") && now - opened < reset) return false;
      state = "HALF_OPEN";
      if (probe != 0 && now - probe < reset) return false;
      probe = now;
      return true;
    }

    synchronized void result(boolean success, int threshold) {
      probe = 0;
      if (success) {
        failures = 0;
        state = "CLOSED";
      } else if (++failures >= threshold || state.equals("HALF_OPEN")) {
        state = "OPEN";
        opened = System.currentTimeMillis();
      }
    }
  }

  public GatewayController(Env env, MachineTokens tokens) {
    this(env, tokens, new ModuleRegistry(env));
  }

  @org.springframework.beans.factory.annotation.Autowired
  public GatewayController(Env env, MachineTokens tokens, ModuleRegistry modules) {
    this.env = env;
    this.tokens = tokens;
    this.modules = modules;
    if (!List.of("gateway-key", "entra").contains(env.get("DELEGATION_AUTH_MODE", "gateway-key")))
      throw new IllegalStateException("Invalid delegation authentication mode");
    reload();
  }

  synchronized void reload() {
    Map<String, Object>
        registry =
            Json.object(
                env.get("MICROSERVICES_CONFIG_PATH").isBlank()
                    ? Resources.json("config/microservices.json")
                    : readRegistry()),
        defaults = Json.object(registry.get("defaults"));
    List<Map<String, Object>> next = new ArrayList<>();
    for (Map<String, Object> source : Json.objects(registry.get("services"))) {
      String target = env.get(Json.text(source.get("baseUrlEnv")));
      if (target.isBlank()) continue;
      URI.create(target);
      Map<String, Object> route = new LinkedHashMap<>(defaults);
      route.putAll(source);
      route.put("roles",Set.of("hr","finance").contains(Json.text(source.get("serviceKey")))
          ? List.of("superadmin") : ModuleRegistry.roleCodes(route.get("roles")));
      for (String key : List.of("rateLimit", "breaker")) {
        Map<String, Object> merged = new LinkedHashMap<>(Json.object(defaults.get(key)));
        merged.putAll(Json.object(source.get(key)));
        route.put(key, merged);
      }
      route.put("target", target.replaceAll("/+$", ""));
      next.add(route);
    }
    next.sort(Comparator.comparingInt(r -> -Json.text(r.get("pathPrefix")).length()));
    routes = next;
    this.registry = registry;
    for(var aggregate:Json.objects(registry.get("aggregates")))
      aggregate.put("roles",ModuleRegistry.roleCodes(aggregate.get("roles")));
  }

  Object readRegistry() {
    try {
      return Json.decode(Files.readString(Path.of(env.get("MICROSERVICES_CONFIG_PATH"))));
    } catch (Exception failure) {
      throw new ApiException(400, "Gateway configuration could not be loaded");
    }
  }

  void authorization(
      HttpRequest.Builder upstream, HttpServletRequest request, Map<String, Object> route) {
    if (Boolean.TRUE.equals(route.get("m2m")))
      upstream.header(
          "Authorization",
          "Bearer "
              + tokens.get(
                  Json.text(route.getOrDefault("m2mTokenEndpointEnv", "M2M_TOKEN_ENDPOINT")),
                  Json.text(route.get("m2mClientIdEnv")),
                  Json.text(route.get("m2mClientSecretEnv")),
                  Json.text(route.getOrDefault("m2mScopeEnv", "M2M_SCOPE"))));
    else if (Boolean.TRUE.equals(route.get("forwardAuthorization"))
        && request.getHeader("Authorization") != null)
      upstream.header("Authorization", request.getHeader("Authorization"));
  }

  public static String actor(User user) {
    if (user.provider().equals("entra")) {
      String tenant = Json.text(user.claims().get("tid")),
          oid = Json.text(user.claims().get("oid"));
      String uuid = "[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}";
      if (!tenant.matches(uuid) || !oid.matches(uuid)) return null;
      return "entra-" + tenant.toLowerCase() + "-" + oid.toLowerCase();
    }
    if (!List.of("keycloak", "bypass").contains(user.provider())
        || !user.oid().matches("[a-zA-Z0-9._@-]+")) return null;
    String value = user.ownerKey();
    return value.length() > 120 ? null : value;
  }

  static String safe(String value) {
    return value == null
        ? null
        : value.matches("[\\x20-\\x7e]*")
            ? value
            : URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
  }

  void identity(
      HttpRequest.Builder upstream, HttpServletRequest request, String service, boolean workflow) {
    User user = User.from(request);
    // Existing independently owned workflow services still understand the supervisor
    // wire role. Derive it only from resolved RBAC superadmin, never browser/token roles.
    List<String> upstreamRoles=new ArrayList<>(user.roles());
    if(workflow && user.has("superadmin")) upstreamRoles.add("sup");
    Map<String, Object> headers =
        Json.map(
            "x-user-oid",
            user.oid(),
            "x-user-name",
            user.actionName(),
            "x-user-email",
            user.claims().getOrDefault("email", user.username()),
            "x-user-roles",
            String.join(",", upstreamRoles),
            "x-user-provider",
            user.provider(),
            "x-session-id",
            NavigationController.session(request).get("sessionId"),
            "x-request-id",
            request.getAttribute("requestId"),
            "x-gateway-service",
            service);
    if (workflow) {
      headers.put("x-actor", actor(user));
      headers.put("x-auth-provider", user.provider());
    }
    headers.forEach(
        (k, v) -> {
          if (v != null && !Json.text(v).isEmpty()) upstream.header(k, safe(Json.text(v)));
        });
  }

  static String fileKey(Env env, String name, String message) {
    try {
      String path = name.equals("NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE")
          ? env.get(name, env.get("NOTIFICATION_DLQ_GATEWAY_KEY_FILE")) : env.get(name);
      String key = Files.readString(Path.of(path)).trim();
      if (key.length() < 32) throw new IllegalArgumentException();
      return key;
    } catch (Exception e) {
      throw new ApiException(
          503,
          name.startsWith("EXECUTION")
              ? "EXECUTION_RECOVERY_NOT_CONFIGURED"
              : "NOTIFICATION_RECOVERY_NOT_CONFIGURED",
          message);
    }
  }

  void recovery(HttpServletRequest request, HttpRequest.Builder upstream) {
    String path = request.getRequestURI();
    if (!request.getMethod().equals("POST")) return;
    boolean execution =
        path.matches(
                "/api/services/workflow-platform/api/v1/process-instances/failures/[^/]+/restart")
            || path.matches(
                "/api/services/workflow-platform-cases/api/v1/cases/\\d+/workflow/retry");
    boolean deliveryRetry =
        path.matches(
            "/api/services/workflow-platform-notifications/api/v1/deliveries/\\d+/retry");
    if (execution || deliveryRetry) {
      User user = User.from(request);
      if (user.oid() == null || user.oid().isBlank() || !user.has("superadmin"))
        throw new ApiException(
            403,
            execution ? "EXECUTION_RECOVERY_FORBIDDEN" : "NOTIFICATION_RECOVERY_FORBIDDEN",
            execution
                ? "A superadmin role is required to restart failed executions"
                : "A verified superadmin role is required to retry email deliveries");
      if(execution && "jwt".equals(env.get("SERVICE_AUTH_MODE","shared-key"))) {
        if(serviceTokens==null)throw new ApiException(503,"Service authentication unavailable");
        serviceTokens.requireTransport(upstream.build().uri());
        boolean cases=path.startsWith("/api/services/workflow-platform-cases/");
        String target=path.substring(path.indexOf("/api/v1/"));
        upstream.header(ServiceTokens.HEADER,"Bearer "+serviceTokens.issue("workbench-api",cases?"case-api":"workflow-service",
            List.of(cases?"case.recover":"execution.recover"),Json.map("actor",actor(user),"sid",NavigationController.session(request).get("sessionId"),
                "method",request.getMethod(),"path",target,"query",Objects.toString(request.getQueryString(),""),"user_token_hash",Json.sha256(request.getHeader("Authorization")),"operator",true)));
        return;
      }
      upstream.header(
          execution ? "x-execution-recovery-key" : "x-notification-recovery-key",
          fileKey(
              env,
              execution
                  ? "EXECUTION_RECOVERY_GATEWAY_KEY_FILE"
                  : "NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE",
              execution
                  ? "Execution recovery credentials are not configured"
                  : "Notification recovery credentials are not configured"));
    }
  }

  void rate(Map<String, Object> route, HttpServletRequest request, HttpServletResponse response) {
    Map<String, Object> config = Json.object(route.get("rateLimit"));
    int maximum = Json.integer(config.get("max"), 300),
        window = Json.integer(config.get("windowMs"), 60000);
    String key = route.get("serviceKey") + ":" + User.from(request).ownerKey();
    long now = System.currentTimeMillis();
    long[] entry =
        limits.compute(
            key,
            (k, old) ->
                old == null || old[1] <= now
                    ? new long[] {1, now + window}
                    : new long[] {old[0] + 1, old[1]});
    response.setHeader("RateLimit-Limit", String.valueOf(maximum));
    response.setHeader("RateLimit-Remaining", String.valueOf(Math.max(0, maximum - entry[0])));
    response.setHeader(
        "RateLimit-Reset", String.valueOf(Math.max(1, (entry[1] - now + 999) / 1000)));
    if (entry[0] > maximum) {
      response.setHeader("Retry-After", String.valueOf(Math.max(1, (entry[1] - now + 999) / 1000)));
      throw new ApiException(429, "RATE_LIMITED", "Too many requests");
    }
    if (limits.size() > 10000) limits.entrySet().removeIf(e -> e.getValue()[1] < now);
  }

  @RequestMapping("/api/services/{service}/**")
  public void proxy(
      @PathVariable String service, HttpServletRequest request, HttpServletResponse response)
      throws Exception {
    String path = request.getRequestURI();
    boolean notification = NotificationRoute.SERVICE.equals(service);
    if (notification && !NotificationRoute.matchesRoutePath(path)) throw NotificationRoute.forbidden();
    Map<String, Object> route =
        routes.stream()
            .filter(
                r -> {
                  String prefix = Json.text(r.get("pathPrefix"));
                  return path.equals(prefix) || path.startsWith(prefix + "/");
                })
            .findFirst()
            .orElse(null);
    if (route == null)
      throw new ApiException(
          service.startsWith("workflow-platform") ? 503 : 404,
          service.startsWith("workflow-platform") ? "SERVICE_NOT_CONFIGURED" : "NOT_FOUND",
          service.startsWith("workflow-platform")
              ? "Workflow service is not configured"
              : "Service route not found");
    if (notification != NotificationRoute.SERVICE.equals(route.get("serviceKey")))
      throw NotificationRoute.forbidden();
    String notificationPath = notification ? path.substring(NotificationRoute.PREFIX.length()) : null;
    boolean deliveryList = notification && NotificationRoute.requireAccess(
        User.from(request), request.getMethod(), notificationPath);

    String key = Json.text(route.get("serviceKey"));
    boolean workflow = key.startsWith("workflow-platform");
    boolean caseApi = "workflow-platform-cases".equals(key);
    String suffix =
        Boolean.FALSE.equals(route.get("stripPrefix"))
            ? path
            : path.substring(Json.text(route.get("pathPrefix")).length());
    if (suffix.isEmpty()) suffix = "/";
    if ((caseApi || "workflow-platform".equals(key))
        && (atOrBelow(suffix, "/api/v1/internal") || atOrBelow(suffix, "/actuator")))
      throw new ApiException(403, "MODULE_ACCESS_DENIED", "Module access denied");
    List<String> methods = Json.array(route.get("methods")).stream().map(Json::text).toList();
    if (!methods.contains(request.getMethod())) {
      if (notification) throw NotificationRoute.forbidden();
      response.setHeader("Allow", String.join(", ", methods));
      throw new ApiException(
          405, "METHOD_NOT_ALLOWED", request.getMethod() + " is not allowed on " + key);
    }
    User user = User.from(request);
    if (caseApi) requireCaseModule(user, request.getMethod(), suffix);
    if (Json.array(route.get("roles")).stream().noneMatch(r -> user.has(Json.text(r))))
      throw new ApiException(403, "FORBIDDEN", "Insufficient role");
    if (workflow
        && !List.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())
        && actor(user) == null)
      throw new ApiException(
          403, "ACTOR_ID_UNAVAILABLE", "Authenticated user has no supported stable actor ID");
    rate(route, request, response);
    String target =
        Json.text(route.get("target"))
            + suffix
            + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
    if(env.get("SERVICE_AUTH_MODE","shared-key").equals("jwt")&&List.of("workflow-platform","workflow-platform-cases").contains(key)) {
      if(serviceTokens==null)throw new ApiException(503,"Service authentication unavailable");
      serviceTokens.requireTransport(URI.create(target));
    }
    URI upstreamUri = URI.create(target);
    if (notification && !notificationPath.equals(upstreamUri.getRawPath())) throw NotificationRoute.forbidden();
    HttpRequest.Builder upstream =
        HttpRequest.newBuilder(upstreamUri)
            .timeout(Duration.ofMillis(Json.integer(route.get("timeoutMs"), 10000)));
    identity(upstream, request, key, workflow);
    boolean delegationRoute = suffix.equals("/api/v1/delegation") || suffix.startsWith("/api/v1/delegation/");
    boolean taskCommand = (suffix.equals("/api/v1/tasks") || suffix.startsWith("/api/v1/tasks/"))
        && !List.of("GET", "HEAD", "OPTIONS").contains(request.getMethod());
    if (key.equals("workflow-platform") && (delegationRoute || taskCommand)) {
      if (env.get("SERVICE_AUTH_MODE","shared-key").equals("jwt")||env.get("DELEGATION_AUTH_MODE", "gateway-key").equals("entra")) {
        if (!"entra".equals(user.provider()) || actor(user) == null)
          throw new ApiException(403, "A verified Entra user is required for delegation");
        String bearer = request.getHeader("Authorization");
        if (bearer == null || !bearer.startsWith("Bearer ") || bearer.substring(7).isBlank())
          throw new ApiException(401, "An Entra user access token is required");
        // The route forwards the user's token; Workflow Service independently validates it.
        if (!Boolean.TRUE.equals(route.get("forwardAuthorization")) || Boolean.TRUE.equals(route.get("m2m")))
          throw new ApiException(503, "Delegation token forwarding is not configured");
      } else if (delegationRoute || !env.get("EXECUTION_RECOVERY_GATEWAY_KEY_FILE").isBlank()) {
        if (actor(user) == null) throw new ApiException(403, "Verified identity required");
        upstream.header("X-Delegation-Key", fileKey(env, "EXECUTION_RECOVERY_GATEWAY_KEY_FILE", "Delegation gateway trust is not configured"));
      }
    }
    recovery(request, upstream);
    if (deliveryList) upstream.header("x-notification-recovery-key", fileKey(env,
        "NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE", "Notification recovery credentials are not configured"));
    authorization(upstream, request, route);
    if (notification && "jwt".equals(env.get("SERVICE_AUTH_MODE", "shared-key"))) {
      if (serviceTokens == null) throw new ApiException(503, "Service authentication unavailable");
      serviceTokens.requireTransport(upstreamUri);
      String userTokenHash = upstream.build().headers().firstValue("Authorization")
          .map(Json::sha256).orElse(null);
      upstream.header(ServiceTokens.HEADER, "Bearer " + serviceTokens.issue(
          "workbench-api", "notification", List.of("notification.gateway"),
          Json.map("actor", actor(user), "sid", NavigationController.session(request).get("sessionId"),
              "method", request.getMethod(), "path", upstreamUri.getRawPath(),
              "query", Objects.toString(upstreamUri.getRawQuery(), ""), "user_token_hash", userTokenHash)));
    }
    for (String header : List.of("Content-Type", "Accept", "If-Match", "If-None-Match", "Range"))
      if (request.getHeader(header) != null) upstream.header(header, request.getHeader(header));
    Map<String, Object> breakerConfig = Json.object(route.get("breaker"));
    Breaker breaker = breakers.computeIfAbsent(key, k -> new Breaker());
    if (!breaker.allow(Json.integer(breakerConfig.get("resetMs"), 15000))) {
      response.setHeader("Retry-After", "15");
      throw new ApiException(
          503, "CIRCUIT_OPEN", "Service '" + key + "' is temporarily unavailable");
    }
    try {
      upstream.method(
          request.getMethod(),
          HttpRequest.BodyPublishers.ofInputStream(
              () -> {
                try {
                  return request.getInputStream();
                } catch (Exception e) {
                  throw new IllegalStateException();
                }
              }));
      boolean liveChange=suffix.equals("/api/v1/changes")||suffix.equals("/api/v1/cases/changes");
      if(liveChange)forwardLive(upstream.build(),response,user,Json.text(NavigationController.session(request).get("sessionId")));
      else forward(upstream.build(), response, false);
      breaker.result(
          response.getStatus() < 500, Json.integer(breakerConfig.get("failureThreshold"), 5));
    } catch (Exception e) {
      breaker.result(false, Json.integer(breakerConfig.get("failureThreshold"), 5));
      if (e instanceof java.net.http.HttpTimeoutException)
        throw new ApiException(504, "UPSTREAM_TIMEOUT", "Service '" + key + "' timed out");
      throw new ApiException(502, "UPSTREAM_UNAVAILABLE", "Service '" + key + "' is unavailable");
    }
  }

  private void requireCaseModule(User user, String method, String path) {
    // The gateway and upstream must classify the same path before selecting module roles.
    if (path.contains("%") || path.contains(";") || path.contains("\\") || path.contains("//")
        || Arrays.stream(path.split("/")).anyMatch(part -> part.equals(".") || part.equals("..")))
      throw new ApiException(400, "INVALID_CASE_API_PATH", "Invalid Case API path");
    if (user.has("superadmin")) return;
    if (!modules.allows(user, caseModules(method, path)))
      throw new ApiException(403, "MODULE_ACCESS_DENIED", "Module access denied");
  }

  private static Set<String> caseModules(String method, String path) {
    if ("POST".equals(method) && path.matches("/api/v1/cases/[0-9]+/workflow/retry"))
      return Set.of("cases", "admin-executions");
    if ("GET".equals(method) && path.matches("/api/v1/request-types(?:/[0-9]+)?"))
      return Set.of("cases", "admin-case-configuration", "access");
    if (atOrBelow(path, "/api/v1/request-types") || atOrBelow(path, "/api/v1/configuration-authoring")
        || atOrBelow(path, "/api/v1/workflow-catalog"))
      return Set.of("admin-case-configuration");
    if ("GET".equals(method) && path.equals("/api/v1/business-calendars"))
      return Set.of("admin-business-calendars", "admin-workflows");
    if (atOrBelow(path, "/api/v1/business-calendars")) return Set.of("admin-business-calendars");
    return Set.of("cases");
  }

  private static boolean atOrBelow(String path, String prefix) {
    return path.equals(prefix) || path.startsWith(prefix + "/");
  }

  void forward(HttpRequest request, HttpServletResponse response, boolean publicAsset)
      throws Exception {
    HttpResponse<InputStream> result =
        client.send(request, HttpResponse.BodyHandlers.ofInputStream());
    response.setStatus(result.statusCode());
    result
        .headers()
        .map()
        .forEach(
            (key, values) -> {
              if (!List.of("connection", "transfer-encoding", "set-cookie", "content-length")
                  .contains(key.toLowerCase()))
                values.forEach(value -> response.addHeader(key, value));
            });
    try (InputStream stream = result.body()) {
      stream.transferTo(response.getOutputStream());
    }
  }

  /** Workflow/case-only streaming. Never refreshes session activity or trusts a caller's roles. */
  void forwardLive(HttpRequest request,HttpServletResponse response,User user,String sessionId)throws Exception{
    var result=client.send(request,HttpResponse.BodyHandlers.ofInputStream());
    response.setStatus(result.statusCode());
    response.setHeader("Cache-Control","no-store, no-transform");
    response.setHeader("X-Accel-Buffering","no");
    response.setContentType(result.headers().firstValue("Content-Type").orElse("application/json"));
    try(var body=result.body()){
      byte[] buffer=new byte[2048];int length;
      while((length=body.read(buffer))!=-1){
        if(!user.provider().equals("bypass")&&!sessions.valid(sessions.read(sessionId),user))return;
        Object expiry=user.claims().get("exp");
        if(expiry instanceof java.time.Instant instant&&!instant.isAfter(java.time.Instant.now()))return;
        if(expiry instanceof Number n&&n.longValue()*1000<=System.currentTimeMillis())return;
        response.getOutputStream().write(buffer,0,length);response.getOutputStream().flush();
      }
    }
  }

  @RequestMapping("/ui/cases/**")
  public void cases(HttpServletRequest request, HttpServletResponse response) throws Exception {
    String suffix = request.getRequestURI().substring("/ui/cases".length());
    HttpRequest.Builder upstream =
        HttpRequest.newBuilder(
                URI.create(
                    env.get("UI_CASES_BASE_URL", "http://localhost:5189")
                        + suffix
                        + (request.getQueryString() == null ? "" : "?" + request.getQueryString())))
            .timeout(Duration.ofSeconds(30));
    if (request.getHeader("If-None-Match") != null)
      upstream.header("If-None-Match", request.getHeader("If-None-Match"));
    forward(
        upstream.method(request.getMethod(), HttpRequest.BodyPublishers.noBody()).build(),
        response,
        true);
  }

  @GetMapping("/ui/delegation/**")
  public void delegationAssets(HttpServletRequest request, HttpServletResponse response) throws Exception {
    String suffix = request.getRequestURI().substring("/ui/delegation".length());
    if (!suffix.matches("/(manifest\\.json|mount\\.[A-Za-z0-9_-]+\\.js|styles\\.[A-Za-z0-9_-]+\\.css)"))
      throw new ApiException(404, "Delegation asset not found");
    HttpRequest.Builder upstream = HttpRequest.newBuilder(URI.create(
        env.get("UI_DELEGATION_BASE_URL", "http://mfe-delegation:8080") + suffix)).timeout(Duration.ofSeconds(15));
    if (request.getHeader("If-None-Match") != null) upstream.header("If-None-Match", request.getHeader("If-None-Match"));
    forward(upstream.GET().build(), response, true);
  }

  @GetMapping("/ui/admin/**")
  public void adminAssets(HttpServletRequest request, HttpServletResponse response) throws Exception {
    String suffix = request.getRequestURI().substring("/ui/admin".length());
    if (!suffix.matches("/(manifest\\.json|mount\\.[A-Za-z0-9_-]+\\.js)"))
      throw new ApiException(404, "Access Rights asset not found");
    HttpRequest.Builder upstream = HttpRequest.newBuilder(URI.create(
        env.get("UI_ADMIN_BASE_URL", "http://mfe-admin:80") + suffix)).timeout(Duration.ofSeconds(15));
    if (request.getHeader("If-None-Match") != null) upstream.header("If-None-Match", request.getHeader("If-None-Match"));
    forward(upstream.GET().build(), response, true);
  }

  @GetMapping("/ui/cdb/**")
  public void cdbAssets(HttpServletRequest request, HttpServletResponse response) throws Exception {
    String suffix = request.getRequestURI().substring("/ui/cdb".length());
    if (!suffix.matches("/(manifest\\.json|mount\\.[A-Za-z0-9_-]+\\.js)"))
      throw new ApiException(404, "CDB asset not found");
    HttpRequest.Builder upstream = HttpRequest.newBuilder(URI.create(
        env.get("UI_CDB_BASE_URL", "http://mfe-cdb:80") + suffix)).timeout(Duration.ofSeconds(15));
    if (request.getHeader("If-None-Match") != null) upstream.header("If-None-Match", request.getHeader("If-None-Match"));
    forward(upstream.GET().build(), response, true);
  }

  public List<Map<String, Object>> describe() {
    return routes.stream()
        .map(
            r ->
                Json.map(
                    "serviceKey",
                    r.get("serviceKey"),
                    "pathPrefix",
                    r.get("pathPrefix"),
                    "requiresAuth",
                    r.get("requiresAuth"),
                    "roles",
                    r.get("roles"),
                    "methods",
                    r.get("methods"),
                    "m2m",
                    Boolean.TRUE.equals(r.get("m2m")),
                    "circuit",
                    breakers.containsKey(Json.text(r.get("serviceKey")))
                        ? breakers.get(Json.text(r.get("serviceKey"))).state
                        : "CLOSED"))
        .toList();
  }

  @GetMapping("/api/gateway/routes")
  public Object describe(HttpServletRequest request) {
    if (!User.from(request).has("superadmin")) throw new ApiException(403, "Insufficient role");
    return Json.map("routes", describe(), "skipped", List.of(), "warnings", List.of());
  }

  @PostMapping("/api/gateway/reload")
  public Object reload(HttpServletRequest request) {
    if (!User.from(request).has("superadmin")) throw new ApiException(403, "Insufficient role");
    reload();
    return Json.map("reloaded", true, "routes", describe());
  }

  @GetMapping("/health")
  public Object health() {
    return Json.map(
        "status",
        "ok",
        "uptimeSeconds",
        java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
  }

  @GetMapping("/ready")
  public org.springframework.http.ResponseEntity<?> ready() {
    Map<String, Object> statuses = new LinkedHashMap<>();
    for (Map<String, Object> r : routes) {
      try {
        HttpResponse<Void> result =
            client.send(
                HttpRequest.newBuilder(
                        URI.create(
                            Json.text(r.get("target"))
                                + Json.text(r.getOrDefault("healthPath", "/health"))))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.discarding());
        statuses.put(Json.text(r.get("serviceKey")), result.statusCode() < 500 ? "up" : "down");
      } catch (Exception e) {
        statuses.put(Json.text(r.get("serviceKey")), "down");
      }
    }
    boolean ready = statuses.values().stream().allMatch("up"::equals);
    return org.springframework.http.ResponseEntity.status(ready ? 200 : 503)
        .body(Json.map("status", ready ? "ready" : "degraded", "upstreams", statuses));
  }
}
