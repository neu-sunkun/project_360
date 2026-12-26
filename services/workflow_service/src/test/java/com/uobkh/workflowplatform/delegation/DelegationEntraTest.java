package com.uobkh.workflowplatform.delegation;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import com.uobkh.workflowplatform.common.api.ApiException;
import java.net.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.context.request.*;
import static org.assertj.core.api.Assertions.*;

class DelegationEntraTest {
    static final String TENANT="11111111-1111-4111-8111-111111111111", CLIENT="22222222-2222-4222-8222-222222222222", USER="33333333-3333-4333-8333-333333333333";
    static final String ACTOR="entra-"+TENANT+"-"+USER;
    static RSAKey key; static HttpServer server; static String keys;
    MockEnvironment env; DelegationEntraTokens tokens; DelegationAuthorization auth;
    com.uobkh.workflowplatform.access.WorkbenchRbac gateway;
    @BeforeAll static void start() throws Exception {
        key=new RSAKeyGenerator(2048).keyID("fixture").generate();
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/keys",exchange->{
            byte[] body=new JWKSet(key.toPublicJWK()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json"); exchange.sendResponseHeaders(200,body.length);
            exchange.getResponseBody().write(body); exchange.close();
        });
        server.start(); keys="http://127.0.0.1:"+server.getAddress().getPort()+"/keys";
    }
    @AfterAll static void stop(){server.stop(0);}
    @AfterEach void reset(){RequestContextHolder.resetRequestAttributes();}
    @BeforeEach void configure(){
        env=new MockEnvironment().withProperty("delegation.entra.tenant-id",TENANT).withProperty("delegation.entra.audience",CLIENT)
            .withProperty("delegation.entra.v1-audience","api://"+CLIENT).withProperty("delegation.entra.scope","api://"+CLIENT+"/access")
            .withProperty("delegation.entra.allowed-client-ids",CLIENT).withProperty("delegation.entra.token-versions","1.0,2.0");
        tokens=new DelegationEntraTokens(env){
            @Override protected JwtDecoder decoder(String version,String tenant,String issuer){
                var d=NimbusJwtDecoder.withJwkSetUri(keys).build();
                d.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ZERO),new JwtIssuerValidator(issuer)));return d;
            }
        };
        gateway=org.mockito.Mockito.mock(com.uobkh.workflowplatform.access.WorkbenchRbac.class);
        org.mockito.Mockito.when(gateway.context(ACTOR)).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(ACTOR,List.of("fin"),List.of()));
        org.springframework.test.util.ReflectionTestUtils.setField(tokens,"rbac",gateway);
        auth=new DelegationAuthorization("missing-fixture-key",true,"entra");
    }
    String token(String version,Map<String,Object> changes)throws Exception{return token(version,changes,key);}
    String token(String version,Map<String,Object> changes,RSAKey signingKey)throws Exception{
        Instant now=Instant.now(); Map<String,Object> c=new HashMap<>();
        c.put("iss",version.equals("1.0")?"https://sts.windows.net/"+TENANT+"/":"https://login.microsoftonline.com/"+TENANT+"/v2.0");
        c.put("ver",version);c.put("tid",TENANT);c.put("oid",USER);c.put("sub","fixture-user");
        c.put("aud",version.equals("1.0")?"api://"+CLIENT:CLIENT);c.put("scp","access");c.put(version.equals("1.0")?"appid":"azp",CLIENT);
        c.put("roles",List.of("fin"));c.put("iat",now.getEpochSecond());c.put("nbf",now.minusSeconds(1).getEpochSecond());c.put("exp",now.plusSeconds(300).getEpochSecond());c.putAll(changes);
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("fixture").build(),JWTClaimsSet.parse(c));
        jwt.sign(new RSASSASigner(signingKey));return "Bearer "+jwt.serialize();
    }
    void rejected(String version,Map<String,Object> changes,int status)throws Exception{
        String header=token(version,changes);
        assertThatThrownBy(()->tokens.verify(header)).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getStatus().value()).isEqualTo(status));
    }
    @Test void v1AndV2DeriveIdentityAndRolesWithoutRecoveryKey()throws Exception{
        for(String v:List.of("1.0","2.0")){var i=tokens.verify(token(v,Map.of()));assertThat(i.actor()).isEqualTo(ACTOR);assertThat(i.roles()).isEqualTo("fin");}
    }
    @Test void rejectsSignatureIssuerTenantAudienceVersionAndIdentity()throws Exception{
        for(String v:List.of("1.0","2.0")){
            for(String claim:List.of("iss","tid","aud","oid"))rejected(v,Map.of(claim,"invalid-fixture"),401);
            rejected(v,Map.of("ver","3.0"),401);rejected(v,Map.of("idtyp","app"),401);
        }
        String header=token("2.0",Map.of(),new RSAKeyGenerator(2048).keyID("fixture").generate());
        assertThatThrownBy(()->tokens.verify(header)).isInstanceOf(ApiException.class);
    }
    @Test void rejectsExpiredFutureAndMissingExpiry()throws Exception{
        rejected("2.0",Map.of("exp",Instant.now().minusSeconds(120).getEpochSecond(),"iat",Instant.now().minusSeconds(300).getEpochSecond()),401);
        rejected("2.0",Map.of("nbf",Instant.now().plusSeconds(120).getEpochSecond()),401);
        Map<String,Object> changes=new HashMap<>();changes.put("exp",null);rejected("2.0",changes,401);
    }
    @Test void rejectsMissingScopesAndUnapprovedCallers()throws Exception{
        for(String v:List.of("1.0","2.0")){
            rejected(v,Map.of("scp",""),403);rejected(v,Map.of("scp","other"),403);rejected(v,Map.of(v.equals("1.0")?"appid":"azp",USER),403);
        }
        Map<String,Object> changes=new HashMap<>();changes.put("scp",null);rejected("2.0",changes,403);
    }
    @Test void missingTokensAndConfigurationFailClosed(){
        for(String header:List.of("","Bearer broken","Basic fixture"))assertThatThrownBy(()->tokens.verify(header)).isInstanceOf(ApiException.class);
        env.setProperty("delegation.entra.audience","");
        assertThatThrownBy(()->tokens.verify(null)).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getStatus().value()).isEqualTo(503));
    }
    @Test void supervisorRequiresCurrentWorkbenchSuperadminRole() throws Exception {
        assertThat(DelegationAuthorization.supervisor(tokens.verify(token("2.0",Map.of("roles",List.of("sup")))).roles())).isFalse();
        org.mockito.Mockito.when(gateway.context(ACTOR)).thenReturn(new com.uobkh.workflowplatform.access.WorkbenchRbac.Context(ACTOR,List.of("superadmin"),List.of()));
        assertThat(DelegationAuthorization.supervisor(tokens.verify(token("2.0",Map.of())).roles())).isTrue();
    }
    @Test void validEntraTokenWithoutWorkbenchRbacFailsClosed() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(tokens,"rbac",null);
        String bearer = token("2.0", Map.of("roles", List.of("sup")));
        assertThatThrownBy(() -> tokens.verify(bearer)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getCode()).isEqualTo("RBAC_UNAVAILABLE"));
    }
    @Test void filterReplacesSpoofedHeadersForPersonalReadsAndTaskDecisions()throws Exception{
        var filter=new DelegationEntraFilter(tokens);
        for(String path:List.of("/api/v1/delegation/metadata","/api/v1/delegation/periods","/api/v1/delegation/department-periods","/api/v1/tasks/fixture/complete","/api/v1/tasks/fixture/approval-group")){
            var request=new MockHttpServletRequest(path.contains("tasks")?"POST":"GET",path);
            request.addHeader("Authorization",token("2.0",Map.of()));request.addHeader("X-Actor","spoofed");request.addHeader("X-User-Roles","sup");request.addHeader("X-Delegation-Key","spoofed");
            var response=new MockHttpServletResponse();
            filter.doFilter(request,response,(req,res)->{
                var trusted=(jakarta.servlet.http.HttpServletRequest)req;RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(trusted));
                assertThat(trusted.getHeader("X-Actor")).isEqualTo(ACTOR);assertThat(trusted.getHeader("X-User-Roles")).isEqualTo("fin");assertThat(trusted.getHeader("X-Delegation-Key")).isEmpty();
                assertThat(auth.require("",trusted.getHeader("X-Actor"))).isEqualTo(ACTOR);
                assertThatThrownBy(()->DelegationAuthorization.requireSupervisor(trusted.getHeader("X-User-Roles"))).isInstanceOf(ApiException.class);
            });assertThat(response.getStatus()).isEqualTo(200);
        }
        RequestContextHolder.resetRequestAttributes();assertThatThrownBy(()->auth.require("old-key",ACTOR)).isInstanceOf(ApiException.class);
    }
    @Test void filterRejectsMissingTokensWithoutFallbackAndLeavesIncidentsAlone()throws Exception{
        var filter=new DelegationEntraFilter(tokens);var request=new MockHttpServletRequest("GET","/api/v1/delegation/metadata");
        request.addHeader("X-Delegation-Key","legacy-key");request.addHeader("X-Actor",ACTOR);var response=new MockHttpServletResponse();
        filter.doFilter(request,response,(req,res)->{throw new AssertionError("Unauthenticated request reached controller");});
        assertThat(response.getStatus()).isEqualTo(401);assertThat(response.getContentAsString()).contains("DELEGATION_TOKEN_REQUIRED");
        var incident=new MockHttpServletRequest("GET","/api/v1/incidents");
        filter.doFilter(incident,new MockHttpServletResponse(),(req,res)->assertThat(req).isSameAs(incident));
    }
    @Test void mvcMetadataUsesTokenOwnerAndDeniesSpoofedSupervisorReads()throws Exception{
        var service=org.mockito.Mockito.mock(DelegationService.class);
        var repo=org.mockito.Mockito.mock(DelegationRepository.class);
        org.mockito.Mockito.when(service.metadata(ACTOR,"fin")).thenReturn(Map.of("supervisor",false));
        var visibility=new DelegationVisibility(org.mockito.Mockito.mock(com.uobkh.workflowplatform.directory.UserDirectory.class));
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new DelegationController(service,repo,auth,visibility))
            .setControllerAdvice(new com.uobkh.workflowplatform.common.api.GlobalExceptionHandler())
            .addFilters(new DelegationEntraFilter(tokens)).build();
        var result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/metadata")
            .header("Authorization",token("2.0",Map.of())).header("X-Actor","spoofed").header("X-User-Roles","sup")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("false");
        org.mockito.Mockito.verify(service).metadata(ACTOR,"fin");
        var denied=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/delegation/metadata")
            .param("ownerId","entra-"+TENANT+"-"+CLIENT).header("Authorization",token("2.0",Map.of())).header("X-User-Roles","sup")).andReturn();
        assertThat(denied.getResponse().getStatus()).isEqualTo(403);
    }

    @Test void scopedFailurePathsRequireIdentityExceptForPostRestarts() throws Exception {
        var rbac = org.mockito.Mockito.mock(com.uobkh.workflowplatform.access.WorkbenchRbac.class);
        var filter = new DelegationEntraFilter(tokens);
        org.springframework.test.util.ReflectionTestUtils.setField(filter, "rbac", rbac);
        for (String path : List.of("/api/v1/process-instances/failures", "/api/v1/process-instances/failures/group-voting",
                "/api/v1/process-instances/failures/job/restart")) {
            var response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", path), response,
                    (request, result) -> { throw new AssertionError("Unauthenticated request reached the controller"); });
            assertThat(response.getStatus()).isEqualTo(401);
        }
        for (String path : List.of("/api/v1/process-instances", "/api/v1/process-instances/failures/job/restart",
                "/api/v1/process-instances/failures/job/restart/")) {
            var request = new MockHttpServletRequest("POST", path);
            filter.doFilter(request, new MockHttpServletResponse(),
                    (actual, response) -> assertThat(actual).isSameAs(request));
        }
        var obsolete = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/process-instances/failures/job/restart-case"), obsolete,
                (request, response) -> { throw new AssertionError("Obsolete restart route skipped authentication"); });
        assertThat(obsolete.getStatus()).isEqualTo(401);
    }

    @Test void casePageBatchUsesExistingVerifiedReadFiltersAndRejectsSpoofedHeaders()throws Exception{
        var rbac=org.mockito.Mockito.mock(com.uobkh.workflowplatform.access.WorkbenchRbac.class);
        var filter=new DelegationEntraFilter(tokens);
        org.springframework.test.util.ReflectionTestUtils.setField(filter,"rbac",rbac);
        var access=org.mockito.Mockito.mock(com.uobkh.workflowplatform.access.WorkflowCaseAccess.class);
        var tasks=org.mockito.Mockito.mock(org.flowable.engine.TaskService.class);
        var commands=org.mockito.Mockito.mock(com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService.class);
        org.mockito.Mockito.when(commands.casePage(List.of("root-a","root-b"))).thenReturn(List.of());
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new com.uobkh.workflowplatform.workflowtask.api.WorkflowTaskController(commands))
            .addFilters(filter,new com.uobkh.workflowplatform.access.WorkflowCaseAccessFilter(rbac,access,tasks,org.mockito.Mockito.mock(org.flowable.engine.HistoryService.class))).build();
        var denied=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/tasks/case-page")
            .param("processInstanceIds","root-a,root-b").header("X-Actor",ACTOR).header("X-User-Roles","superadmin")).andReturn();
        assertThat(denied.getResponse().getStatus()).isEqualTo(401);
        org.mockito.Mockito.verifyNoInteractions(commands);
        var result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/tasks/case-page")
            .param("processInstanceIds","root-a,root-b").header("Authorization",token("2.0",Map.of()))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        org.mockito.Mockito.verify(commands).casePage(List.of("root-a","root-b"));
        org.mockito.Mockito.verifyNoInteractions(tasks);
    }
}
