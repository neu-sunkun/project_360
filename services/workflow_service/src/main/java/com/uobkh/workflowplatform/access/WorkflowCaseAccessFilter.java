package com.uobkh.workflowplatform.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;
import org.flowable.engine.TaskService;
import org.flowable.engine.HistoryService;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component @Order(11)
public class WorkflowCaseAccessFilter extends OncePerRequestFilter{
    static final String VISIBLE_TASK_PROCESS = WorkflowCaseAccessFilter.class.getName() + ".visibleTaskProcess";
    private static final Pattern OPERATIONS_READ_PATH = Pattern.compile(
            "^/api/v1/(?:process-instances|incidents(?:/[^/]+)?|dead-letter-jobs)/?$");
    private static final Pattern EXECUTION_PATH = Pattern.compile("^/api/v1/process-instances/([^/]+)(?:/.*)?$");
    private static final Pattern RUN_READ_PATH = Pattern.compile(
            "^/api/v1/process-instances/[^/]+(?:/(?:history|timeline|diagram|incidents))?/?$");
    private static final Pattern RESTART_PATH = Pattern.compile("^/api/v1/process-instances/failures/[^/]+/restart/?$");
    private static final Pattern TASK_PATH = Pattern.compile("^/api/v1/tasks/([^/]+)(?:/.*)?$");
    private static final Pattern CASE_VERSION_PATH = Pattern.compile(
            "^/api/v1/process-instances/[^/]+/workflow-versions/[^/]+/[^/]+/?$");
    final WorkbenchRbac rbac;final WorkflowCaseAccess access;final TaskService tasks;final HistoryService history;
    public WorkflowCaseAccessFilter(WorkbenchRbac rbac,WorkflowCaseAccess access,TaskService tasks,HistoryService history){this.rbac=rbac;this.access=access;this.tasks=tasks;this.history=history;}
    @Override protected boolean shouldNotFilter(HttpServletRequest r){
        String path = org.springframework.web.util.UrlPathHelper.defaultInstance.getPathWithinApplication(r);
        boolean read = r.getMethod().equals("GET") || r.getMethod().equals("HEAD");
        if (read && OPERATIONS_READ_PATH.matcher(path).matches()) return false;
        if (r.getMethod().equals("OPTIONS") || isRecoveryRestart(r, path)) return true;
        return !path.startsWith("/api/v1/tasks") && !EXECUTION_PATH.matcher(path).matches();
    }

    public static boolean isRecoveryRestart(HttpServletRequest request, String path) {
        return request.getMethod().equals("POST") && RESTART_PATH.matcher(path).matches();
    }
    @Override protected void doFilterInternal(HttpServletRequest r,HttpServletResponse s,FilterChain chain)throws IOException,ServletException{
        try{
            String path=org.springframework.web.util.UrlPathHelper.defaultInstance.getPathWithinApplication(r);
            boolean read=r.getMethod().equals("GET")||r.getMethod().equals("HEAD");
            if (read && OPERATIONS_READ_PATH.matcher(path).matches()) {
                String bearer = r.getHeader("Authorization");
                var context = bearer != null && bearer.startsWith("Bearer ")
                        && bearer.length() <= 32768 && !bearer.substring(7).isBlank() ? rbac.identity(bearer) : null;
                if (context == null || (!context.admin() && !context.superadmin())) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "EXECUTION_OPERATIONS_FORBIDDEN",
                            "An administrator role is required to view workflow operations");
                }
                String session = r.getHeader("X-Session-Id");
                if (session == null || session.isBlank() || !rbac.caseSession(context.actor(), session).valid()) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "WORKFLOW_SESSION_REQUIRED",
                            "An active Workbench session is required");
                }
                chain.doFilter(r, s);
                return;
            }
            Object verified=r.getAttribute(DelegationEntraTokens.Identity.class.getName());
            var identity = verified instanceof DelegationEntraTokens.Identity value ? value : null;
            if(identity == null)throw new ApiException(HttpStatus.UNAUTHORIZED,"WORKFLOW_IDENTITY_REQUIRED","A verified Workbench identity is required");
            String process=r.getParameter("processInstanceId");
            var execution=EXECUTION_PATH.matcher(path);
            if(execution.matches())process=execution.group(1);
            var task=TASK_PATH.matcher(path);
            boolean taskDetail=task.matches()&&!task.group(1).equals("case-page");
            if(taskDetail){var item=tasks.createTaskQuery().taskId(task.group(1)).singleResult();if(item!=null)process=item.getProcessInstanceId();else{
                var historic=history.createHistoricTaskInstanceQuery().taskId(task.group(1)).singleResult();
                if(historic==null)throw new ApiException(HttpStatus.NOT_FOUND,"TASK_NOT_FOUND","Task not found");
                process=historic.getProcessInstanceId();
            }}
            if (taskDetail && !read && (process == null || process.isBlank())) {
                throw new ApiException(HttpStatus.NOT_FOUND, "TASK_NOT_FOUND", "Task not found");
            }
            if (read && CASE_VERSION_PATH.matcher(path).matches()) {
                access.requireVisibleCase(process, r);
            } else if(process!=null&&!process.isBlank()){
                String actor=identity.actor();
                String taskPath=taskDetail?"/api/v1/tasks/"+task.group(1):"";
                boolean taskList = path.equals("/api/v1/tasks") || path.equals("/api/v1/tasks/");
                boolean permitted=read&&!taskDetail ? (taskList || RUN_READ_PATH.matcher(path).matches()
                            ? access.canViewRun(process, actor) : access.canView(process, actor))
                        : access.canAct(process,actor)
                        || (taskDetail&&read&&path.equals(taskPath)&&access.hasRequestTypeReadGrant(process,actor))
                        || (taskDetail&&r.getMethod().equals("PUT")&&path.equals(taskPath+"/assignee")
                                &&access.hasRequestTypeReassignGrant(process,actor));
                if(!permitted)throw new ApiException(HttpStatus.NOT_FOUND,task.matches()?"TASK_NOT_FOUND":"PROCESS_NOT_FOUND",task.matches()?"Task not found":"Execution not found");
                if (read && taskList) r.setAttribute(VISIBLE_TASK_PROCESS, process);
            }
            chain.doFilter(r,s);
        }catch(ApiException failure){s.setStatus(failure.getStatus().value());s.setContentType("application/json");s.setHeader("Cache-Control","no-store");new ObjectMapper().writeValue(s.getWriter(),Map.of("code",failure.getCode(),"message",failure.getMessage()));}
    }
}
