package com.uobkh.caseapi.configuration;

import com.uobkh.caseapi.access.ServiceJwt;
import com.uobkh.caseapi.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Resolves only the caller's verified Entra identity, exact session and current domain permissions. */
@Component
public class ConfigurationAuthoringAccess {
    public static final String DOMAIN="CASE_CONFIGURATION";
    private static final String UUID_PATTERN="[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}";
    private static final Pattern ACTOR=Pattern.compile("entra-"+UUID_PATTERN+"-"+UUID_PATTERN);
    private final String gatewayUrl;
    private final ServiceJwt serviceJwt;
    private final RestClient client;

    @Autowired
    public ConfigurationAuthoringAccess(@Value("${workbench-rbac.base-url:}") String gatewayUrl,
            ServiceJwt serviceJwt) {
        this(gatewayUrl,serviceJwt,client(gatewayUrl));
    }
    ConfigurationAuthoringAccess(String url,ServiceJwt serviceJwt,RestClient client) {
        this.gatewayUrl=url;this.serviceJwt=serviceJwt;this.client=client;
    }
    private static RestClient client(String url) {
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
    public record Actor(String actor,boolean editor,boolean publisher) {
        public void requireAccess(){if(actor==null||actor.isBlank()||(!editor&&!publisher))throw denied();}
        public void requireEditor(){requireAccess();if(!editor)throw denied();}
        public void requirePublisher(){requireAccess();if(!publisher)throw denied();}
    }
    public record Permission(String domain,String actor,boolean editor,boolean publisher,String sessionId) { }
    public record Access(String domain,String actor,boolean editor,boolean publisher) { }
    public Access access(HttpServletRequest request) {
        var actor=current(request);return new Access(DOMAIN,actor.actor(),actor.editor(),actor.publisher());
    }
    public Actor current(HttpServletRequest request) {
        if(gatewayUrl.isBlank())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "AUTHORING_AUTH_NOT_CONFIGURED","Current Workbench authorization is required");
        String bearer=request.getHeader("Authorization"),session=request.getHeader("X-Session-Id");
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.length()<=7||bearer.length()>32768
                ||session==null||session.isBlank()||session.length()>128)throw denied();
        try {
            URI gateway=URI.create(gatewayUrl);
            if(!Set.of("http","https").contains(gateway.getScheme())||gateway.getHost()==null
                    ||gateway.getUserInfo()!=null||gateway.getQuery()!=null||gateway.getFragment()!=null
                    ||!Set.of("","/").contains(gateway.getPath()))throw unavailable();
            if(serviceJwt!=null&&serviceJwt.enabled())serviceJwt.validateGatewayTarget(gateway);
            var permission=client.post().uri(gateway.resolve("/api/rbac/authoring-access")).header("Authorization",bearer)
                    .header("X-Session-Id",session).body(Map.of("domain",DOMAIN)).retrieve().body(Permission.class);
            if(permission==null||!DOMAIN.equals(permission.domain())||!session.equals(permission.sessionId())
                    ||permission.actor()==null||!ACTOR.matcher(permission.actor()).matches())throw denied();
            var actor=new Actor(permission.actor(),permission.editor(),permission.publisher());actor.requireAccess();return actor;
        } catch(RestClientResponseException failure) {
            if(failure.getStatusCode().value()==401||failure.getStatusCode().value()==403)throw denied();
            throw unavailable();
        } catch(ApiException failure){throw failure;}
        catch(Exception failure){throw unavailable();}
    }
    static ApiException denied(){return new ApiException(HttpStatus.FORBIDDEN,"CONFIGURATION_AUTHORING_FORBIDDEN",
            "Current Case Configuration Editor or Publisher permission is required");}
    private static ApiException unavailable(){return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
            "AUTHORING_AUTH_UNAVAILABLE","Current Workbench authorization could not be verified");}
}
