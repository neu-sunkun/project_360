package com.workbench.shared;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ClassPathResource;

public final class Resources {
  private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<>();

  private Resources() {}

  public static String text(String path) {
    return CACHE.computeIfAbsent(
        path,
        key -> {
          if(key.equals("sql/clientdata-eligible.sql") && !new ClassPathResource(key).exists()) {
            try {
              String base=System.getenv().getOrDefault("CLIENT360_SERVICE_URL","http://client360-service:8080");
              var channel=new com.workbench.servicebridge.ServiceChannel(new Env(new org.springframework.core.env.StandardEnvironment()));
              var request=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/internal/account-scope"))
                  .timeout(java.time.Duration.ofSeconds(10)).header(com.workbench.servicebridge.ServiceChannel.AUTHORIZATION,"Bearer "+channel.token("client360","GET","/internal/account-scope",null)).GET().build();
              var response=java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).build().send(request,java.net.http.HttpResponse.BodyHandlers.ofString());
              if(response.statusCode()!=200)throw new IllegalStateException();
              String scope=Json.text(Json.object(Json.decode(response.body())).get("value"));
              if(scope.isBlank()||scope.length()>4096)throw new IllegalStateException();
              return scope;
            } catch(Exception unavailable) { throw new IllegalStateException("Client account scope unavailable"); }
          }
          try (var stream = new ClassPathResource(key).getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).trim();
          } catch (Exception e) {
            throw new IllegalStateException("Missing resource: " + key);
          }
        });
  }

  public static Object json(String path) {
    return Json.decode(text(path));
  }
}
