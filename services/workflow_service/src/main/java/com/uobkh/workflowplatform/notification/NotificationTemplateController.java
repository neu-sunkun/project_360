package com.uobkh.workflowplatform.notification;

import com.uobkh.workflowplatform.authoring.LegacyDraftAdapter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notification-templates")
public class NotificationTemplateController {
    private final NotificationTemplateClient client;
    private final LegacyDraftAdapter personal;

    public NotificationTemplateController(NotificationTemplateClient client, LegacyDraftAdapter personal) {
        this.client = client;
        this.personal = personal;
    }

    @GetMapping
    public List<NotificationTemplateClient.TemplateSummary> list() {
        personal.reader();
        return client.list();
    }

    @GetMapping("/versions")
    public List<NotificationTemplateClient.TemplateVersion> versions() {
        personal.reader();
        return client.allVersions();
    }
}
