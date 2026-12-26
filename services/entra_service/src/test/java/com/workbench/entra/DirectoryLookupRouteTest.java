package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.web.ErrorProperties;
import org.springframework.boot.webmvc.autoconfigure.error.BasicErrorController;
import org.springframework.boot.webmvc.error.DefaultErrorAttributes;
import org.springframework.context.annotation.*;
import org.springframework.core.env.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * The directory routes behind the real security chain and error handler. Token verification and the lookup query have
 * their own tests (ServiceTokenVerifierTest, DirectoryLookupRepositoryTest), so here they are stand-ins.
 */
class DirectoryLookupRouteTest {
  static final String TENANT="10000000-0000-0000-0000-000000000001",ROUTE="/internal/directory/users/lookup";
  static final String TOKEN="Bearer synthetic-service-jwt",CHANNEL_KEY="synthetic-private-channel-credential-123456";
  @TempDir Path temp;
  ServiceTokenVerifier verifier=mock(ServiceTokenVerifier.class);
  DirectoryLookupRepository directory=mock(DirectoryLookupRepository.class);
  GraphClient graph=mock(GraphClient.class);
  GenericWebApplicationContext context;
  MockMvc http;

  @EnableWebMvc
  @EnableWebSecurity
  @Import({LoginConfiguration.class,DirectoryLookupController.class,DirectoryController.class,IdentityController.class,Errors.class})
  static class WebConfiguration {}

  @BeforeEach void setup()throws Exception {
    Path secret=temp.resolve("client.key"),channel=temp.resolve("gateway.key"),registry=temp.resolve("apps.json");
    Files.writeString(secret,"synthetic-client-secret-long-enough");Files.writeString(channel,CHANNEL_KEY);
    Files.writeString(registry,GraphClient.JSON.writeValueAsString(List.of(new Settings.Application("workbench",TENANT,
      "20000000-0000-0000-0000-000000000001",secret.toString(),channel.toString(),"http://localhost:5173",
      "api://20000000-0000-0000-0000-000000000001/access",false,30,10,true))));
    var env=new StandardEnvironment();
    env.getPropertySources().addFirst(new MapPropertySource("fixture",
      Map.of("ENTRA_APPS_FILE",registry.toString(),"ENTRA_WEBHOOK_ENABLED","true","ENTRA_SYNC_ENABLED","false")));
    var settings=new Settings(env);
    when(graph.tenant()).thenReturn(TENANT);
    when(verifier.verifyDirectoryLookup(TOKEN)).thenReturn("pif-service");
    context=new GenericWebApplicationContext(new MockServletContext());
    new AnnotatedBeanDefinitionReader(context).register(WebConfiguration.class);
    context.registerBean(Settings.class,()->settings);
    context.registerBean(GraphClient.class,()->graph);
    context.registerBean(ServiceTokenVerifier.class,()->verifier);
    context.registerBean(DirectoryLookupRepository.class,()->directory);
    context.registerBean(JdbcTemplate.class,()->mock(JdbcTemplate.class));
    context.registerBean(StringRedisTemplate.class,()->mock(StringRedisTemplate.class));
    context.registerBean(DirectoryWorker.class,()->mock(DirectoryWorker.class));
    context.registerBean(BasicErrorController.class,()->new BasicErrorController(new DefaultErrorAttributes(),new ErrorProperties()));
    context.refresh();
    http=MockMvcBuilders.webAppContextSetup(context)
      .addFilters(context.getBean("springSecurityFilterChain",Filter.class)).build();
  }

  @AfterEach void closeContext(){if(context!=null)context.close();}

  static String body(String email){return "{\"email\":\""+email+"\"}";}

  @Test void returnsTheDirectoryUserToTheVerifiedCaller()throws Exception {
    when(directory.lookup(TENANT,"jesssia@uobkh.com")).thenReturn(Optional.of(new DirectoryLookupRepository.DirectoryUser(
      "30000000-0000-0000-0000-000000000001","Jess Sia Jia Wen","jesssia@uobkh.com","jesssia@uobkayhian.com","ACTIVE",null)));
    http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,TOKEN).contentType(MediaType.APPLICATION_JSON).content(body(" jesssia@uobkh.com ")))
      .andExpect(status().isOk())
      .andExpect(header().string("Cache-Control","no-store"))
      .andExpect(jsonPath("$.found").value(true))
      .andExpect(jsonPath("$.entraObjectId").value("30000000-0000-0000-0000-000000000001"))
      .andExpect(jsonPath("$.name").value("Jess Sia Jia Wen"))
      .andExpect(jsonPath("$.email").value("jesssia@uobkh.com"))
      .andExpect(jsonPath("$.userPrincipalName").value("jesssia@uobkayhian.com"))
      .andExpect(jsonPath("$.status").value("ACTIVE"))
      .andExpect(jsonPath("$.reason").doesNotExist());
  }

  @Test void explainsWhyAFoundAccountCannotBeUsedAndSaysWhenNoAccountMatches()throws Exception {
    when(directory.lookup(TENANT,"suspended@uobkh.com")).thenReturn(Optional.of(new DirectoryLookupRepository.DirectoryUser(
      "30000000-0000-0000-0000-000000000004","Suspended","suspended@uobkh.com","suspended@uobkayhian.com","SUSPENDED","Left the dealing team")));
    http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,TOKEN).contentType(MediaType.APPLICATION_JSON).content(body("suspended@uobkh.com")))
      .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUSPENDED")).andExpect(jsonPath("$.reason").value("Left the dealing team"));
    when(directory.lookup(TENANT,"nobody@uobkh.com")).thenReturn(Optional.empty());
    http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,TOKEN).contentType(MediaType.APPLICATION_JSON).content(body("nobody@uobkh.com")))
      .andExpect(status().isOk()).andExpect(content().json("{\"found\":false}",true));
  }

  @Test void refusesCallersWithoutAValidServiceTokenBeforeReadingTheDirectory()throws Exception {
    when(verifier.verifyDirectoryLookup(null)).thenThrow(new Settings.Failure(401,"SERVICE_CREDENTIAL_REQUIRED"));
    http.perform(post(ROUTE).contentType(MediaType.APPLICATION_JSON).content(body("jesssia@uobkh.com")))
      .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("SERVICE_CREDENTIAL_REQUIRED"));
    http.perform(post(ROUTE).header("X-Entra-Service-Key",CHANNEL_KEY).contentType(MediaType.APPLICATION_JSON).content(body("jesssia@uobkh.com")))
      .andExpect(status().isUnauthorized());
    http.perform(post(ROUTE).contentType(MediaType.APPLICATION_JSON).content(body("not-an-email")))
      .andExpect(status().isUnauthorized());
    when(verifier.verifyDirectoryLookup("Bearer unconfigured")).thenThrow(new Settings.Failure(503,"SERVICE_AUTH_NOT_CONFIGURED"));
    http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,"Bearer unconfigured").contentType(MediaType.APPLICATION_JSON).content(body("jesssia@uobkh.com")))
      .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.error").value("SERVICE_AUTH_NOT_CONFIGURED"));
    verifyNoInteractions(directory);
  }

  @Test void rejectsMalformedEmailsAndAmbiguousMatches()throws Exception {
    for(String email:List.of("","   ","not-an-email","two@at@uobkh.com","spaced name@uobkh.com","a@"+"b".repeat(320)))
      http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,TOKEN).contentType(MediaType.APPLICATION_JSON).content(body(email)))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_EMAIL"));
    http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,TOKEN).contentType(MediaType.APPLICATION_JSON).content("{}"))
      .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_EMAIL"));
    for(String unreadable:List.of("not json","[\"jesssia@uobkh.com\"]","{\"email\":42}"))
      http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,TOKEN).contentType(MediaType.APPLICATION_JSON).content(unreadable))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_EMAIL"));
    http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,TOKEN)).andExpect(status().isBadRequest());
    when(verifier.verifyDirectoryLookup(null)).thenThrow(new Settings.Failure(401,"SERVICE_CREDENTIAL_REQUIRED"));
    http.perform(post(ROUTE).contentType(MediaType.APPLICATION_JSON).content("not json"))
      .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("SERVICE_CREDENTIAL_REQUIRED"));
    verifyNoInteractions(directory);
    when(directory.lookup(TENANT,"shared@uobkh.com")).thenThrow(new Settings.Failure(409,"AMBIGUOUS_EMAIL"));
    http.perform(post(ROUTE).header(ServiceTokenVerifier.HEADER,TOKEN).contentType(MediaType.APPLICATION_JSON).content(body("shared@uobkh.com")))
      .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("AMBIGUOUS_EMAIL"));
  }

  @Test void everyOtherInternalRouteStillRequiresTheGatewayChannelKey()throws Exception {
    for(String path:List.of("/internal/sync-request/workbench",ROUTE+"/workbench","/internal/directory/users/lookup/","/internal/directory/users/Lookup"))
      http.perform(post(path).header(ServiceTokenVerifier.HEADER,TOKEN)).andExpect(status().isForbidden());
  }

  @Test void directoryGroupsRequireTheGatewayKeyBeforeReadingFromGraph()throws Exception {
    String path="/internal/groups/workbench";
    http.perform(get(path)).andExpect(status().isForbidden());
    verifyNoInteractions(graph);
    when(graph.pages(anyString(),eq("groups"),eq(false))).thenReturn(new GraphClient.Collection(List.of(),null));
    http.perform(get(path).header("X-Entra-Service-Key",CHANNEL_KEY))
      .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
  }

  // Spring routes the decoded path, so every spelling of /internal/ must meet the key check.
  @Test void disguisedInternalPathsStillRequireTheGatewayKey()throws Exception {
    when(graph.pages(anyString(),eq("groups"),eq(false))).thenReturn(new GraphClient.Collection(List.of(),null));
    for(String path:List.of("/%69nternal/groups/workbench","/i%6eternal/groups/workbench","/%69%6e%74%65%72%6e%61%6c/groups/workbench"))
      http.perform(get(URI.create(path))).andExpect(status().isForbidden());
    http.perform(get(URI.create("/internal;x/groups/workbench"))).andExpect(status().is4xxClientError());
    http.perform(get(URI.create("/%69nternal/session/workbench")).cookie(new Cookie("ENTRA_WORKBENCH","test-session")))
      .andExpect(status().isForbidden());
    http.perform(post(URI.create("/%69nternal/directory/users/lookup")).header(ServiceTokenVerifier.HEADER,TOKEN)
      .contentType(MediaType.APPLICATION_JSON).content(body("jesssia@uobkh.com"))).andExpect(status().isForbidden());
    verifyNoInteractions(graph,directory);
  }

  @Test void unmappedRequestsAreForbiddenWithoutRedirecting()throws Exception {
    http.perform(get("/unlisted")).andExpect(status().isForbidden()).andExpect(header().doesNotExist("Location"));
    http.perform(get("/login")).andExpect(status().isForbidden()).andExpect(header().doesNotExist("Location"));
    http.perform(get("/error")).andExpect(status().isForbidden());
    http.perform(post("/unlisted")).andExpect(status().isForbidden()).andExpect(header().doesNotExist("Location"))
      .andExpect(result->assertNull(result.getResponse().getErrorMessage()));
    var signedIn=new SecurityContextImpl(new TestingAuthenticationToken("fixture-user",null,"ROLE_USER"));
    http.perform(get("/unlisted").sessionAttr(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,signedIn))
      .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Location"))
      .andExpect(result->assertNull(result.getResponse().getErrorMessage()));
  }

  @Test void errorDispatchPreservesTheOriginalStatus()throws Exception {
    http.perform(get("/error").with(request->{request.setDispatcherType(DispatcherType.ERROR);return request;})
      .requestAttr(RequestDispatcher.ERROR_STATUS_CODE,401).accept(MediaType.APPLICATION_JSON))
      .andExpect(status().isUnauthorized());
  }

  @Test void probesAndWebhookReachTheirControllers()throws Exception {
    http.perform(get("/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ok"));
    http.perform(get("/ready")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ready"));
    http.perform(post("/webhooks/graph/{tenant}",TENANT).param("validationToken","synthetic-challenge"))
      .andExpect(status().isOk()).andExpect(content().string("synthetic-challenge"));
  }

  @Test void signInStartsAndInvalidCallbacksKeepTheirOriginalResponse()throws Exception {
    http.perform(get("/oauth2/authorization/workbench")).andExpect(status().isFound());
    http.perform(get("/login/oauth2/code/workbench").param("error","access_denied").param("state","missing"))
      .andExpect(redirectedUrl("http://localhost:5173/?auth_error=ENTRA_SIGN_IN_FAILED"));
    http.perform(get("/login/oauth2/code/unregistered").param("error","access_denied").param("state","missing"))
      .andExpect(status().isUnauthorized());
  }
}
