package com.uobkh.pif.portal;

import java.util.List;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Business identity boundary only; Gateway owns browser authentication and application registrations. */
@ConfigurationProperties("pif.portal")
public record PortalSettings(@DefaultValue("false") boolean enabled, @DefaultValue List<App> apps) {
    public record App(String portal, String tenant) { }
    public PortalSettings {
        if (enabled) {
            if (apps.size()!=2 || apps.stream().map(App::portal).distinct().count()!=2)
                throw new IllegalArgumentException("TR and EAM tenant registrations are required");
            for (var app:apps) {
                UUID.fromString(app.tenant());
                if (!List.of("tr","eam").contains(app.portal())) throw new IllegalArgumentException("Unknown portal");
            }
        }
    }
    public App app(String portal) {
        return apps.stream().filter(a->a.portal().equals(portal)).findFirst()
                .orElseThrow(()->new IllegalArgumentException("Unknown portal"));
    }
}
