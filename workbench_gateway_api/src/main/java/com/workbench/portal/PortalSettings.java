package com.workbench.portal;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@org.springframework.stereotype.Component
public record PortalSettings(boolean enabled,
        String entraUrl, boolean allowPrivateHttp,
        List<App> apps) {
    @org.springframework.beans.factory.annotation.Autowired
    public PortalSettings(com.workbench.shared.Env env) {
        this(env.flag("PIF_PORTAL_ENABLED"), env.get("ENTRA_SERVICE_URL"), env.flag("ENTRA_SERVICE_ALLOW_HTTP"),
                List.of(registration(env,"tr",5193),registration(env,"eam",5192)));
    }
    private static App registration(com.workbench.shared.Env env,String portal,int port) {
        String prefix="PIF_"+portal.toUpperCase(java.util.Locale.ROOT)+"_";
        return new App(portal,"pif-"+portal,env.get(prefix+"ORIGIN","http://localhost:"+port),
                env.get(prefix+"TENANT_ID"),env.get(prefix+"API_AUDIENCE"),env.get("ENTRA_SERVICE_KEY_FILE"),
                env.list(prefix+"API_TOKEN_VERSIONS","2.0"),env.get(prefix+"API_V1_AUDIENCE"));
    }
    public record App(String portal, String application, String origin, String tenant, String audience, String keyFile,
                      List<String> tokenVersions, String v1Audience) {
        public String cookie() { return "ENTRA_" + application.toUpperCase(java.util.Locale.ROOT).replace('-', '_'); }
    }
    public PortalSettings {
        if (enabled) {
            URI service = URI.create(entraUrl);
            if (service.getHost() == null || service.getUserInfo() != null || service.getQuery() != null
                    || service.getFragment() != null || !(service.getPath().isEmpty())
                    || !("https".equals(service.getScheme()) || allowPrivateHttp && "http".equals(service.getScheme())))
                throw new IllegalArgumentException("A protected Entra endpoint is required");
            if (apps.size() != 2 || apps.stream().map(App::portal).distinct().count() != 2
                    || apps.stream().map(App::application).distinct().count() != 2
                    || apps.stream().map(App::origin).distinct().count() != 2)
                throw new IllegalArgumentException("Distinct TR and EAM applications/origins are required");
            for (App app : apps) {
                URI origin = URI.create(app.origin());
                UUID.fromString(app.tenant());
                if (!List.of("tr", "eam").contains(app.portal()) || !app.application().equals("pif-"+app.portal())
                        || origin.getHost() == null || !origin.getPath().isEmpty() || origin.getUserInfo() != null
                        || origin.getQuery() != null || origin.getFragment() != null
                        || !("https".equals(origin.getScheme()) || "http".equals(origin.getScheme())
                        && List.of("localhost", "127.0.0.1").contains(origin.getHost()))
                        || app.audience() == null || app.audience().isBlank() || app.keyFile() == null || app.keyFile().isBlank()
                        || app.tokenVersions()==null || app.tokenVersions().isEmpty() || app.tokenVersions().size()>2
                        || app.tokenVersions().stream().anyMatch(v->!List.of("1.0","2.0").contains(v))
                        || app.tokenVersions().stream().distinct().count()!=app.tokenVersions().size()
                        || app.tokenVersions().contains("1.0") && (app.v1Audience()==null || app.v1Audience().isBlank()))
                    throw new IllegalArgumentException("Invalid portal registration");
            }
        }
    }
    public App app(String portal) {
        return apps.stream().filter(a -> a.portal().equals(portal)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown portal"));
    }
}
