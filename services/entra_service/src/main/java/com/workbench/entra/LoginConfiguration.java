package com.workbench.entra;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.*;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.*;
import org.springframework.security.oauth2.client.web.*;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration
public class LoginConfiguration {
  @Bean ClientRegistrationRepository registrations(Settings settings) {
    List<ClientRegistration> registrations=new ArrayList<>();
    for(var app:settings.apps.values()) {
      String authority="https://login.microsoftonline.com/"+app.tenantId();
      registrations.add(ClientRegistration.withRegistrationId(app.id()).clientId(app.clientId())
        .clientSecret(Settings.secret(app.clientSecretFile())).clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri(app.callback())
        .scope("openid","profile","offline_access",app.scope()).authorizationUri(authority+"/oauth2/v2.0/authorize")
        .tokenUri(authority+"/oauth2/v2.0/token").jwkSetUri(authority+"/discovery/v2.0/keys")
        .issuerUri(authority+"/v2.0").userNameAttributeName("oid").clientName(app.id()).build());
    }
    return new InMemoryClientRegistrationRepository(registrations);
  }
  @Bean OAuth2AuthorizedClientRepository clients(){return new HttpSessionOAuth2AuthorizedClientRepository();}
  @Bean OAuth2AuthorizedClientManager clientManager(ClientRegistrationRepository registrations,OAuth2AuthorizedClientRepository clients) {
    var manager=new DefaultOAuth2AuthorizedClientManager(registrations,clients);
    var refresh=new org.springframework.security.oauth2.client.endpoint.RestClientRefreshTokenTokenResponseClient();refresh.setRestClient(OAuthTransport.create());
    manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().authorizationCode().refreshToken(config->config.accessTokenResponseClient(refresh)).build());
    return manager;
  }
  @Bean SecurityFilterChain loginSecurity(HttpSecurity http,Settings settings,ClientRegistrationRepository registrations,
      OAuth2AuthorizedClientRepository clients) throws Exception {
    var resolver=new DefaultOAuth2AuthorizationRequestResolver(registrations,"/oauth2/authorization");
    resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
    OAuth2AuthorizationRequestResolver requests=new OAuth2AuthorizationRequestResolver() {
      public OAuth2AuthorizationRequest resolve(HttpServletRequest request){return decorate(request,resolver.resolve(request));}
      public OAuth2AuthorizationRequest resolve(HttpServletRequest request,String id){return decorate(request,resolver.resolve(request,id));}
      OAuth2AuthorizationRequest decorate(HttpServletRequest request,OAuth2AuthorizationRequest original) {
        if(original==null)return null;
        return OAuth2AuthorizationRequest.from(original).state("entra-service."+original.getState()).attributes(attrs->{attrs.put("returnTo",safeReturn(request.getParameter("returnTo")));attrs.put("issued",Instant.now().getEpochSecond());}).build();
      }
    };
    var stored=new HttpSessionOAuth2AuthorizationRequestRepository();
    AuthorizationRequestRepository<OAuth2AuthorizationRequest> requestStore=new AuthorizationRequestRepository<>() {
      public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest r){return stored.loadAuthorizationRequest(r);}
      public void saveAuthorizationRequest(OAuth2AuthorizationRequest a,HttpServletRequest r,HttpServletResponse s){stored.saveAuthorizationRequest(a,r,s);}
      public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest r,HttpServletResponse s) {
        var a=stored.removeAuthorizationRequest(r,s);
        if(a!=null) {
          Number issued=a.getAttribute("issued");
          if(issued==null || Instant.now().getEpochSecond()-issued.longValue()>300)throw new OAuth2AuthenticationException("LOGIN_TRANSACTION_EXPIRED");
          r.setAttribute("returnTo",a.getAttribute("returnTo"));
        }
        return a;
      }
    };
    var exchange=new org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient();exchange.setRestClient(OAuthTransport.create());
    http.csrf(csrf->csrf.ignoringRequestMatchers("/internal/**","/webhooks/**"))
      .authorizeHttpRequests(auth->auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
        .requestMatchers("/health","/ready","/webhooks/**","/oauth2/authorization/**","/login/oauth2/code/**","/internal/**").permitAll()
        .anyRequest().denyAll())
      .exceptionHandling(errors->errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.FORBIDDEN))
        .accessDeniedHandler((request,response,denied)->response.setStatus(HttpServletResponse.SC_FORBIDDEN)))
      .addFilterBefore(new GatewayChannelFilter(settings),AnonymousAuthenticationFilter.class)
      .oauth2Login(login->login.authorizedClientRepository(clients)
        .tokenEndpoint(endpoint->endpoint.accessTokenResponseClient(exchange))
        .authorizationEndpoint(a->a.authorizationRequestResolver(requests).authorizationRequestRepository(requestStore))
        .successHandler((request,response,authentication)-> {
          var token=(OAuth2AuthenticationToken)authentication;var app=settings.app(token.getAuthorizedClientRegistrationId());
          if(!app.tenantId().equalsIgnoreCase(token.getPrincipal().getAttribute("tid")) || token.getPrincipal().getAttribute("oid")==null) {
            request.getSession().invalidate();response.sendError(403);return;
          }
          var session=request.getSession();session.setMaxInactiveInterval(app.idleMinutes()*60);
          session.setAttribute("application",app.id());session.setAttribute("binding",UUID.randomUUID().toString());
          session.setAttribute("csrf",UUID.randomUUID()+"-"+UUID.randomUUID());session.setAttribute("started",System.currentTimeMillis());
          response.sendRedirect(app.publicBaseUrl()+safeReturn((String)request.getAttribute("returnTo")));
        })
        .failureHandler((request,response,failure)-> {
          String[] path=request.getRequestURI().split("/");var app=settings.apps.get(path[path.length-1]);
          if(app==null)response.sendError(401);else response.sendRedirect(app.publicBaseUrl()+"/?auth_error=ENTRA_SIGN_IN_FAILED");
        }))
      .logout(logout->logout.disable())
      .requestCache(cache->cache.disable());
    return http.build();
  }
  static String safeReturn(String value) {
    if(value==null || value.length()>2000 || !value.startsWith("/") || value.startsWith("//")
        || value.chars().anyMatch(c->c<32||c==127||c=='\\'))return "/";
    return value;
  }
}
