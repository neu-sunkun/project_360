package com.uobkh.workflowplatform.delegation;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import static com.uobkh.workflowplatform.delegation.DelegationModels.*;
import com.uobkh.workflowplatform.delegation.DelegationModels.Period;
import static com.uobkh.workflowplatform.delegation.DelegationAuthorization.error;

@RestController
@RequestMapping("/api/v1/delegation")
public class DelegationController {
    final DelegationService service;
    final DelegationRepository repo;
    final DelegationAuthorization auth;
    final DelegationVisibility visibility;
    public DelegationController(DelegationService service,DelegationRepository repo,DelegationAuthorization auth,DelegationVisibility visibility){this.service=service;this.repo=repo;this.auth=auth;this.visibility=visibility;}
    String actor(HttpServletRequest r){return auth.require(r.getHeader("X-Delegation-Key"),r.getHeader("X-Actor"));}
    String roles(HttpServletRequest r){return r.getHeader("X-User-Roles");}
    String owner(HttpServletRequest r,String subject){return visibility.readOwner(actor(r),subject,roles(r));}
    static String trace(HttpServletRequest r){Object value=r.getAttribute("traceId");return value==null?null:value.toString();}
    static void page(int page,int size){if(page<0||page>100000||size<1||size>100)throw error(HttpStatus.BAD_REQUEST,"DELEGATION_PAGE_INVALID","Use a page of 1 to 100 records");}
    @GetMapping("/metadata") public Object metadata(HttpServletRequest r,@RequestParam(required=false)String ownerId){String selected=owner(r,ownerId);return selected.equals(actor(r))?service.metadata(selected,roles(r)):Map.of("profile",service.directory.profile(selected),"eligible",false,"groups",List.of(),"supervisor",false,"timezone",ZONE.toString());}
    @GetMapping("/users") public Object users(HttpServletRequest r,@RequestParam(defaultValue="")String search,@RequestParam(required=false)String cursor){return visibility.users(actor(r),roles(r),search,cursor);}
    @GetMapping("/candidates") public Object candidates(HttpServletRequest r,@RequestParam UUID groupId,@RequestParam(required=false)String ownerId,@RequestParam(defaultValue="")String search,@RequestParam(required=false)String cursor,
            @RequestParam(required=false)LocalDate fromDate,@RequestParam(required=false)LocalDate toDate,
            @RequestParam(required=false)Instant startsAt,@RequestParam(required=false)Instant endsAt){
        var result=service.candidates(actor(r),DelegationVisibility.own(actor(r),ownerId),groupId,search,cursor);
        if(startsAt!=null||endsAt!=null){
            if(startsAt==null||endsAt==null||!startsAt.isBefore(endsAt))throw error(HttpStatus.BAD_REQUEST,"DELEGATION_DATES_INVALID","Enter valid start and end times");
            return new com.uobkh.workflowplatform.directory.UserDirectory.ProfilePage(result.items().stream().filter(p->!repo.overlaps(p.id(),startsAt,endsAt,null)).toList(),result.nextCursor());
        }
        if(fromDate!=null&&toDate!=null){if(fromDate.isAfter(toDate))throw error(HttpStatus.BAD_REQUEST,"DELEGATION_DATES_INVALID","Enter From and To dates in order");
            return new com.uobkh.workflowplatform.directory.UserDirectory.ProfilePage(result.items().stream().filter(p->!repo.overlaps(p.id(),fromDate,toDate,null)).toList(),result.nextCursor());}
        return result;
    }
    @GetMapping("/periods") public Object periods(HttpServletRequest r,@RequestParam(required=false)String ownerId,
            @RequestParam(defaultValue="false")boolean department,@ModelAttribute PeriodFilter filter,
            @RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="25")int size){
        page(page,size);
        if(size>25)throw error(HttpStatus.BAD_REQUEST,"DELEGATION_PAGE_INVALID","Use at most 25 periods per page");
        if(filter.fromDate()!=null&&filter.toDate()!=null&&filter.fromDate().isAfter(filter.toDate()))
            throw error(HttpStatus.BAD_REQUEST,"DELEGATION_FILTER_INVALID","Period From must be on or before To");
        if(filter.status()!=null&&!filter.status().isBlank()&&!Set.of("ACTIVE","SCHEDULED","ENDED","CANCELLED").contains(filter.status())
                || filter.search()!=null&&filter.search().length()>200)
            throw error(HttpStatus.BAD_REQUEST,"DELEGATION_FILTER_INVALID","Enter a valid period status and a name of at most 200 characters");
        if(department){
            if(ownerId!=null&&!ownerId.isBlank())throw error(HttpStatus.BAD_REQUEST,"DELEGATION_FILTER_INVALID","Use the department name search instead of selecting an owner");
            String viewer=actor(r);
            return repo.departmentPeriods(visibility.departmentOwners(viewer),filter,page,size);
        }
        return repo.periods(owner(r,ownerId),filter,page,size);
    }
    @GetMapping("/department-periods") public Object departmentPeriods(HttpServletRequest r,@ModelAttribute PeriodFilter filter,
            @RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="25")int size){
        return periods(r,null,true,filter,page,size);
    }
    @GetMapping("/covering") public Object covering(HttpServletRequest r,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="25")int size){page(page,size);String viewer=actor(r);var result=repo.covering(viewer,visibility.owners(viewer,roles(r)),page,size);
        return new Page<>(result.items().stream().map(p->new Period(p.id(),p.ownerId(),p.ownerName(),p.fromDate(),p.toDate(),p.cancelled(),p.revision(),p.status(),p.createdAt(),p.updatedAt(),p.covers().stream().filter(c->viewer.equals(c.delegateId())).toList(),p.startsAt(),p.endsAt(),p.allDay())).toList(),result.totalElements(),page,size);}
    @PostMapping("/periods") public Object create(HttpServletRequest r,@RequestParam(required=false)String ownerId,@RequestBody SavePeriod input){return service.save(actor(r),DelegationVisibility.own(actor(r),ownerId),roles(r),null,input,trace(r));}
    @PutMapping("/periods/{id}") public Object update(HttpServletRequest r,@PathVariable UUID id,@RequestParam(required=false)String ownerId,@RequestBody SavePeriod input){return service.save(actor(r),DelegationVisibility.own(actor(r),ownerId),roles(r),id,input,trace(r));}
    @PostMapping("/periods/{id}/cancel") public Object cancel(HttpServletRequest r,@PathVariable UUID id,@RequestBody CancelPeriod input){return service.cancel(actor(r),roles(r),id,input,trace(r));}
    @GetMapping("/attention") public Object attention(HttpServletRequest r,@RequestParam(required=false)String ownerId){
        String owner=owner(r,ownerId);
return repo.jdbc().queryForList("SELECT task_id AS \"taskId\",task_name AS \"taskName\",period_id AS \"periodId\",process_instance_id AS \"processInstanceId\",business_key AS \"businessKey\",status FROM application.delegation_task_transfer WHERE original_assignee=? AND status='NEEDS_ATTENTION' ORDER BY updated_at DESC LIMIT 100",owner);
    }
    @GetMapping("/audit") public Object audit(HttpServletRequest r,@ModelAttribute AuditFilter filter,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="25")int size){
        page(page,size);actor(r);validateFilter(filter);return repo.scopedPendingAuditPage(auditOwners(r,filter),filter,page,size);
    }
    @GetMapping(value="/audit/export",produces="text/csv") public ResponseEntity<String> export(HttpServletRequest r,@ModelAttribute AuditFilter filter){
        actor(r);validateFilter(filter);Page<Audit> result=repo.scopedPendingAuditPage(auditOwners(r,filter),filter,0,5000);
        if(result.totalElements()>5000)throw error(HttpStatus.BAD_REQUEST,"DELEGATION_EXPORT_LIMIT","Narrow the audit filters to export at most 5,000 events");
        StringBuilder csv=new StringBuilder("Event ID,Occurred at UTC,Actor ID,Actor name,Original user ID,Original user name,Delegate ID,Delegate name,Period ID,Rule ID,Action,Status,Task ID,Task name,Execution ID,Root execution ID,Business key,Trace ID,Reason,Summary,Before values,After values,Execution origin,Case number\r\n");
        for(Audit a:result.items())csv.append(Arrays.asList(a.eventId(),a.occurredAt(),a.actorId(),a.actorName(),a.ownerId(),a.ownerName(),a.delegateId(),a.delegateName(),a.periodId(),a.ruleId(),a.action(),a.outcome(),a.taskId(),a.taskName(),a.processInstanceId(),a.rootProcessInstanceId(),a.businessKey(),a.traceId(),a.reason(),a.summary(),repo.json(a.beforeValues()),repo.json(a.afterValues()),a.executionOrigin(),a.caseNumber()).stream().map(DelegationController::cell).collect(Collectors.joining(","))).append("\r\n");
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=delegation-audit.csv").body(csv.toString());
    }
    static String cell(Object value){String s=Objects.toString(value,"");String trimmed=s.stripLeading();if((!trimmed.isEmpty()&&"=+-@".indexOf(trimmed.charAt(0))>=0)||s.startsWith("\t")||s.startsWith("\r"))s="'"+s;return "\""+s.replace("\"","\"\"")+"\"";}
    Set<String> auditOwners(HttpServletRequest r,AuditFilter filter){
        if(filter.ownerId()!=null&&!filter.ownerId().isBlank())return Set.of(owner(r,filter.ownerId()));
        return visibility.owners(actor(r),roles(r));
    }
    static void validateFilter(AuditFilter f){
        if(f.fromDate()!=null&&f.toDate()!=null&&f.fromDate().isAfter(f.toDate()))throw error(HttpStatus.BAD_REQUEST,"DELEGATION_FILTER_INVALID","Audit From must be on or before To");
        for(String s:Arrays.asList(f.ownerId(),f.delegateId(),f.taskId(),f.processInstanceId(),f.businessKey(),f.action(),f.outcome(),f.search()))if(s!=null&&s.length()>255)throw error(HttpStatus.BAD_REQUEST,"DELEGATION_FILTER_INVALID","An audit filter is too long");
    }
}
