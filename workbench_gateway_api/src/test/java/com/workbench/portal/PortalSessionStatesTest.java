package com.workbench.portal;

import com.workbench.shared.ApiErrors;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Synthetic private-channel replies; no live Microsoft sessions or credentials. */
class PortalSessionStatesTest {
    static final String AUTHORIZE="https://login.microsoftonline.com/synthetic/oauth2/v2.0/authorize?client_id=synthetic";
    PortalAuthentication auth;
    MockMvc mvc;
    @TempDir Path temp;

    @BeforeEach void setup() {
        configure(PortalAuthenticationTest.settings());
    }
    void configure(PortalSettings settings) {
        auth=spy(new PortalAuthentication(settings,JsonMapper.builder().build()));
        doReturn(new PortalAuthentication.Reply(401,Map.of(),"{}"))
                .when(auth).exchange(anyString(),eq("GET"),startsWith("/internal/session/"),any(),any());
        doReturn(new PortalAuthentication.Reply(200,Map.of(),"{}"))
                .when(auth).exchange(anyString(),eq("POST"),startsWith("/internal/logout/"),any(),any());
        authorize(AUTHORIZE);
        var service=mock(com.workbench.servicebridge.FeatureProxyController.class);
        mvc=MockMvcBuilders.standaloneSetup(new PortalController(auth,service),new com.workbench.security.EntraLoginController(mock(com.workbench.security.EntraServiceClient.class),auth))
                .setControllerAdvice(new ApiErrors()).build();
    }
    void authorize(String location) {
        doReturn(new PortalAuthentication.Reply(302,Map.of("location",List.of(location)),""))
                .when(auth).exchange(anyString(),eq("GET"),startsWith("/oauth2/authorization/"),any(),any());
    }
    Cookie marker(String portal,long end) { return new Cookie("ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT)+"_RECENT",Long.toString(end)); }
    Cookie sessionCookie(String portal) { return new Cookie("ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT),"s".repeat(32)); }
    void liveSession(String portal,long end) {
        String body=JsonMapper.builder().build().writeValueAsString(Map.of("application","pif-"+portal,
                "bindingId","33333333-3333-4333-8333-333333333333","csrf","x".repeat(40),
                "accessToken","synthetic","absoluteExpiresAt",end));
        doReturn(new PortalAuthentication.Reply(200,Map.of(),body))
                .when(auth).exchange(eq(portal),eq("GET"),startsWith("/internal/session/"),any(),any());
        doReturn((JwtDecoder)value->Jwt.withTokenValue("synthetic").header("alg","RS256")
                .claim("tid",PortalAuthenticationTest.TENANT).claim("oid",PortalAuthenticationTest.OBJECT)
                .expiresAt(Instant.now().plusSeconds(60)).build()).when(auth).decoder(any());
    }

    @ParameterizedTest @ValueSource(strings={"tr","eam"})
    void noMarkerRequiresInitialSignIn(String portal) throws Exception {
        mvc.perform(get("/api/portal/"+portal+"/session"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGN_IN_REQUIRED"));
        verify(auth,never()).exchange(anyString(),anyString(),anyString(),any(),any());
    }
    @ParameterizedTest @ValueSource(strings={"tr","eam"})
    void runningAbsoluteTimerAllowsSignInAgain(String portal) throws Exception {
        mvc.perform(get("/api/portal/"+portal+"/session").cookie(marker(portal,System.currentTimeMillis()+60_000)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGN_IN_AGAIN"));
        verify(auth,never()).exchange(anyString(),anyString(),anyString(),any(),any());
    }
    @ParameterizedTest @ValueSource(strings={"tr","eam"})
    void endedAbsoluteTimerRequiresPassword(String portal) throws Exception {
        mvc.perform(get("/api/portal/"+portal+"/session").cookie(marker(portal,System.currentTimeMillis()-60_000)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        verify(auth,never()).exchange(anyString(),anyString(),anyString(),any(),any());
    }
    @ParameterizedTest @ValueSource(strings={"", "-1", "+1", " 1", "1 ", "1.0", "1e13", "123abc", "9999999999999999999", "12345678901234567890"})
    void invalidMarkerIsAbsent(String value) throws Exception {
        mvc.perform(get("/api/portal/tr/session").cookie(new Cookie("ENTRA_PIF_TR_RECENT",value)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGN_IN_REQUIRED"));
    }
    @Test void anotherAppsMarkerIsAbsent() throws Exception {
        mvc.perform(get("/api/portal/tr/session").cookie(marker("eam",System.currentTimeMillis()-60_000)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGN_IN_REQUIRED"));
    }
    @ParameterizedTest @ValueSource(strings={"tr","eam"})
    void successfulSessionSetsOnlyAbsoluteTimeWithCookieProtections(String portal) throws Exception {
        long end=System.currentTimeMillis()+60_000;
        liveSession(portal,end);
        var response=mvc.perform(get("/api/portal/"+portal+"/session").cookie(sessionCookie(portal))).andExpect(status().isOk()).andReturn().getResponse();
        var cookie=response.getCookie("ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT)+"_RECENT");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isEqualTo(Long.toString(end));
        assertThat(cookie.getMaxAge()).isEqualTo(30*24*60*60);
        assertThat(cookie.getPath()).isEqualTo("/");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSecure()).isFalse();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(response.getContentAsString()).doesNotContain("accessToken","absoluteExpiresAt","synthetic");
    }
    @Test void httpsSessionMarkerIsSecure() throws Exception {
        var settings=PortalAuthenticationTest.settings();
        configure(new PortalSettings(true,settings.entraUrl(),false,settings.apps().stream().map(a->
                new PortalSettings.App(a.portal(),a.application(),"https://"+a.portal()+".example.com",a.tenant(),a.audience(),a.keyFile(),a.tokenVersions(),a.v1Audience())).toList()));
        liveSession("tr",System.currentTimeMillis()+60_000);
        var response=mvc.perform(get("/api/portal/tr/session").cookie(sessionCookie("tr"))).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getCookie("ENTRA_PIF_TR_RECENT").getSecure()).isTrue();
    }
    @ParameterizedTest @ValueSource(strings={"null","\"1234567890000\"","1.5","-1","999999999999999999999"})
    void invalidAbsoluteTimeFromIdentityServiceFailsWithoutMarker(String end) throws Exception {
        liveSession("tr",System.currentTimeMillis()+60_000);
        doReturn(new PortalAuthentication.Reply(200,Map.of(),"{\"application\":\"pif-tr\",\"bindingId\":\"33333333-3333-4333-8333-333333333333\","
                +"\"csrf\":\""+"x".repeat(40)+"\",\"accessToken\":\"synthetic\",\"absoluteExpiresAt\":"+end+"}"))
                .when(auth).exchange(eq("tr"),eq("GET"),startsWith("/internal/session/"),any(),any());
        var response=mvc.perform(get("/api/portal/tr/session").cookie(sessionCookie("tr"))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("INVALID_IDENTITY_RESPONSE")).andReturn().getResponse();
        assertThat(response.getCookie("ENTRA_PIF_TR_RECENT")).isNull();
    }
    @Test void expiredMarkerAddsLoginPrompt() throws Exception {
        mvc.perform(get("/api/portal/tr/auth/login").cookie(marker("tr",0)))
                .andExpect(status().isFound()).andExpect(header().string("Location",AUTHORIZE+"&prompt=login"));
    }
    @Test void onlyRunningMarkerAddsLoginPrompt() throws Exception {
        mvc.perform(get("/api/portal/tr/auth/login")).andExpect(status().isFound())
                .andExpect(header().string("Location",AUTHORIZE));
        mvc.perform(get("/api/portal/tr/auth/login").cookie(marker("tr",System.currentTimeMillis()+60_000)))
                .andExpect(status().isFound()).andExpect(header().string("Location",AUTHORIZE+"&prompt=login"));
    }
    @Test void browserSuppliedPromptDoesNotOverrideServerChoice() throws Exception {
        mvc.perform(get("/api/portal/tr/auth/login").param("prompt","login"))
                .andExpect(status().isFound()).andExpect(header().string("Location",AUTHORIZE));
        verify(auth).exchange(eq("tr"),eq("GET"),eq("/oauth2/authorization/pif-tr?returnTo=%2F"),any(),any());
    }
    @Test void promptIsAddedBeforeFragmentWhenAuthorizeUrlHasNoQuery() throws Exception {
        authorize("https://login.microsoftonline.com/synthetic/authorize#fragment");
        mvc.perform(get("/api/portal/tr/auth/login").cookie(marker("tr",0)))
                .andExpect(status().isFound()).andExpect(header().string("Location",
                        "https://login.microsoftonline.com/synthetic/authorize?prompt=login#fragment"));
    }
    @ParameterizedTest @ValueSource(strings={"prompt=consent", "prompt=", "%70rompt=select_account"})
    void normalLoginNeverDuplicatesAnExistingPrompt(String parameter) throws Exception {
        authorize(AUTHORIZE+"&"+parameter);
        mvc.perform(get("/api/portal/tr/auth/login").cookie(marker("tr",0)))
                .andExpect(status().isFound()).andExpect(header().string("Location",AUTHORIZE+"&"+parameter));
    }
    @Test void callbackDoesNotAddLoginPrompt() throws Exception {
        doReturn(new PortalAuthentication.Reply(302,Map.of("location",List.of("http://localhost:5193/")),""))
                .when(auth).exchange(eq("tr"),eq("GET"),startsWith("/login/oauth2/code/"),any(),any());
        mvc.perform(get("/api/auth/entra/callback/pif-tr").cookie(marker("tr",0)))
                .andExpect(status().isFound()).andExpect(header().string("Location","http://localhost:5193/"));
    }
    @Test void loginStillRejectsUntrustedLocation() throws Exception {
        authorize("https://untrusted.example/authorize");
        mvc.perform(get("/api/portal/tr/auth/login").cookie(marker("tr",0)))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SIGN_IN_UNAVAILABLE"));
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={"http://localhost:5192","http://localhost:5193/","null","https://untrusted.example"})
    void switchRequiresExactOriginEvenWithoutLiveSession(String origin) throws Exception {
        var request=post("/api/portal/tr/auth/switch");
        if(origin!=null) request.header("Origin",origin);
        mvc.perform(request).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REQUEST_VERIFICATION_REQUIRED"));
        verify(auth,never()).exchange(anyString(),anyString(),anyString(),any(),any());
    }
    @ParameterizedTest @ValueSource(strings={"tr","eam"})
    void switchEndsPortalSessionClearsCookiesAndSelectsAccount(String portal) throws Exception {
        String origin="http://localhost:"+(portal.equals("tr")?5193:5192);
        var response=mvc.perform(post("/api/portal/"+portal+"/auth/switch").header("Origin",origin)
                .param("returnTo","/#/review/123").cookie(marker(portal,0)))
                .andExpect(status().isFound()).andExpect(header().string("Location",AUTHORIZE+"&prompt=select_account"))
                .andReturn().getResponse();
        verify(auth).exchange(eq(portal),eq("POST"),eq("/internal/logout/pif-"+portal),any(),any());
        verify(auth).exchange(eq(portal),eq("GET"),eq("/oauth2/authorization/pif-"+portal+"?returnTo=%2F%23%2Freview%2F123"),any(),any());
        assertCleared(response,portal);
    }
    @ParameterizedTest @ValueSource(ints={401,503})
    void switchBestEffortLogoutStillStartsLogin(int status) throws Exception {
        doReturn(new PortalAuthentication.Reply(status,Map.of(),"{}"))
                .when(auth).exchange(eq("tr"),eq("POST"),startsWith("/internal/logout/"),any(),any());
        mvc.perform(post("/api/portal/tr/auth/switch").header("Origin","http://localhost:5193"))
                .andExpect(status().isFound()).andExpect(header().string("Location",AUTHORIZE+"&prompt=select_account"));
    }
    @Test void switchContinuesWhenLogoutTransportFails() throws Exception {
        doThrow(PortalAuthentication.failure(503,"IDENTITY_UNAVAILABLE"))
                .when(auth).exchange(eq("tr"),eq("POST"),startsWith("/internal/logout/"),any(),any());
        mvc.perform(post("/api/portal/tr/auth/switch").header("Origin","http://localhost:5193"))
                .andExpect(status().isFound()).andExpect(header().string("Location",AUTHORIZE+"&prompt=select_account"));
    }
    @Test void switchReplacesExistingPromptAndSanitizesReturnTarget() throws Exception {
        authorize(AUTHORIZE+"&prompt=login");
        mvc.perform(post("/api/portal/tr/auth/switch").header("Origin","http://localhost:5193").param("returnTo","//untrusted.example"))
                .andExpect(status().isFound()).andExpect(header().string("Location",AUTHORIZE+"&prompt=select_account"));
        verify(auth).exchange(eq("tr"),eq("GET"),eq("/oauth2/authorization/pif-tr?returnTo=%2F"),any(),any());
    }
    @ParameterizedTest @CsvSource({"tr,401","tr,503","tr,0","eam,401","eam,503","eam,0"})
    void failedLogoutStillStartsSwitchWithoutOldCookieAndKeepsNewCookieLast(String portal,int logoutStatus) throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var logoutCookie=new AtomicReference<String>();
        var loginCookie=new AtomicReference<String>();
        var callbackCookie=new AtomicReference<String>();
        var loginCalls=new AtomicInteger();
        String name="ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT);
        server.createContext("/internal/logout/pif-"+portal,exchange->{
            logoutCookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
            if(logoutStatus!=0) exchange.sendResponseHeaders(logoutStatus,-1);
            exchange.close();
        });
        server.createContext("/oauth2/authorization/pif-"+portal,exchange->{
            loginCalls.incrementAndGet();loginCookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
            exchange.getResponseHeaders().set("Location",AUTHORIZE);
            exchange.getResponseHeaders().add("Set-Cookie",name+"="+"n".repeat(32)+"; Path=/; HttpOnly; SameSite=Lax");
            exchange.getResponseHeaders().add("Set-Cookie",name+"_RECENT=7; Path=/; HttpOnly");
            exchange.getResponseHeaders().add("Set-Cookie","OTHER_SESSION="+"o".repeat(32)+"; Path=/; HttpOnly");
            exchange.getResponseHeaders().add("Set-Cookie",name+"="+"u".repeat(32)+"; Path=/");
            exchange.sendResponseHeaders(302,-1);exchange.close();
        });
        server.createContext("/login/oauth2/code/pif-"+portal,exchange->{
            callbackCookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
            exchange.getResponseHeaders().set("Location",PortalAuthenticationTest.settings().app(portal).origin()+"/");
            exchange.sendResponseHeaders(302,-1);exchange.close();
        });
        Path key=temp.resolve("switch-channel-key");Files.writeString(key,"synthetic-private-channel-key-123456789");
        var apps=PortalAuthenticationTest.settings().apps().stream().map(a->new PortalSettings.App(a.portal(),a.application(),
                a.origin(),a.tenant(),a.audience(),key.toString(),a.tokenVersions(),a.v1Audience())).toList();
        var settings=new PortalSettings(true,"http://127.0.0.1:"+server.getAddress().getPort(),true,apps);
        var realAuth=new PortalAuthentication(settings,JsonMapper.builder().build());
        var request=new MockHttpServletRequest("POST","/api/portal/"+portal+"/auth/switch");
        request.addHeader("Origin",settings.app(portal).origin());request.setParameter("returnTo","/#/review/123");
        request.setCookies(new Cookie(name,"s".repeat(32)),marker(portal,0),new Cookie("OTHER_SESSION","o".repeat(32)));
        var response=new MockHttpServletResponse();
        server.start();
        try {
            var control=new MockHttpServletRequest("GET","/api/portal/"+portal+"/auth/login");
            control.setCookies(request.getCookies());
            realAuth.login(portal,control,new MockHttpServletResponse(),false);
            assertThat(loginCookie.get()).as("normal login still forwards only its exact session cookie")
                    .isEqualTo(name+"="+"s".repeat(32));
            realAuth.login(portal,control,new MockHttpServletResponse(),true);
            assertThat(callbackCookie.get()).as("callback still forwards only its exact session cookie")
                    .isEqualTo(name+"="+"s".repeat(32));
            realAuth.switchAccount(portal,request,response);
            assertThat(logoutCookie.get()).isEqualTo(name+"="+"s".repeat(32));
            assertThat(loginCalls.get()).isEqualTo(2);
            assertThat(loginCookie.get()).as("switch authorize must not receive the previous session").isNull();
            assertThat(response.getStatus()).isEqualTo(302);
            assertThat(response.getHeader("Location")).isEqualTo(AUTHORIZE+"&prompt=select_account");
            var cookies=response.getHeaders("Set-Cookie");
            assertThat(cookies).hasSize(3);
            assertThat(cookies.get(0)).startsWith(name+"=;").contains("Max-Age=0");
            assertThat(cookies.get(1)).startsWith(name+"_RECENT=;").contains("Max-Age=0");
            assertThat(cookies.get(2)).isEqualTo(name+"="+"n".repeat(32)+"; Path=/; HttpOnly; SameSite=Lax");
        } finally { server.stop(0); }
    }
    @ParameterizedTest @ValueSource(strings={"tr","eam"})
    void switchLoginFailureReturnsToPortalAlertAfterClearingCookies(String portal) throws Exception {
        doThrow(PortalAuthentication.failure(503,"IDENTITY_UNAVAILABLE"))
                .when(auth).exchange(eq(portal),eq("GET"),startsWith("/oauth2/authorization/"),any(),any());
        String origin=PortalAuthenticationTest.settings().app(portal).origin();
        var response=mvc.perform(post("/api/portal/"+portal+"/auth/switch").header("Origin",origin))
                .andExpect(status().isFound()).andExpect(header().string("Location",origin+"/?auth_error=SIGN_IN_UNAVAILABLE"))
                .andReturn().getResponse();
        assertCleared(response,portal);
    }
    @Test void rejectedSwitchAuthorizeLocationReturnsToPortalAlert() throws Exception {
        authorize("https://untrusted.example/authorize");
        var response=mvc.perform(post("/api/portal/tr/auth/switch").header("Origin","http://localhost:5193"))
                .andExpect(status().isFound()).andExpect(header().string("Location","http://localhost:5193/?auth_error=SIGN_IN_UNAVAILABLE"))
                .andReturn().getResponse();
        assertCleared(response,"tr");
    }
    @Test void normalLoginTransportFailureRemainsServiceUnavailable() throws Exception {
        doThrow(PortalAuthentication.failure(503,"IDENTITY_UNAVAILABLE"))
                .when(auth).exchange(eq("tr"),eq("GET"),startsWith("/oauth2/authorization/"),any(),any());
        mvc.perform(get("/api/portal/tr/auth/login")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("IDENTITY_UNAVAILABLE"));
    }
    @Test void explicitLogoutClearsBothCookies() throws Exception {
        liveSession("tr",System.currentTimeMillis()+60_000);
        var response=mvc.perform(post("/api/portal/tr/auth/logout").cookie(sessionCookie("tr")).header("Origin","http://localhost:5193")
                .header("X-CSRF-Token","x".repeat(40))).andExpect(status().isOk()).andReturn().getResponse();
        assertCleared(response,"tr");
    }
    @Test void explicitLogoutAfterIdleExpiryStillForgetsSession() throws Exception {
        var response=mvc.perform(post("/api/portal/tr/auth/logout").header("Origin","http://localhost:5193")
                .cookie(marker("tr",System.currentTimeMillis()+60_000)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.signedOut").value(true)).andReturn().getResponse();
        assertCleared(response,"tr");
        verify(auth,never()).exchange(anyString(),anyString(),anyString(),any(),any());
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={"http://localhost:5192","http://localhost:5193/","null"})
    void logoutRequiresExactOriginBeforeCheckingOrClearingSession(String origin) throws Exception {
        var request=post("/api/portal/tr/auth/logout").cookie(marker("tr",0));
        if(origin!=null) request.header("Origin",origin);
        var response=mvc.perform(request).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REQUEST_VERIFICATION_REQUIRED")).andReturn().getResponse();
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
        verify(auth,never()).exchange(anyString(),anyString(),anyString(),any(),any());
    }
    @Test void liveLogoutStillRequiresCsrfAndDoesNotClearOnFailure() throws Exception {
        liveSession("tr",System.currentTimeMillis()+60_000);
        var response=mvc.perform(post("/api/portal/tr/auth/logout").cookie(sessionCookie("tr")).header("Origin","http://localhost:5193")
                .header("X-CSRF-Token","wrong")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REQUEST_VERIFICATION_REQUIRED")).andReturn().getResponse();
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
        verify(auth,never()).exchange(anyString(),eq("POST"),anyString(),any(),any());
    }
    @Test void identityOutageDoesNotClearLogoutCookies() throws Exception {
        doReturn(new PortalAuthentication.Reply(503,Map.of(),"{}"))
                .when(auth).exchange(eq("tr"),eq("GET"),startsWith("/internal/session/"),any(),any());
        var response=mvc.perform(post("/api/portal/tr/auth/logout").cookie(sessionCookie("tr")).header("Origin","http://localhost:5193"))
                .andExpect(status().isServiceUnavailable()).andReturn().getResponse();
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
    }
    @Test void callbackLimitsParametersBeforeAnyPrivateExchange() throws Exception {
        mvc.perform(get("/api/auth/entra/callback/pif-tr").param("code","c".repeat(20_001)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CALLBACK"))
                .andExpect(jsonPath("$.status").value(400)).andExpect(jsonPath("$.message").exists());
        verify(auth,never()).exchange(anyString(),anyString(),anyString(),any(),any());
    }
    @Test void callbackForwardsOnlyBoundedOauthParametersToTheFixedApplication() throws Exception {
        doReturn(new PortalAuthentication.Reply(302,Map.of("location",List.of("http://localhost:5192/")),""))
                .when(auth).exchange(eq("eam"),eq("GET"),startsWith("/login/oauth2/code/"),any(),any());
        mvc.perform(get("/api/auth/entra/callback/pif-eam").param("code","synthetic+code").param("state","synthetic state")
                .param("application","workbench").param("returnTo","https://untrusted.example"))
                .andExpect(status().isFound()).andExpect(header().string("Location","http://localhost:5192/"));
        verify(auth).exchange(eq("eam"),eq("GET"),eq("/login/oauth2/code/pif-eam?code=synthetic%2Bcode&state=synthetic+state"),any(),any());
    }
    @Test void callbackCannotRedirectToAnotherPortal() throws Exception {
        doReturn(new PortalAuthentication.Reply(302,Map.of("location",List.of("http://localhost:5192/")),""))
                .when(auth).exchange(eq("tr"),eq("GET"),startsWith("/login/oauth2/code/"),any(),any());
        mvc.perform(get("/api/auth/entra/callback/pif-tr"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SIGN_IN_UNAVAILABLE"));
    }
    @Test void identityServiceCannotSwapTheApplicationsSession() throws Exception {
        doReturn(new PortalAuthentication.Reply(200,Map.of(),"{\"application\":\"pif-eam\",\"csrf\":\""+"x".repeat(40)+"\",\"bindingId\":\"33333333-3333-4333-8333-333333333333\"}"))
                .when(auth).exchange(eq("tr"),eq("GET"),startsWith("/internal/session/"),any(),any());
        mvc.perform(get("/api/portal/tr/session").cookie(sessionCookie("tr"))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("INVALID_IDENTITY_RESPONSE"));
    }
    void assertCleared(MockHttpServletResponse response,String portal) {
        for(String suffix:List.of("","_RECENT")) {
            var cookie=response.getCookie("ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT)+suffix);
            assertThat(cookie).isNotNull();assertThat(cookie.getMaxAge()).isZero();
            assertThat(cookie.getValue()).isEmpty();assertThat(cookie.isHttpOnly()).isTrue();
            assertThat(cookie.getPath()).isEqualTo("/");assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
        }
    }
}
