package com.uobkh.pif.portal;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Reads only the private-channel identity already verified by GatewayAuthentication. */
@Component
public class PortalAuthentication {
    public record Actor(UUID tenant, UUID object, String name) {
        public String auditId() { return tenant + ":" + object; }
        @Override public String toString() { return "[portal identity]"; }
    }
    private final PortalSettings settings;
    public PortalAuthentication(PortalSettings settings) { this.settings=settings; }
    public Actor identity(String portal, HttpServletRequest request, HttpServletResponse response) {
        if (!settings.enabled()) throw failure(404,"PORTAL_NOT_ENABLED");
        PortalSettings.App app;
        try { app=settings.app(portal); } catch (IllegalArgumentException e) { throw failure(404,"PORTAL_NOT_FOUND"); }
        try {
            if (!(request.getAttribute(GatewayAuthentication.VERIFIED_IDENTITY) instanceof JsonNode identity)
                    || !"entra".equals(identity.path("provider").asString())
                    || !("pif-"+portal).equals(identity.path("application").asString())) throw new IllegalArgumentException();
            UUID tenant=UUID.fromString(identity.path("claims").path("tid").asString());
            UUID object=UUID.fromString(identity.path("oid").asString());
            if (!tenant.toString().equalsIgnoreCase(app.tenant())) throw new IllegalArgumentException();
            String name=identity.path("name").asString("");
            if (name.length()>200 || name.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
            return new Actor(tenant,object,name.isBlank()?"Signed-in user":name);
        } catch (Exception invalid) { throw failure(401,"INVALID_IDENTITY"); }
    }
    static ApiException failure(int status,String code) {
        return new ApiException(HttpStatus.valueOf(status),code,code.replace('_',' ').toLowerCase(Locale.ROOT));
    }
}
