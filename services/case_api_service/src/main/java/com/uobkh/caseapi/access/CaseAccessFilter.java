package com.uobkh.caseapi.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.common.ApiException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(10)
public class CaseAccessFilter extends OncePerRequestFilter {
    final CaseAccess access;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.caseapi.live.CaseChangeStore changes;
    public CaseAccessFilter(CaseAccess access){this.access=access;}
    @Override protected boolean shouldNotFilter(HttpServletRequest request){
        String path=org.springframework.web.util.UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return !path.startsWith("/api/v1/internal/") &&
                (request.getMethod().equals("OPTIONS")||!path.startsWith("/api/v1/cases"));
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws IOException,ServletException{
        try{
            String path=org.springframework.web.util.UrlPathHelper.defaultInstance.getPathWithinApplication(request);
            if(path.startsWith("/api/v1/internal/")){
                InternalServiceTrust.requireServiceRequest(request);
                chain.doFilter(request,response);
                return;
            }
            boolean read=Set.of("GET","HEAD").contains(request.getMethod());
            var scope=access.resolve(request.getHeader("Authorization")).reading(read);
            access.verifySession(scope.actor(),request.getHeader("x-session-id"));
            request.setAttribute(CaseAccess.Scope.class.getName(),scope);
            // Capture BEFORE the snapshot reads. A concurrent commit can only cause a conservative reread.
            if(changes!=null && read &&
                    (request.getRequestURI().equals("/api/v1/cases/page") || request.getRequestURI().matches("^/api/v1/cases/[1-9][0-9]*$")))
                response.setHeader("X-Case-Revision",changes.revision(scope));
            chain.doFilter(new HttpServletRequestWrapper(request){
                @Override public String getHeader(String name){
                    if(name.equalsIgnoreCase("X-Actor"))return scope.actor();
                    if(name.equalsIgnoreCase("X-User-Roles"))return scope.all()?"superadmin,sup":"";
                    return super.getHeader(name);
                }
                @Override public Enumeration<String> getHeaders(String name){return Collections.enumeration(List.of(Objects.toString(getHeader(name),"")));}
            },response);
        }catch(ApiException failure){
            response.setStatus(failure.status().value());response.setContentType("application/json");response.setHeader("Cache-Control","no-store");
            new ObjectMapper().writeValue(response.getWriter(),Map.of("code",failure.code(),"message",failure.getMessage()));
        }
    }
}
