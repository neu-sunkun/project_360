package com.workbench.notification;

import com.workbench.shared.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** Only server-verified identities and authorization decisions are sent to the private inbox API. */
@Component
@ConditionalOnExpression("!'${INBOX_SERVICE_URL:}'.isEmpty()")
public class InboxServiceClient {
  final URI base;
  final String key;
  final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
  public InboxServiceClient(Env env) throws Exception {
    base = URI.create(env.get("INBOX_SERVICE_URL").replaceAll("/+$", "") + "/api/v1/inbox/");
    if (!List.of("http", "https").contains(base.getScheme()) || base.getHost() == null
        || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null)
      throw new IllegalStateException("Invalid inbox service URL");
    key = Files.readString(Path.of(env.get("INBOX_SERVICE_KEY_FILE"))).trim();
    if (!key.matches("[A-Za-z0-9_-]{32,200}")) throw new IllegalStateException("Invalid inbox service key file");
  }
  HttpRequest.Builder request(String action) {
    if (!action.matches("[a-z-]+")) throw ApiException.bad("Invalid inbox operation");
    return HttpRequest.newBuilder(base.resolve(action)).header("X-Inbox-Key", key);
  }
  public Object call(String action, Object body) {
    try {
      var response = http.send(request(action).timeout(Duration.ofSeconds(5))
          .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Json.encode(body))).build(),
          HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() >= 400) {
        int status = response.statusCode();
        boolean preserveSubmissionStatus = "workflow-submission".equals(action) && status < 500;
        throw new ApiException(preserveSubmissionStatus || status == 400 || status == 403 || status == 404
                || status == 409 ? status : 503,
            status == 404 ? "Notification not found" : "Notification service could not complete this request");
      }
      return response.body().isBlank() ? null : Json.decode(response.body());
    } catch (ApiException failure) { throw failure; }
    catch (Exception unavailable) {
      if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new ApiException(503, "Notification service unavailable");
    }
  }
}
