package com.workbench.security;

import com.workbench.shared.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.*;
import javax.net.ssl.*;
import org.springframework.stereotype.Component;

/** Trust one configured Kubernetes API/CA; never trust a token-supplied issuer URL. */
@Component
public class KubernetesWorkloads {
  private final Env env;
  private final HttpClient http;
  public record Identity(String subject,String podUid){}
  @org.springframework.beans.factory.annotation.Autowired
  public KubernetesWorkloads(Env env) {
    this.env=env;
    if(!env.get("SERVICE_AUTH_MODE","shared-key").equals("jwt")){http=null;return;}
    try {
      var store=KeyStore.getInstance(KeyStore.getDefaultType());store.load(null);
      try(var input=Files.newInputStream(Path.of(env.get("SERVICE_KUBERNETES_CA_FILE")))) {
        int i=0;for(var certificate:CertificateFactory.getInstance("X.509").generateCertificates(input))store.setCertificateEntry("ca-"+i++,certificate);
        if(i==0)throw new IllegalArgumentException();
      }
      var managers=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());managers.init(store);
      var tls=SSLContext.getInstance("TLS");tls.init(null,managers.getTrustManagers(),null);
      URI target=URI.create(env.get("SERVICE_KUBERNETES_API"));
      if(!"https".equals(target.getScheme())||target.getHost()==null||target.getUserInfo()!=null||!List.of("","/").contains(target.getPath())||target.getQuery()!=null||target.getFragment()!=null
          ||env.get("SERVICE_WORKLOAD_AUDIENCE").isBlank())throw new IllegalArgumentException();
      http=HttpClient.newBuilder().sslContext(tls).connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    }catch(Exception invalid){throw new IllegalStateException("Kubernetes workload trust configuration invalid",invalid);}
  }
  KubernetesWorkloads(Env env,HttpClient http){this.env=env;this.http=http;}
  public Identity review(String token) {
    if(token==null||token.isBlank()||token.length()>16384)throw new ApiException(401,"Workload token required");
    try {
      String reviewer=Files.readString(Path.of(env.get("SERVICE_KUBERNETES_TOKEN_FILE"))).trim();
      var payload=Json.map("apiVersion","authentication.k8s.io/v1","kind","TokenReview","spec",Json.map("token",token,"audiences",List.of(env.get("SERVICE_WORKLOAD_AUDIENCE"))));
      var request=HttpRequest.newBuilder(URI.create(env.get("SERVICE_KUBERNETES_API").replaceAll("/+$","")+"/apis/authentication.k8s.io/v1/tokenreviews"))
          .timeout(Duration.ofSeconds(5)).header("Authorization","Bearer "+reviewer).header("Content-Type","application/json")
          .POST(HttpRequest.BodyPublishers.ofString(Json.encode(payload))).build();
      var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
      byte[] bytes;try(var input=response.body()){bytes=input.readNBytes(32769);}
      if(response.statusCode()!=201&&response.statusCode()!=200||bytes.length>32768)throw new IllegalStateException();
      var status=Json.object(Json.object(Json.decode(new String(bytes,java.nio.charset.StandardCharsets.UTF_8))).get("status"));
      var user=Json.object(status.get("user"));var pods=Json.array(Json.object(user.get("extra")).get("authentication.kubernetes.io/pod-uid"));
      if(!Boolean.TRUE.equals(status.get("authenticated"))||!Json.array(status.get("audiences")).contains(env.get("SERVICE_WORKLOAD_AUDIENCE"))||pods.size()!=1||Json.text(pods.getFirst()).isBlank())throw new ApiException(401,"Authenticated bound workload token required");
      return new Identity(Json.text(user.get("username")),Json.text(pods.getFirst()));
    }catch(ApiException failure){throw failure;}
    catch(InterruptedException failure){Thread.currentThread().interrupt();throw new ApiException(503,"Workload verification unavailable");}
    catch(Exception failure){throw new ApiException(503,"Workload verification unavailable");}
  }
}
