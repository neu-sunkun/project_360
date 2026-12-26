package com.uobkh.pif.portal;

import com.uobkh.pif.common.*;
import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.order.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PortalAuthenticationTest {
    static final String TENANT="11111111-1111-4111-8111-111111111111";
    static final String OBJECT="22222222-2222-4222-8222-222222222222";
    static final String KEY="k".repeat(43);
    @TempDir Path temp;
    PortalAccessRepository access;
    MockMvc mvc;
    GatewayAuthentication guard;
    PortalAssertionFixture fixture;
    final JsonMapper json=JsonMapper.builder().build();
    static PortalSettings settings() { return new PortalSettings(true,List.of(
            new PortalSettings.App("tr",TENANT),new PortalSettings.App("eam",TENANT))); }
    @BeforeEach void setup() throws Exception {
        var auth=new PortalAuthentication(settings());
        access=mock(PortalAccessRepository.class);
        var service=new PortalService(access,mock(PortalNoticeRepository.class),mock(OrderService.class),
                mock(OrderRepository.class),mock(OrderAuditRepository.class),Clock.systemUTC());
        String file=Files.writeString(temp.resolve("key"),KEY).toString();
        fixture=new PortalAssertionFixture(temp);
        guard=new GatewayAuthentication(new PifProperties(null,null,null,null,null,null,null,
                new PifProperties.Gateway(true,file)),json,fixture.verifier());
        mvc=MockMvcBuilders.standaloneSetup(new PortalController(auth,service)).addFilters(guard)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }
    String identity(String provider,String tenant,String oid) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.writeValueAsBytes(Map.of(
                "provider",provider,"oid",oid,"name","Synthetic TR","claims",Map.of("tid",tenant))));
    }
    @ParameterizedTest @ValueSource(strings={"tr","eam"})
    void verifiedGatewaySessionHasBusinessFieldsOnly(String portal) throws Exception {
        when(access.scope(UUID.fromString(TENANT),UUID.fromString(OBJECT),portal)).thenReturn(Optional.of("synthetic-scope"));
        mvc.perform(get("/api/portal/"+portal+"/session").header(PortalAssertions.HEADER,"Bearer "+fixture.token("GET","/api/portal/"+portal+"/session",
                        PortalAssertionFixture.actor(portal,"entra",TENANT,OBJECT))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorized").value(true))
                .andExpect(jsonPath("$.name").value("Synthetic TR")).andExpect(jsonPath("$.portal").value(portal))
                .andExpect(jsonPath("$.csrf").doesNotExist()).andExpect(jsonPath("$.binding").doesNotExist())
                .andExpect(jsonPath("$.workflowCommandsEnabled").value(false));
    }
    @ParameterizedTest @ValueSource(strings={"/api/portal/tr/session","/api/portal/eam/session","/api/portal/tr/orders","/api/portal/eam/notices"})
    void missingWrongKeyAndInvalidIdentityFailClosed(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGNED_FEATURE_AUTHENTICATION_REQUIRED"));
        mvc.perform(get(path).header(GatewayAuthentication.KEY,"x".repeat(43)))
                .andExpect(status().isUnauthorized());
        for(String value:List.of("", "invalid-json",Base64.getUrlEncoder().withoutPadding().encodeToString("{}".getBytes(StandardCharsets.UTF_8))))
            mvc.perform(get(path).header(GatewayAuthentication.KEY,KEY).header(GatewayAuthentication.IDENTITY,value))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGNED_FEATURE_AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(access);
    }
    @Test void validLegacyKeyCannotAuthorizeAForgedPortalIdentity() throws Exception {
        mvc.perform(get("/api/portal/tr/session").header(GatewayAuthentication.KEY,KEY)
                .header(GatewayAuthentication.IDENTITY,identity("entra",TENANT,OBJECT)))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(access);
    }
    @ParameterizedTest @ValueSource(strings={"/api/%70ortal/tr/orders","/api;x/portal/tr/orders"})
    void ambiguousPortalPathsWithLegacyIdentityNeverReachHandlers(String path) throws Exception {
        var request=new MockHttpServletRequest("GET",path);
        request.addHeader(GatewayAuthentication.KEY,KEY);
        request.addHeader(GatewayAuthentication.IDENTITY,Base64.getUrlEncoder().withoutPadding().encodeToString(
                json.writeValueAsBytes(PortalAssertionFixture.actor("tr","entra",TENANT,OBJECT))));
        var response=new MockHttpServletResponse();var handlers=new MockFilterChain();
        guard.doFilter(request,response,handlers);
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(handlers.getRequest()).as("portal handlers must never be reached").isNull();
        assertThat(request.getAttribute(GatewayAuthentication.VERIFIED_IDENTITY)).isNull();
        verifyNoInteractions(access);
    }
    @Test void wrongTenantProviderOrObjectIsRejectedBeforeMappings() throws Exception {
        for(var actor:List.of(PortalAssertionFixture.actor("tr","entra",UUID.randomUUID().toString(),OBJECT),
                PortalAssertionFixture.actor("tr","bypass",TENANT,OBJECT),PortalAssertionFixture.actor("tr","entra",TENANT,"invalid-oid"),
                PortalAssertionFixture.actor("tr","entra","invalid-tid",OBJECT)))
            mvc.perform(get("/api/portal/tr/session").header(PortalAssertions.HEADER,"Bearer "+fixture.token("GET","/api/portal/tr/session",actor)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_IDENTITY"));
        verifyNoInteractions(access);
    }
    @Test void currentMappingIsRecheckedAfterSessionRead() throws Exception {
        when(access.scope(UUID.fromString(TENANT),UUID.fromString(OBJECT),"tr"))
                .thenReturn(Optional.of("synthetic-tr"),Optional.empty());
        var actor=PortalAssertionFixture.actor("tr","entra",TENANT,OBJECT);
        mvc.perform(get("/api/portal/tr/session").header(PortalAssertions.HEADER,"Bearer "+fixture.token("GET","/api/portal/tr/session",actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorized").value(true));
        mvc.perform(get("/api/portal/tr/orders").header(PortalAssertions.HEADER,"Bearer "+fixture.token("GET","/api/portal/tr/orders",actor)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_NOT_CONFIGURED"));
        verify(access,times(2)).scope(UUID.fromString(TENANT),UUID.fromString(OBJECT),"tr");
        verify(access,never()).orderStates(anyString(),anyString(),anyInt(),anyInt());
    }
    @Test void rawBrowserIdentityAndActorNeverAuthorizePortalIdentity() {
        var request=new MockHttpServletRequest();request.addHeader(GatewayAuthentication.IDENTITY,identity("entra",TENANT,OBJECT));
        request.addHeader("X-Actor","forged");request.setAttribute(GatewayAuthentication.ACTOR,"forged");
        assertThatThrownBy(()->new PortalAuthentication(settings()).identity("tr",request,new MockHttpServletResponse()))
                .isInstanceOf(ApiException.class).satisfies(e->assertThat(((ApiException)e).status().value()).isEqualTo(401));
    }
    @Test void disabledPortalRemainsUnavailable() {
        assertThatThrownBy(()->new PortalAuthentication(new PortalSettings(false,List.of()))
                .identity("tr",new MockHttpServletRequest(),new MockHttpServletResponse())).isInstanceOf(ApiException.class);
    }
}
