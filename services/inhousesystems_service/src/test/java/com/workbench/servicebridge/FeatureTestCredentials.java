package com.workbench.servicebridge;

import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.nio.file.*;
import java.util.*;
import org.springframework.core.env.*;
import org.springframework.mock.web.MockHttpServletRequest;

/** Synthetic keys only; no runtime credentials or live databases. */
public final class FeatureTestCredentials {
  public final Map<String,ECKey> keys=new LinkedHashMap<>();
  private final Path root;
  public FeatureTestCredentials(Path root) throws Exception {
    this.root=root;Files.createDirectories(root);
    var publicKeys=new LinkedHashMap<String,Object>();
    for(String id:List.of("gateway","client360","mastersearch","inhousesystems","export","pif-service")){
      var key=new ECKeyGenerator(Curve.P_256).keyID(id).generate();keys.put(id,key);
      Files.writeString(root.resolve(id+".jwk"),key.toJSONString());publicKeys.put(id,key.toPublicJWK().toJSONObject());
    }
    Files.writeString(root.resolve("trust.json"),Json.encode(publicKeys));
  }
  /** Adds a synthetic public entry to the trust registry, keeping its private key for signing. */
  public ECKey trust(String id) throws Exception {
    var key=new ECKeyGenerator(Curve.P_256).keyID(id).generate();keys.put(id,key);
    Files.writeString(root.resolve(id+".jwk"),key.toJSONString());
    var trust=Json.object(Json.decode(Files.readString(root.resolve("trust.json"))));trust.put(id,key.toPublicJWK().toJSONObject());
    Files.writeString(root.resolve("trust.json"),Json.encode(trust));return key;
  }
  public void untrust(String id) throws Exception {
    var trust=Json.object(Json.decode(Files.readString(root.resolve("trust.json"))));trust.remove(id);
    Files.writeString(root.resolve("trust.json"),Json.encode(trust));
  }
  public Map<String,Object> settings(String id,Map<String,Object> extra) {
    var settings=new HashMap<String,Object>(extra);
    settings.put("FEATURE_SERVICE_ID",id);
    settings.put("FEATURE_SIGNING_KEY_FILE",root.resolve(id+".jwk").toString());
    settings.put("FEATURE_TRUST_FILE",root.resolve("trust.json").toString());
    return settings;
  }
  public Env env(String id,Map<String,Object> extra) {
    var settings=settings(id,extra);var env=new StandardEnvironment();env.getPropertySources().addFirst(new MapPropertySource("fixture",settings));return new Env(env);
  }
  public ServiceChannel channel(String id){return new ServiceChannel(env(id,Map.of()));}
  public MockHttpServletRequest request(String sender,String receiver,String method,String target,User user){
    var r=new MockHttpServletRequest(method,target.split("\\?",2)[0]);
    if(target.contains("?"))r.setQueryString(target.split("\\?",2)[1]);
    r.addHeader(ServiceChannel.AUTHORIZATION,"Bearer "+channel(sender).token(receiver,method,target,user));return r;
  }
}
