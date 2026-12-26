package com.uobkh.workflowplatform.delegation;

import com.uobkh.workflowplatform.access.WorkflowCaseAccessFilter;
import com.uobkh.workflowplatform.common.api.ApiException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

/** Authenticate personal delegation reads/writes and task commands, without changing unrelated APIs. */
@Component
@Order(10)
public class DelegationEntraFilter extends OncePerRequestFilter {
    private final DelegationEntraTokens tokens;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.WorkbenchRbac rbac;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.ServiceJwt serviceJwt;
    public DelegationEntraFilter(DelegationEntraTokens tokens) { this.tokens = tokens; }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return request.getMethod().equals("OPTIONS")
                || !(path.equals("/api/v1/changes")||path.startsWith("/api/v1/delegation")
                ||path.equals("/api/v1/workflow-task-roles")||path.startsWith("/api/v1/approval-groups")||path.startsWith("/api/v1/tasks")
                ||path.matches("/api/v1/process-instances/[^/]+(?:/.*)?")&&!WorkflowCaseAccessFilter.isRecoveryRestart(request,path));
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        DelegationEntraTokens.Identity identity;
        try {
            identity = tokens.verify(request.getHeader("Authorization"));
            if(serviceJwt!=null&&serviceJwt.enabled()) {
                String session=request.getHeader("x-session-id");
                if(session==null||session.isBlank()||rbac==null||!rbac.caseSession(identity.actor(),session).valid())
                    throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN,"WORKFLOW_SESSION_REQUIRED","An active Workbench session is required");
            }
        }
        catch (ApiException error) {
            response.setStatus(error.getStatus().value());
            response.setContentType("application/json");
            response.setHeader("Cache-Control", "no-store");
            if (error.getStatus().value() == 401) response.setHeader("WWW-Authenticate", "Bearer");
            response.getWriter().write("{\"code\":\"" + error.getCode() + "\",\"message\":\"" + error.getMessage() + "\"}");
            return;
        }
        request.setAttribute(DelegationEntraTokens.Identity.class.getName(), identity);
        Map<String, String> trusted = Map.of("x-actor", identity.actor(), "x-user-roles", identity.roles(), "x-auth-provider", "entra", "x-delegation-key", "");
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override public String getHeader(String name) { return trusted.getOrDefault(name.toLowerCase(Locale.ROOT), super.getHeader(name)); }
            @Override public Enumeration<String> getHeaders(String name) { return trusted.containsKey(name.toLowerCase(Locale.ROOT)) ? Collections.enumeration(List.of(getHeader(name))) : super.getHeaders(name); }
        }, response);
    }
}
