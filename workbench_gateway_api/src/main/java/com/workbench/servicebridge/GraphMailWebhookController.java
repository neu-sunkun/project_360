package com.workbench.servicebridge;

import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GraphMailWebhookController {
  public static final String PATH = "/api/webhooks/graph/mail";
  private static final int MAX_QUERY = 2048;
  private static final String INTAKE_PATH = "/internal/webhooks/graph/mail";
  private final Env env;
  private final HttpClient client = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();

  public GraphMailWebhookController(Env env) {
    this.env = env;
  }

  @PostMapping(PATH)
  public ResponseEntity<byte[]> validate(HttpServletRequest incoming) {
    String query = incoming.getQueryString();
    if (query != null && query.length() > MAX_QUERY) throw new ApiException(414, "Query too long");
    String token = GraphValidationQuery.token(query);
    // Until notifications can be durably processed, tell Graph delivery is unavailable.
    if (token == null) throw new ApiException(503, "Mailbox notification intake is not enabled");
    if (token.isBlank() || token.codePoints().anyMatch(Character::isISOControl))
      throw ApiException.bad("Invalid validation token");

    HttpResponse<byte[]> reply;
    try {
      reply = client.send(intakeRequest(token), HttpResponse.BodyHandlers.ofByteArray());
    } catch (HttpTimeoutException timeout) {
      throw new ApiException(504, "Mailbox intake validation timed out");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new ApiException(503, "Mailbox intake is unavailable");
    } catch (IOException unavailable) {
      throw new ApiException(503, "Mailbox intake is unavailable");
    }
    byte[] expected = token.getBytes(StandardCharsets.UTF_8);
    if (reply.statusCode() != 200 || !Arrays.equals(reply.body(), expected))
      throw new ApiException(502, "Mailbox intake validation failed");
    return ResponseEntity.ok().contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
        .body(expected);
  }

  private HttpRequest intakeRequest(String token) {
    try {
      URI base = URI.create(env.get("GRAPH_MAIL_INTAKE_URL"));
      if (base.getHost() == null || base.getUserInfo() != null || base.getQuery() != null
          || base.getFragment() != null || !(base.getPath().isEmpty() || base.getPath().equals("/"))
          || !("https".equals(base.getScheme()) || "http".equals(base.getScheme())))
        throw new IllegalArgumentException();
      String key = Files.readString(Path.of(env.get("GRAPH_MAIL_INTAKE_KEY_FILE"))).trim();
      if (!key.matches("[A-Za-z0-9_-]{43,200}")) throw new IllegalArgumentException();
      URI target = base.resolve(INTAKE_PATH + "?validationToken="
          + URLEncoder.encode(token, StandardCharsets.UTF_8));
      return HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(8))
          .header(ServiceChannel.KEY, key)
          .POST(HttpRequest.BodyPublishers.noBody()).build();
    } catch (IOException | IllegalArgumentException unavailable) {
      throw new ApiException(503, "Mailbox intake is not configured");
    }
  }
}
