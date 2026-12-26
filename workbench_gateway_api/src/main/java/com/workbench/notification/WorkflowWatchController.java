package com.workbench.notification;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.*;

@RestController
@RequestMapping("/api/notifications")
public class WorkflowWatchController {
  private static final int MAX_SUBMISSION_BODY = 64 * 1024;
  final WorkflowWatches watches;
  final NotificationController security;
  public WorkflowWatchController(WorkflowWatches watches,NotificationController security) {this.watches=watches;this.security=security;}
  @GetMapping("/workflow-watches/{id}")
  public Object get(@PathVariable UUID id,HttpServletRequest request) { return watches.get(User.from(request),id); }
  @PutMapping("/workflow-watches/{id}")
  public Object put(@PathVariable UUID id,@RequestBody Map<String,Object> body,HttpServletRequest request) {
    if(!(body.get("watching") instanceof Boolean watching)) throw ApiException.bad("watching must be true or false");
    return watches.set(User.from(request),id,watching);
  }
  @PostMapping("/internal/workflows")
  public Object receive(@RequestBody Map<String,Object> body,HttpServletRequest request) {
    security.requireInternalKey(request);
    return Json.map("createdCount",watches.receive(body));
  }
  @PostMapping("/internal/workflow-submissions")
  public Object receiveSubmission(HttpServletRequest request) {
    security.requireInternalKey(request);
    if (request.getContentLengthLong() > MAX_SUBMISSION_BODY)
      throw new ApiException(413, "Workflow submission too large");
    Object body;
    try {
      byte[] bytes = request.getInputStream().readNBytes(MAX_SUBMISSION_BODY + 1);
      if (bytes.length > MAX_SUBMISSION_BODY) throw new ApiException(413, "Workflow submission too large");
      body = Json.MAPPER.readerFor(Object.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .readValue(bytes);
    } catch (IOException invalid) {
      throw ApiException.bad("Invalid workflow submission body");
    }
    if (!(body instanceof Map<?, ?>)) throw ApiException.bad("Invalid workflow submission body");
    return Json.map("createdCount", watches.receiveSubmission(Json.object(body)));
  }
}
