package com.workbench.servicebridge;
import com.workbench.shared.*;import jakarta.servlet.*;import jakarta.servlet.http.*;import java.io.IOException;
import org.springframework.stereotype.Component;import org.springframework.web.filter.OncePerRequestFilter;
@Component public class ServiceAuthentication extends OncePerRequestFilter {
 final ServiceChannel channel;public ServiceAuthentication(ServiceChannel channel){this.channel=channel;}
 protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException {
   response.setHeader("Cache-Control","no-store");
   if(java.util.List.of("/health","/ready").contains(request.getRequestURI())){chain.doFilter(request,response);return;}
   try{var user=channel.authenticate(request);
     if(user==null&&request.getRequestURI().startsWith("/api/"))throw new ApiException(401,"Verified user required");
     request.setAttribute("user",user);request.setAttribute("requestId",java.util.UUID.randomUUID().toString());
   }catch(ApiException denied){response.setStatus(denied.status);response.setContentType("application/json");response.getWriter().write(Json.encode(Json.map("error",denied.getMessage())));return;}
   chain.doFilter(request,response);
 }
}
