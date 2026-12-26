package com.workbench.entra;

import jakarta.servlet.http.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.serializer.*;
import org.springframework.http.ResponseCookie;
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession;
import org.springframework.session.web.http.HttpSessionIdResolver;

@Configuration
@EnableRedisHttpSession(redisNamespace="entra:session:v1",maxInactiveIntervalInSeconds=1800)
public class SessionSecurity {
  @Bean HttpSessionIdResolver sessionIdResolver(Settings settings) {
    return new HttpSessionIdResolver() {
      Settings.Application app(HttpServletRequest request) {
        String[] path=request.getRequestURI().split("/");
        return path.length==0?null:settings.apps.get(path[path.length-1]);
      }
      public List<String> resolveSessionIds(HttpServletRequest request) {
        var app=app(request);if(app==null || request.getCookies()==null)return List.of();
        return Arrays.stream(request.getCookies()).filter(c->c.getName().equals(app.cookieName()))
          .map(Cookie::getValue).filter(v->v.matches("[a-zA-Z0-9_-]{20,100}")).limit(1).toList();
      }
      public void setSessionId(HttpServletRequest request,HttpServletResponse response,String id){write(request,response,id,-1);}
      public void expireSession(HttpServletRequest request,HttpServletResponse response){write(request,response,"",0);}
      void write(HttpServletRequest request,HttpServletResponse response,String id,long age) {
        var app=app(request);if(app==null)return;
        response.addHeader("Set-Cookie",ResponseCookie.from(app.cookieName(),id).path("/").httpOnly(true)
          .secure(app.secureCookie()).sameSite("Lax").maxAge(age).build().toString());
      }
    };
  }
  @Bean(name="springSessionDefaultRedisSerializer") RedisSerializer<Object> sessionSerializer(Settings settings) {
    try{return new EncryptedSerializer(Base64.getDecoder().decode(Settings.secret(settings.get("ENTRA_TOKEN_ENCRYPTION_KEY_FILE","")))) ;}
    catch(Exception failure){throw new IllegalStateException("Entra token encryption key must be a mounted base64 256-bit key");}
  }
  static final class EncryptedSerializer implements RedisSerializer<Object> {
    private final SecretKeySpec key;
    private final JdkSerializationRedisSerializer delegate=new JdkSerializationRedisSerializer();
    EncryptedSerializer(byte[] bytes){if(bytes.length!=32)throw new IllegalArgumentException();key=new SecretKeySpec(bytes,"AES");}
    public byte[] serialize(Object value) {
      if(value==null)return new byte[0];
      try {
        byte[] iv=new byte[12];new SecureRandom().nextBytes(iv);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,iv));
        byte[] encrypted=cipher.doFinal(delegate.serialize(value));byte[] result=new byte[13+encrypted.length];
        result[0]=1;System.arraycopy(iv,0,result,1,12);System.arraycopy(encrypted,0,result,13,encrypted.length);return result;
      }catch(Exception failure){throw new SerializationException("Entra session encryption failed");}
    }
    public Object deserialize(byte[] bytes) {
      if(bytes==null||bytes.length==0)return null;
      try {
        if(bytes.length<29||bytes.length>4_000_000||bytes[0]!=1)throw new IllegalArgumentException();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Arrays.copyOfRange(bytes,1,13)));
        return delegate.deserialize(cipher.doFinal(Arrays.copyOfRange(bytes,13,bytes.length)));
      }catch(Exception failure){throw new SerializationException("Entra session verification failed");}
    }
  }
}
