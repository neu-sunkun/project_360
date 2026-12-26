package com.workbench.entra;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Registration/redirect allowlist. Confidential values are mounted files, never browser settings. */
@Component
public class Settings {
  private final Environment env;
  final Map<String,Application> apps;
  public record Application(String id,String tenantId,String clientId,String clientSecretFile,
      String gatewayKeyFile,String publicBaseUrl,String scope,boolean secureCookie,int idleMinutes,int absoluteHours,boolean directoryRead) {
    String cookieName(){return "ENTRA_"+id.toUpperCase(Locale.ROOT).replace('-','_');}
    // A separate Web callback preserves the existing SPA registration during cutover/rollback.
    String callback(){return publicBaseUrl+"/api/auth/entra/callback/"+id;}
  }
  public Settings(Environment env) {
    this.env=env;
    try {
      var input=new ObjectMapper().readValue(Files.readString(Path.of(get("ENTRA_APPS_FILE","/run/config/entra-apps.json"))),
        new TypeReference<List<Application>>(){});
      var entries=new LinkedHashMap<String,Application>();
      for(var app:input) {
        if(!app.id().matches("[a-z][a-z0-9-]{0,39}") || entries.put(app.id(),app)!=null) throw new IllegalArgumentException();
        UUID.fromString(app.tenantId());UUID.fromString(app.clientId());
        URI base=URI.create(app.publicBaseUrl());
        boolean local=Set.of("localhost","127.0.0.1").contains(base.getHost());
        if(base.getUserInfo()!=null || base.getQuery()!=null || base.getFragment()!=null
            || !(base.getPath().isEmpty()) || app.publicBaseUrl().endsWith("/")
            || !("https".equals(base.getScheme()) || (local && "http".equals(base.getScheme()) && !app.secureCookie()))
            || (!local && !app.secureCookie()) || app.scope()==null || !app.scope().matches("api://[^\\s]+/[^/\\s]+")
            || app.idleMinutes()<1 || app.idleMinutes()>120 || app.absoluteHours()<1 || app.absoluteHours()>24)
          throw new IllegalArgumentException();
        secret(app.clientSecretFile());secret(app.gatewayKeyFile());
      }
      if(entries.isEmpty()||entries.size()>50)throw new IllegalArgumentException();
      apps=Collections.unmodifiableMap(entries);
    } catch(Exception failure){throw new IllegalStateException("Entra application registry is missing or invalid");}
  }
  String get(String key,String fallback){return env.getProperty(key,fallback).trim();}
  boolean flag(String key){return Boolean.parseBoolean(get(key,"false"));}
  int number(String key,int fallback){try{return Integer.parseInt(get(key,""));}catch(Exception e){return fallback;}}
  Application app(String id){var app=apps.get(id);if(app==null)throw new Failure(404,"APPLICATION_NOT_REGISTERED");return app;}
  static String secret(String file){try{String value=Files.readString(Path.of(file)).trim();if(value.length()<16)throw new IllegalArgumentException();return value;}
    catch(Exception failure){throw new IllegalStateException("Required Entra credential file is unavailable");}}
  static final class Failure extends RuntimeException {
    final int status;final String code;
    Failure(int status,String code){super(code);this.status=status;this.code=code;}
  }
}
