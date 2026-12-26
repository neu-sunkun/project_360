package com.workbench.servicebridge;
import com.workbench.shared.*;import jakarta.servlet.*;import jakarta.servlet.http.*;import java.io.IOException;import java.util.Locale;
import org.springframework.stereotype.Component;import org.springframework.web.filter.OncePerRequestFilter;
@Component public class ServiceAuthentication extends OncePerRequestFilter {
 final ServiceChannel channel;final ServiceTokenVerifier serviceTokens;
 public ServiceAuthentication(ServiceChannel channel,ServiceTokenVerifier serviceTokens){this.channel=channel;this.serviceTokens=serviceTokens;}
 /** Private PIF directory routes take only the platform service JWT; the feature credential is never a substitute. */
 static boolean serviceJwtRoute(String uri){return uri.equals("/internal/pif")||uri.startsWith("/internal/pif/");}
 protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException {
   response.setHeader("Cache-Control","no-store");
   if(java.util.List.of("/health","/ready").contains(request.getRequestURI())){chain.doFilter(request,response);return;}
   try{
     String uri=request.getRequestURI();
     if(serviceJwtRoute(uri)){
       // Raw URI decides the credential; refuse anything the container could normalise onto another route.
       String lower=uri.toLowerCase(Locale.ROOT);
       if(uri.contains("..")||uri.contains(";")||uri.contains("\\")||uri.contains("//")||lower.contains("%2e")||lower.contains("%2f")||lower.contains("%5c"))
         throw new ApiException(400,"Invalid request path");
       request.setAttribute(ServiceTokenVerifier.CALLER,serviceTokens.verifyPifDirectory(request));
     }else{
       var user=channel.authenticate(request);
       if(user==null&&request.getRequestURI().startsWith("/api/"))throw new ApiException(401,"Verified user required");
       request.setAttribute("user",user);
     }
     request.setAttribute("requestId",java.util.UUID.randomUUID().toString());
   }catch(ApiException denied){response.setStatus(denied.status);response.setContentType("application/json");response.getWriter().write(Json.encode(Json.map("error",denied.getMessage())));return;}
   chain.doFilter(request,response);
 }
}
