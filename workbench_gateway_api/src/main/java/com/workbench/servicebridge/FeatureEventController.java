package com.workbench.servicebridge;

import com.workbench.notification.*;
import com.workbench.shared.Json;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** Adapts the private service channel to existing, unchanged notification implementations. */
@RestController
@RequestMapping("/internal/features")
public class FeatureEventController {
  final ServiceChannel channel;final Notifications notifications;
  public FeatureEventController(ServiceChannel channel,Notifications notifications) {
    this.channel=channel;this.notifications=notifications;
  }
  @PostMapping("/export-notification") public Object exported(@RequestBody Map<String,Object> job,HttpServletRequest request) {
    channel.verify(request);var message=ClientNotificationMessages.export(job);
    if("cdb-history".equals(job.get("report_key")))notifications.publish(message);
    else notifications.receiveClient(message);
    return Json.map("value",true);
  }
  @PostMapping("/pdpa-notification") public Object pdpa(@RequestBody Map<String,Object> event,HttpServletRequest request) {
    channel.verify(request);
    if (!"inhouse-systems".equals(event.get("source")) || !java.util.Set.of(
        "pdpa-consent-created","pdpa-consent-updated","pdpa-consent-deleted")
        .contains(Json.text(event.get("eventType"))))
      throw com.workbench.shared.ApiException.bad("Unsupported PDPA notification event");
    notifications.receiveClient(event);return Json.map("value",true);
  }
}
