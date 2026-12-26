package com.workbench.portal;

import com.workbench.shared.ApiException;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.oauth2.jwt.*;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PortalAuthenticationTest {
    static final String TENANT="11111111-1111-4111-8111-111111111111";
    static final String OBJECT="22222222-2222-4222-8222-222222222222";
    static PortalSettings settings() { return new PortalSettings(true,"https://identity.example.com",false,List.of(
            new PortalSettings.App("tr","pif-tr","http://localhost:5193",TENANT,"synthetic-audience","key-file",List.of("2.0"),""),
            new PortalSettings.App("eam","pif-eam","http://localhost:5192",TENANT,"synthetic-audience","key-file",List.of("2.0"),""))); }
    @Test void refusesUnsafeReturnTargets() {
        for(String target:List.of("//evil.example","https://evil.example","/\\evil.example","/\nLocation: bad"))
            assertThat(PortalAuthentication.safeReturn(target)).isEqualTo("/");
        assertThat(PortalAuthentication.safeReturn("/#/review/123")).isEqualTo("/#/review/123");
    }
    @Test void failsClosedWhenDisabledAndSeparatesCookieNames() {
        var auth=new PortalAuthentication(new PortalSettings(false,"",false,List.of()),JsonMapper.builder().build());
        assertThatThrownBy(()->auth.registration("tr")).isInstanceOf(ApiException.class);
        assertThat(settings().app("tr").cookie()).isNotEqualTo(settings().app("eam").cookie());
    }
    @Test void anonymousIdentityDoesNotReadThePrivateCredential(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) {
        var original=settings();
        var settings=new PortalSettings(true,original.entraUrl(),false,original.apps().stream().map(a->
                new PortalSettings.App(a.portal(),a.application(),a.origin(),a.tenant(),a.audience(),
                        temp.resolve("not-provisioned.key").toString(),a.tokenVersions(),a.v1Audience())).toList());
        var auth=spy(new PortalAuthentication(settings,JsonMapper.builder().build()));
        for(String portal:List.of("tr","eam")) {
            for(var cookies:List.of(new jakarta.servlet.http.Cookie[0],
                    new jakarta.servlet.http.Cookie[]{new jakarta.servlet.http.Cookie("ENTRA_WORKBENCH","s".repeat(32))},
                    new jakarta.servlet.http.Cookie[]{new jakarta.servlet.http.Cookie(settings.app(portal.equals("tr")?"eam":"tr").cookie(),"s".repeat(32))},
                    new jakarta.servlet.http.Cookie[]{new jakarta.servlet.http.Cookie(settings.app(portal).cookie()+"_OTHER","s".repeat(32))},
                    new jakarta.servlet.http.Cookie[]{new jakarta.servlet.http.Cookie(settings.app(portal).cookie(),"short")})) {
                var request=new MockHttpServletRequest("GET","/api/portal/"+portal+"/session");request.setCookies(cookies);
                assertThatThrownBy(()->auth.identity(portal,request,new MockHttpServletResponse())).isInstanceOf(ApiException.class)
                        .satisfies(e->{assertThat(((ApiException)e).status).isEqualTo(401);assertThat(((ApiException)e).code).isEqualTo("SIGN_IN_REQUIRED");});
            }
        }
        verify(auth,never()).exchange(anyString(),anyString(),anyString(),any(),any());
    }
    @Test void independentlyDecodesTokenAndRejectsCrossOriginWrites() {
        var auth=spy(new PortalAuthentication(settings(),JsonMapper.builder().build()));
        var request=new MockHttpServletRequest("POST","/api/portal/tr/orders/anything");
        request.setCookies(new jakarta.servlet.http.Cookie("ENTRA_PIF_TR","s".repeat(32)));
        var response=new MockHttpServletResponse();
        String csrf="a".repeat(40);
        doReturn(new PortalAuthentication.Reply(200,Map.of(),"{\"application\":\"pif-tr\",\"bindingId\":\"33333333-3333-4333-8333-333333333333\",\"csrf\":\""+csrf+"\",\"accessToken\":\"synthetic\"}"))
                .when(auth).exchange(eq("tr"),eq("GET"),anyString(),same(request),same(response));
        JwtDecoder decoder=mock(JwtDecoder.class);doReturn(decoder).when(auth).decoder(any());
        when(decoder.decode("synthetic")).thenReturn(Jwt.withTokenValue("synthetic").header("alg","RS256")
                .claim("tid",TENANT).claim("oid",OBJECT).expiresAt(Instant.now().plusSeconds(60)).build());
        request.addHeader("Origin","http://localhost:5192");request.addHeader("X-CSRF-Token",csrf);
        assertThatThrownBy(()->auth.identity("tr",request,response)).isInstanceOf(ApiException.class)
                .satisfies(e->assertThat(((ApiException)e).status).isEqualTo(403));
        request.removeHeader("Origin");request.addHeader("Origin","http://localhost:5193");
        assertThat(auth.identity("tr",request,response).object().toString()).isEqualTo(OBJECT);
        verify(decoder,times(2)).decode("synthetic");
        when(decoder.decode("synthetic")).thenThrow(new JwtException("signature rejected"));
        assertThatThrownBy(()->auth.identity("tr",request,response)).isInstanceOf(ApiException.class)
                .satisfies(e->assertThat(((ApiException)e).status).isEqualTo(401));
    }
}
