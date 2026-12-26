package com.workbench.entra;

import jakarta.servlet.http.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.*;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
public class IdentityController {
  private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(IdentityController.class);
  private final Settings settings;private final OAuth2AuthorizedClientManager clients;
  private final org.springframework.data.redis.core.StringRedisTemplate redis;
  private final org.springframework.jdbc.core.JdbcTemplate db;
  public IdentityController(Settings settings,OAuth2AuthorizedClientManager clients,org.springframework.data.redis.core.StringRedisTemplate redis,org.springframework.jdbc.core.JdbcTemplate db){this.settings=settings;this.clients=clients;this.redis=redis;this.db=db;}
  @GetMapping("/health") public Object health(){return Map.of("status","ok");}
  @GetMapping("/ready") public Object ready(){
    try {
      redis.hasKey("entra:readiness");
      if(settings.flag("ENTRA_SYNC_ENABLED"))db.queryForList("SELECT users_delta_link,groups_delta_link,sync_requested_version FROM rbac.sync_state LIMIT 0");
      return Map.of("status","ready");
    }catch(Exception failure){throw new Settings.Failure(503,"ENTRA_STORAGE_UNAVAILABLE");}
  }
  /** Private backchannel only. The Workbench verifies this original Entra access token independently. */
  @GetMapping("/internal/session/{appId}")
  public Object session(@PathVariable String appId,Authentication authentication,HttpServletRequest request,HttpServletResponse response) {
    var app=settings.app(appId);var session=request.getSession(false);
    if(!(authentication instanceof OAuth2AuthenticationToken auth) || !appId.equals(auth.getAuthorizedClientRegistrationId())
        || session==null || !appId.equals(session.getAttribute("application")))throw new Settings.Failure(401,"SIGN_IN_REQUIRED");
    var started=(Number)session.getAttribute("started");
    if(started==null || System.currentTimeMillis()-started.longValue()>=app.absoluteHours()*3_600_000L) {
      session.invalidate();throw new Settings.Failure(401,"SESSION_EXPIRED");
    }
    OAuth2AuthorizedClient client;
    try {
      client=clients.authorize(OAuth2AuthorizeRequest.withClientRegistrationId(appId).principal(auth)
        .attributes(attrs->{attrs.put(HttpServletRequest.class.getName(),request);attrs.put(HttpServletResponse.class.getName(),response);}).build());
    } catch(Exception failure){
      var refused=renewalFailure(appId,failure);
      // A session whose tokens Entra refused cannot recover: end it, so the Workbench offers sign-in, not Retry.
      if(refused.status==401)session.invalidate();
      throw refused;
    }
    if(client==null || client.getAccessToken()==null || client.getAccessToken().getExpiresAt()==null
        || !client.getAccessToken().getExpiresAt().isAfter(Instant.now()))throw new Settings.Failure(401,"SIGN_IN_REQUIRED");
    response.setHeader("Cache-Control","no-store");
    return Map.of("accessToken",client.getAccessToken().getTokenValue(),"bindingId",session.getAttribute("binding"),
      "csrf",session.getAttribute("csrf"),"application",appId,"absoluteExpiresAt",started.longValue()+app.absoluteHours()*3_600_000L);
  }
  /**
   * A failed token renewal, as the gateway sees it. Entra refusing the refresh (any OAuth error but Spring's
   * invalid_token_response, which is a transport failure or an unreadable reply) means signing in again: 401. Anything
   * else is temporary: 503. Both are logged with the error code and Entra's description (an AADSTS code with trace
   * ids, never a token), so the cause can be found.
   */
  static Settings.Failure renewalFailure(String appId,Exception failure) {
    if(failure instanceof org.springframework.security.oauth2.core.OAuth2AuthorizationException oauth) {
      String code=oauth.getError().getErrorCode();
      LOG.warn("Token renewal for {} failed: error={} description={}",appId,code,loggable(oauth.getError().getDescription()));
      return "invalid_token_response".equals(code)?new Settings.Failure(503,"TOKEN_RENEWAL_UNAVAILABLE")
        :new Settings.Failure(401,"SIGN_IN_REQUIRED");
    }
    LOG.warn("Token renewal for {} failed: {}: {}",appId,failure.getClass().getName(),loggable(failure.getMessage()));
    return new Settings.Failure(503,"TOKEN_RENEWAL_UNAVAILABLE");
  }
  // One line, bounded: descriptions come from Entra and messages from libraries.
  static String loggable(String text) {
    if(text==null)return "-";
    String line=text.replaceAll("[\\r\\n\\t]+"," ");
    return line.length()>500?line.substring(0,500)+"…":line;
  }
  @PostMapping("/internal/logout/{appId}")
  public Object logout(@PathVariable String appId,HttpServletRequest request) {
    var app=settings.app(appId);var session=request.getSession(false);if(session!=null)session.invalidate();
    return Map.of("endSessionEndpoint","https://login.microsoftonline.com/"+app.tenantId()+"/oauth2/v2.0/logout?post_logout_redirect_uri="
      +URLEncoder.encode(app.publicBaseUrl(),StandardCharsets.UTF_8));
  }
  @ExceptionHandler(Settings.Failure.class) public ResponseEntity<?> failure(Settings.Failure failure){return ResponseEntity.status(failure.status).body(Map.of("error",failure.code));}
}
