package com.workbench.servicebridge;

import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URLEncoder;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Microsoft Graph change-notification and lifecycle webhooks for pif-service's mailbox intake. Graph cannot
 * sign in, so ApiSecurity lets exactly these two POST paths through unauthenticated; pif-service validates Graph's
 * clientState. Only the body, Content-Type and validationToken are forwarded, over the legacy PIF private channel
 * (PIF_SERVICE_KEY_FILE, as FeatureProxyController's PIF adapter, with no user identity). Bodies and tokens are never
 * logged.
 */
@RestController
public class PifMailboxWebhookController {
  public static final String NOTIFICATIONS = "/api/pif-mailbox/notifications";
  public static final String LIFECYCLE = "/api/pif-mailbox/lifecycle";
  static final int MAX_BODY = 256 * 1024;
  static final int MAX_QUERY = 2048;
  static final int MAX_REPLY = 64 * 1024;
  /** Graph drops the validation handshake after 10 seconds. */
  static final Duration TIMEOUT = Duration.ofSeconds(8);

  final Env env;
  final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
      .followRedirects(HttpClient.Redirect.NEVER).build();

  public PifMailboxWebhookController(Env env) {
    this.env = env;
  }

  @PostMapping(NOTIFICATIONS)
  public void notifications(HttpServletRequest request, HttpServletResponse response) throws Exception {
    forward("/api/v1/mailbox/notifications", request, response);
  }

  @PostMapping(LIFECYCLE)
  public void lifecycle(HttpServletRequest request, HttpServletResponse response) throws Exception {
    forward("/api/v1/mailbox/lifecycle", request, response);
  }

  void forward(String target, HttpServletRequest request, HttpServletResponse response) throws Exception {
    String query = request.getQueryString();
    if (query != null && query.length() > MAX_QUERY) throw new ApiException(414, "Query too long");
    String token = GraphValidationQuery.token(query);
    String contentType = request.getContentType();
    if (contentType != null && (contentType.length() > 200 || !contentType.matches("[\\x20-\\x7e]*")))
      throw ApiException.bad("Invalid Content-Type");
    if (request.getContentLengthLong() > MAX_BODY) throw new ApiException(413, "Notification too large");
    byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
    if (body.length > MAX_BODY) throw new ApiException(413, "Notification too large");

    String base = env.get("PIF_SERVICE_URL");
    if (base.isBlank()) throw new ApiException(503, "Feature service is not configured");
    String url = base.replaceAll("/+$", "") + target
        + (token == null ? "" : "?validationToken=" + URLEncoder.encode(token, StandardCharsets.UTF_8));
    var outbound = pifRequest(url).timeout(TIMEOUT);
    if (contentType != null && !contentType.isBlank()) outbound.header("Content-Type", contentType);
    HttpResponse<java.io.InputStream> result;
    try {
      result = client.send(outbound.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
          HttpResponse.BodyHandlers.ofInputStream());
    } catch (HttpTimeoutException timeout) {
      throw new ApiException(504, "Feature service timed out");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new ApiException(503, "Feature service unavailable");
    } catch (Exception unavailable) {
      throw new ApiException(503, "Feature service unavailable");
    }
    byte[] reply;
    try (var stream = result.body()) {
      reply = stream.readNBytes(MAX_REPLY + 1);
    } catch (Exception unavailable) {
      throw new ApiException(502, "Feature service reply was interrupted");
    }
    if (reply.length > MAX_REPLY) throw new ApiException(502, "Feature service reply too large");
    response.setStatus(result.statusCode());
    result.headers().firstValue("Content-Type").ifPresent(response::setContentType);
    response.setContentLength(reply.length);
    response.getOutputStream().write(reply);
  }

  /** The key PIF accepts on its gateway-only routes; no identity, because Graph is not a user. */
  private HttpRequest.Builder pifRequest(String url) {
    try {
      URI uri = URI.create(url);
      if (!java.util.List.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
          || uri.getUserInfo() != null || uri.getFragment() != null) throw new IllegalArgumentException();
      String key = Files.readString(Path.of(env.get("PIF_SERVICE_KEY_FILE"))).trim();
      if (!key.matches("[A-Za-z0-9_-]{43,200}")) throw new IllegalArgumentException();
      return HttpRequest.newBuilder(uri).header(ServiceChannel.KEY, key);
    } catch (Exception unavailable) {
      throw new ApiException(503, "PIF private channel is not configured");
    }
  }
}
