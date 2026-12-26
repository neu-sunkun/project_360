package com.uobkh.workflowplatform.delegation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.context.ApplicationEventPublisher;
import org.flowable.engine.TaskService;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.sql.*;
import java.sql.Date;
import java.time.*;
import java.util.*;
import static com.uobkh.workflowplatform.delegation.DelegationModels.*;
import com.uobkh.workflowplatform.delegation.DelegationModels.Period;

@Repository
public class DelegationRepository {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.live.WorkflowChanges changes;
    static final String AUDIT_DAY="(occurred_at AT TIME ZONE 'Asia/Singapore')::date";
    static final String STATUS_PRIORITY="CASE outcome WHEN 'ACTIVE' THEN 0 WHEN 'NEEDS_ATTENTION' THEN 1 WHEN 'SUCCEEDED' THEN 2 "+
            "WHEN 'RETURNED' THEN 3 WHEN 'SUPERSEDED' THEN 4 WHEN 'APPROVED' THEN 5 WHEN 'REJECTED' THEN 6 "+
            "WHEN 'REVIEWED' THEN 7 WHEN 'CLOSED' THEN 8 WHEN 'SKIPPED' THEN 9 ELSE 10 END";
    final JdbcTemplate jdbc;
    final ObjectMapper json;
    final Clock clock;
    final DelegationExecutionContext executionContext;
    final ApplicationEventPublisher events;
    final TaskService tasks;
    public record WorkQueued() { }
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.caseinteraction.CaseInteractionOutbox participants;

    public DelegationRepository(JdbcTemplate jdbc, ObjectMapper json, Clock clock,DelegationExecutionContext executionContext,ApplicationEventPublisher events,TaskService tasks) { this.jdbc=jdbc;this.json=json;this.clock=clock;this.executionContext=executionContext;this.events=events;this.tasks=tasks; }
    JdbcTemplate jdbc() { return jdbc; }
    DelegationExecutionContext executionContext() { return executionContext; }
    Clock clock() { return clock; }
    Timestamp now() { return Timestamp.from(clock.instant()); }
    public void lockOwner(String owner) {
        jdbc.update("INSERT INTO application.delegation_user_lock(owner_id) VALUES (?) ON CONFLICT DO NOTHING",owner);
        jdbc.queryForObject("SELECT owner_id FROM application.delegation_user_lock WHERE owner_id=? FOR UPDATE",String.class,owner);
    }
    public Optional<Period> find(UUID id) {
        return jdbc.query("SELECT * FROM application.unavailable_period WHERE id=?",(rs,n)->period(rs),id).stream().findFirst();
    }
    Period period(ResultSet rs) throws SQLException {
        return period(rs,rules(rs.getObject("id",UUID.class)),clock.instant());
    }
    Period period(ResultSet rs,List<Rule> covers,Instant at) throws SQLException {
        UUID id=rs.getObject("id",UUID.class); LocalDate from=rs.getDate("from_date").toLocalDate(),to=rs.getDate("to_date").toLocalDate();
        boolean cancelled=rs.getBoolean("cancelled");
        return new Period(id,rs.getString("owner_id"),rs.getString("owner_name"),from,to,cancelled,rs.getLong("revision"),
                status(rs.getTimestamp("starts_at").toInstant(),rs.getTimestamp("ends_at").toInstant(),cancelled,at),rs.getTimestamp("created_at").toInstant(),rs.getTimestamp("updated_at").toInstant(),covers,
                rs.getTimestamp("starts_at").toInstant(),rs.getTimestamp("ends_at").toInstant(),rs.getBoolean("all_day"));
    }
    public List<Rule> rules(UUID period) {
        return jdbc.query("SELECT * FROM application.delegation_rule WHERE period_id=? AND retired=FALSE ORDER BY group_name,id",(rs,n)->rule(rs),period);
    }
    Rule rule(ResultSet rs) throws SQLException {
        return new Rule(rs.getObject("id",UUID.class),rs.getObject("period_id",UUID.class),rs.getString("owner_id"),
                rs.getString("delegate_id"),rs.getString("delegate_name"),rs.getObject("group_id",UUID.class),rs.getString("group_name"),
                rs.getString("country"),rs.getString("department"),rs.getBoolean("retired"),rs.getLong("revision"),rs.getString("department_override_actor"));
    }
    public Optional<Rule> rule(UUID id) { return jdbc.query("SELECT * FROM application.delegation_rule WHERE id=?",(rs,n)->rule(rs),id).stream().findFirst(); }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Period> periods(String owner,int page,int size) {
        return periods(owner,new PeriodFilter(null,null,null,null),page,size);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Period> periods(String owner,PeriodFilter filter,int page,int size) {
        return periodPage("p.owner_id=?",List.of(owner),filter,page,size);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Period> departmentPeriods(Set<String> owners,PeriodFilter filter,int page,int size) {
        if(owners.isEmpty())return new Page<>(List.of(),0,page,size);
        return periodPage("p.owner_id IN (SELECT jsonb_array_elements_text(?::jsonb))",List.of(json(owners)),filter,page,size);
    }
    private Page<Period> periodPage(String scope,List<Object> scopeArgs,PeriodFilter filter,int page,int size) {
        Instant at=clock.instant();
        List<Object> args=new ArrayList<>(List.of(Timestamp.from(at),Timestamp.from(at)));args.addAll(scopeArgs);
        StringBuilder where=new StringBuilder(" WHERE ").append(scope);
        // Inclusive Singapore calendar-date search, with the stored interval end remaining exclusive.
        if(filter.fromDate()!=null){where.append(" AND p.ends_at>?");args.add(Timestamp.from(filter.fromDate().atStartOfDay(ZONE).toInstant()));}
        if(filter.toDate()!=null){where.append(" AND p.starts_at<?");args.add(Timestamp.from(filter.toDate().plusDays(1).atStartOfDay(ZONE).toInstant()));}
        if(filter.search()!=null&&!filter.search().isBlank()){
            where.append(" AND LOWER(p.owner_name) LIKE ? ESCAPE '!'");
            args.add("%"+filter.search().strip().toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%");
        }
        String source=" FROM (SELECT p.*,CASE WHEN p.cancelled THEN 'CANCELLED' WHEN p.starts_at>? THEN 'SCHEDULED' "+
                "WHEN p.ends_at<=? THEN 'ENDED' ELSE 'ACTIVE' END AS period_status FROM application.unavailable_period p"+where+") selected WHERE TRUE";
        if(filter.status()!=null&&!filter.status().isBlank()){source+=" AND period_status=?";args.add(filter.status());}
        long count=jdbc.queryForObject("SELECT COUNT(*)"+source,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        List<Period> rows=jdbc.query("SELECT *"+source+" ORDER BY CASE period_status WHEN 'ACTIVE' THEN 0 WHEN 'SCHEDULED' THEN 1 WHEN 'ENDED' THEN 2 ELSE 3 END, "+
                "LOWER(owner_name),owner_name,ends_at DESC,starts_at DESC,id LIMIT ? OFFSET ?",(rs,n)->period(rs,List.of(),at),args.toArray());
        return new Page<>(attachRules(rows),count,page,size);
    }
    private List<Period> attachRules(List<Period> rows) {
        if(rows.isEmpty())return rows;
        Map<UUID,List<Rule>> covers=new HashMap<>();
        jdbc.query("SELECT * FROM application.delegation_rule WHERE retired=FALSE AND period_id IN "+
                "(SELECT value::uuid FROM jsonb_array_elements_text(?::jsonb)) ORDER BY group_name,id",(rs,n)->rule(rs),
                json(rows.stream().map(Period::id).toList())).forEach(rule->covers.computeIfAbsent(rule.periodId(),key->new ArrayList<>()).add(rule));
        return rows.stream().map(p->new Period(p.id(),p.ownerId(),p.ownerName(),p.fromDate(),p.toDate(),p.cancelled(),p.revision(),p.status(),p.createdAt(),p.updatedAt(),
                covers.getOrDefault(p.id(),List.of()),p.startsAt(),p.endsAt(),p.allDay())).toList();
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Period> covering(String delegate,int page,int size) {
        return covering(delegate,null,page,size);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Period> covering(String delegate,Set<String> owners,int page,int size) {
        String where=" WHERE EXISTS(SELECT 1 FROM application.delegation_rule r WHERE r.period_id=p.id AND r.delegate_id=? AND r.retired=FALSE)";
        List<Object> args=new ArrayList<>();args.add(delegate);
        if(owners!=null){where+=" AND p.owner_id IN (SELECT jsonb_array_elements_text(?::jsonb))";args.add(json(owners));}
        long count=jdbc.queryForObject("SELECT COUNT(*) FROM application.unavailable_period p"+where,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        Instant at=clock.instant();
        return new Page<>(attachRules(jdbc.query("SELECT p.* FROM application.unavailable_period p"+where+" ORDER BY p.from_date DESC,p.id DESC LIMIT ? OFFSET ?",
                (rs,n)->period(rs,List.of(),at),args.toArray())),count,page,size);
    }
    public boolean overlaps(String owner,LocalDate from,LocalDate to,UUID except) {
        return overlaps(owner,from.atStartOfDay(ZONE).toInstant(),to.plusDays(1).atStartOfDay(ZONE).toInstant(),except);
    }
    public boolean overlaps(String owner,Instant from,Instant to,UUID except) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM application.unavailable_period WHERE owner_id=? AND cancelled=FALSE AND starts_at<? AND ends_at>? AND id<>?",
                Long.class,owner,Timestamp.from(to),Timestamp.from(from),except==null?new UUID(0,0):except)>0;
    }
    public boolean coveringDuring(String user,LocalDate from,LocalDate to,UUID except) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_rule r JOIN application.unavailable_period p ON p.id=r.period_id WHERE r.delegate_id=? AND r.retired=FALSE AND p.cancelled=FALSE AND p.from_date<=? AND p.to_date>=? AND p.id<>?",
                Long.class,user,Date.valueOf(to),Date.valueOf(from),except==null?new UUID(0,0):except)>0;
    }
    public List<Rule> activeRules(String owner) {
        return jdbc.query("SELECT r.* FROM application.delegation_rule r JOIN application.unavailable_period p ON p.id=r.period_id WHERE r.owner_id=? AND r.retired=FALSE AND p.cancelled=FALSE AND p.starts_at<=? AND p.ends_at>? ORDER BY r.id",(rs,n)->rule(rs),owner,now(),now());
    }
    public UUID insertPeriod(String owner,String name,SavePeriod input) {
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO application.unavailable_period(id,owner_id,owner_name,from_date,to_date,starts_at,ends_at,all_day,next_scan_at,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                id,owner,name,Date.valueOf(input.fromDate()),Date.valueOf(input.toDate()),Timestamp.from(input.startsAt()),Timestamp.from(input.endsAt()),input.allDay(),now(),now(),now());return id;
    }
    public boolean updatePeriod(Period previous, SavePeriod input,boolean cancel) {
        return jdbc.update("UPDATE application.unavailable_period SET from_date=?,to_date=?,starts_at=?,ends_at=?,all_day=?,cancelled=?,revision=revision+1,next_scan_at=?,scan_offset=0,updated_at=?,lifecycle='SCHEDULED' WHERE id=? AND revision=? AND cancelled=FALSE",
                Date.valueOf(input.fromDate()),Date.valueOf(input.toDate()),Timestamp.from(input.startsAt()),Timestamp.from(input.endsAt()),input.allDay(),cancel,now(),now(),previous.id(),previous.revision())==1;
    }
    public void replaceRules(UUID period,List<Rule> rules) {
        jdbc.update("UPDATE application.delegation_rule SET retired=TRUE WHERE period_id=? AND retired=FALSE",period);
        for(Rule r:rules)jdbc.update("INSERT INTO application.delegation_rule(id,period_id,owner_id,delegate_id,delegate_name,group_id,group_name,country,department,revision,department_override_actor) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                r.id(),period,r.ownerId(),r.delegateId(),r.delegateName(),r.groupId(),r.groupName(),r.country(),r.department(),r.revision(),r.departmentOverrideActor());
    }
    public Optional<Transfer> transfer(String task) {
        return jdbc.query("SELECT * FROM application.delegation_task_transfer WHERE task_id=?",(rs,n)->new Transfer(rs.getString("task_id"),rs.getObject("rule_id",UUID.class),rs.getObject("period_id",UUID.class),
                rs.getString("original_assignee"),rs.getString("effective_assignee"),rs.getString("task_name"),rs.getString("task_action"),rs.getString("process_instance_id"),rs.getString("root_process_instance_id"),rs.getString("business_key"),rs.getString("status")),task).stream().findFirst();
    }
    public void putTransfer(Transfer t) {
        jdbc.update("INSERT INTO application.delegation_task_transfer(task_id,rule_id,period_id,original_assignee,effective_assignee,task_name,task_action,process_instance_id,root_process_instance_id,business_key,status,updated_at,next_check_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(task_id) DO UPDATE SET rule_id=EXCLUDED.rule_id,period_id=EXCLUDED.period_id,original_assignee=EXCLUDED.original_assignee,effective_assignee=EXCLUDED.effective_assignee,status=EXCLUDED.status,updated_at=EXCLUDED.updated_at,next_check_at=EXCLUDED.next_check_at",
                t.taskId(),t.ruleId(),t.periodId(),t.originalAssignee(),t.effectiveAssignee(),t.taskName(),t.taskAction(),t.processInstanceId(),t.rootProcessInstanceId(),t.businessKey(),t.status(),now(),now());
        refreshParticipants(t.taskId());
    }
    public void transferState(String task,String state) {
        if(jdbc.update("UPDATE application.delegation_task_transfer SET status=?,updated_at=? WHERE task_id=?",state,now(),task)>0)
            refreshParticipants(task);
    }
    private void refreshParticipants(String task) {
        if(participants!=null)participants.refreshParticipants(task);
    }
    public void queue(String task) {
        jdbc.update("INSERT INTO application.delegation_work(id,task_id,available_at,created_at) VALUES(?,?,?,?) ON CONFLICT(task_id) WHERE status IN ('PENDING','PROCESSING') DO UPDATE SET generation=delegation_work.generation+1,available_at=LEAST(delegation_work.available_at,EXCLUDED.available_at)",UUID.randomUUID(),task,now(),now());
        events.publishEvent(new WorkQueued());
    }
    public List<Work> claim() {
        List<Work> selected=jdbc.query("SELECT id,task_id,attempts,generation FROM application.delegation_work WHERE available_at<=? AND (status='PENDING' OR (status='PROCESSING' AND locked_until<?)) ORDER BY available_at,id LIMIT 20 FOR UPDATE SKIP LOCKED",
                (rs,n)->new Work(rs.getObject("id",UUID.class),rs.getString("task_id"),rs.getInt("attempts"),UUID.randomUUID(),rs.getLong("generation")),now(),now());
        for(Work w:selected)jdbc.update("UPDATE application.delegation_work SET status='PROCESSING',lease_token=?,locked_until=? WHERE id=?",w.leaseToken(),Timestamp.from(clock.instant().plusSeconds(120)),w.id());
        return selected;
    }
    public boolean owns(Work w) { return jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_work WHERE id=? AND lease_token=? AND status='PROCESSING' AND locked_until>?",Long.class,w.id(),w.leaseToken(),now())==1; }
    public void settle(Work w,String error) {
        jdbc.update("UPDATE application.delegation_work SET status=CASE WHEN generation<>? OR ? THEN 'PENDING' ELSE 'DONE' END,last_error=?,attempts=attempts+1,available_at=CASE WHEN generation<>? THEN ?::timestamptz ELSE ?::timestamptz END,completed_at=CASE WHEN generation=? AND ? THEN ?::timestamptz ELSE NULL END,lease_token=NULL,locked_until=NULL WHERE id=? AND lease_token=?",
                w.generation(),error!=null,error,w.generation(),now(),Timestamp.from(clock.instant().plusSeconds(Math.min(900,5L<<Math.min(w.attempts(),8)))),w.generation(),error==null,now(),w.id(),w.leaseToken());
    }
    public void queuePeriod(UUID period) {
        jdbc.update("UPDATE application.unavailable_period SET next_scan_at=?,scan_offset=0,lifecycle=CASE WHEN lifecycle IN ('ENDED','CANCELLED') THEN 'SCHEDULED' ELSE lifecycle END WHERE id=?",now(),period);
        events.publishEvent(new WorkQueued());
    }
    public void queueAffectedOwner(String owner) {
        jdbc.queryForList("SELECT DISTINCT r.period_id FROM application.delegation_rule r JOIN application.unavailable_period p ON p.id=r.period_id WHERE r.delegate_id=? AND r.retired=FALSE AND p.cancelled=FALSE AND p.ends_at>?",UUID.class,owner,now()).forEach(this::queuePeriod);
    }
    public UUID audit(String actor,String actorName,Period p,Rule rule,String action,String outcome,String reason,String trace,Transfer task,String summary,Object before,Object after) {
        UUID event=UUID.randomUUID();
        jdbc.update("INSERT INTO application.delegation_audit_event(event_id,occurred_at,actor_id,actor_name,owner_id,owner_name,delegate_id,delegate_name,period_id,rule_id,action,outcome,task_id,task_name,process_instance_id,root_process_instance_id,business_key,trace_id,reason,summary,before_values,after_values) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                event,now(),actor,actorName,p.ownerId(),p.ownerName(),rule==null?null:rule.delegateId(),rule==null?null:rule.delegateName(),p.id(),rule==null?null:rule.id(),action,outcome,
                task==null?null:task.taskId(),task==null?null:task.taskName(),task==null?null:task.processInstanceId(),task==null?null:task.rootProcessInstanceId(),task==null?null:task.businessKey(),trace,reason,summary,json(before),json(after));
        if(changes!=null)changes.capture("delegation",task==null?null:task.rootProcessInstanceId(),p.ownerId(),rule==null?null:rule.delegateId());
        return event;
    }
    public boolean testSkipRecorded(String task,UUID period) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event WHERE task_id=? AND period_id=? AND action='TASK_COVER_SKIPPED_TEST'",Long.class,task,period)>0;
    }
    String json(Object value) { try{return json.writeValueAsString(value==null?Map.of():value);}catch(Exception e){throw new IllegalStateException("Could not encode delegation audit",e);} }
    Map<String,Object> object(String value) { try{return json.readValue(value,new TypeReference<>(){});}catch(Exception e){throw new IllegalStateException("Invalid stored delegation audit",e);} }
    public void alert(UUID event,String recipient,String title,String preview) {
        jdbc.update("INSERT INTO application.delegation_alert_outbox(id,event_id,recipient_id,title,preview,available_at) VALUES(?,?,?,?,?,?) ON CONFLICT(event_id,recipient_id) DO NOTHING",
                UUID.randomUUID(),event,recipient,title.substring(0,Math.min(120,title.length())),preview.substring(0,Math.min(240,preview.length())),now());
        events.publishEvent(new com.uobkh.workflowplatform.live.WorkflowWakeups.Work("delegation"));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Audit> auditPage(String viewer,boolean supervisor,AuditFilter f,int page,int size) {
        return readAuditPage(viewer,supervisor,f,page,size,false);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Audit> pendingAuditPage(String viewer,boolean supervisor,AuditFilter f,int page,int size) {
        return readAuditPage(viewer,supervisor,f,page,size,true);
    }
    private Page<Audit> readAuditPage(String viewer,boolean supervisor,AuditFilter f,int page,int size,boolean pendingOnly) {
        return readAuditPage(viewer,supervisor,f,page,size,pendingOnly,null);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Audit> scopedPendingAuditPage(Set<String> owners,AuditFilter f,int page,int size) {
        return readAuditPage(null,true,f,page,size,true,Objects.requireNonNull(owners));
    }
    private Page<Audit> readAuditPage(String viewer,boolean supervisor,AuditFilter f,int page,int size,boolean pendingOnly,Set<String> owners) {
        StringBuilder where=new StringBuilder(" WHERE 1=1");List<Object> args=new ArrayList<>();
        if(owners!=null){where.append(" AND owner_id IN (SELECT jsonb_array_elements_text(?::jsonb))");args.add(json(owners));}
        if(!supervisor){where.append(" AND (owner_id=? OR delegate_id=? OR actor_id=?)");args.add(viewer);args.add(viewer);args.add(viewer);}
        add(where,args,"owner_id",f.ownerId());add(where,args,"delegate_id",f.delegateId());add(where,args,"period_id",f.periodId());
        add(where,args,"task_id",f.taskId());add(where,args,"business_key",f.businessKey());add(where,args,"action",f.action());add(where,args,"outcome",f.outcome());
        if(f.search()!=null&&!f.search().isBlank()) {
            where.append(" AND (LOWER(actor_name) LIKE ? ESCAPE '!' OR LOWER(owner_name) LIKE ? ESCAPE '!' OR LOWER(delegate_name) LIKE ? ESCAPE '!' OR LOWER(summary) LIKE ? ESCAPE '!')");
            String term="%"+f.search().toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            for(int i=0;i<4;i++)args.add(term);
        }
        if(f.processInstanceId()!=null&&!f.processInstanceId().isBlank()){where.append(" AND (process_instance_id=? OR root_process_instance_id=?)");args.add(f.processInstanceId());args.add(f.processInstanceId());}
        if(f.fromDate()!=null){where.append(" AND occurred_at>=?");args.add(Timestamp.from(f.fromDate().atStartOfDay(ZONE).toInstant()));}
        if(f.toDate()!=null){where.append(" AND occurred_at<?");args.add(Timestamp.from(f.toDate().plusDays(1).atStartOfDay(ZONE).toInstant()));}
        if(pendingOnly){
            List<String> candidates=jdbc.queryForList("SELECT DISTINCT task_id FROM application.delegation_audit_event"+where+" AND task_id IS NOT NULL ORDER BY task_id",String.class,args.toArray());
            Set<String> pending=new HashSet<>();
            for(int start=0;start<candidates.size();start+=200){
                tasks.createTaskQuery().taskIds(candidates.subList(start,Math.min(start+200,candidates.size()))).active().list()
                        .forEach(task->pending.add(task.getId()));
            }
            if(pending.isEmpty())return new Page<>(List.of(),0,page,size);
            where.append(" AND task_id IN (SELECT jsonb_array_elements_text(?::jsonb))");args.add(json(pending));
        }
        long count=jdbc.queryForObject("SELECT COUNT(*) FROM application.delegation_audit_event"+where,Long.class,args.toArray());
        long offset=(long)page*size;
        if(offset>=count)return new Page<>(List.of(),count,page,size);
        // Only classify executions on the Singapore days intersecting this global page.
        String candidates="WITH day_counts AS (SELECT "+AUDIT_DAY+" AS day,COUNT(*) AS total FROM application.delegation_audit_event"+where+" GROUP BY 1), "+
                "boundaries AS (SELECT day,total,SUM(total) OVER (ORDER BY day DESC) AS ends FROM day_counts) "+
                "SELECT DISTINCT COALESCE(root_process_instance_id,process_instance_id) AS process FROM application.delegation_audit_event"+where+
                " AND "+AUDIT_DAY+" IN (SELECT day FROM boundaries WHERE ends>? AND ends-total<?) "+
                "AND COALESCE(root_process_instance_id,process_instance_id) IS NOT NULL";
        List<Object> candidateArgs=new ArrayList<>(args);candidateArgs.addAll(args);candidateArgs.add(offset);candidateArgs.add(offset+size);
        List<String> processIds=jdbc.queryForList(candidates,String.class,candidateArgs.toArray());
        Map<String,DelegationExecutionContext.Context> cases=new HashMap<>();
        for(int start=0;start<processIds.size();start+=200) {
            var batch=executionContext.resolveAll(new HashSet<>(processIds.subList(start,Math.min(start+200,processIds.size()))));
            batch.forEach((id,context)->{if(context.caseNumber()!=null&&!context.caseNumber().isBlank())cases.put(id,context);});
        }
        List<Object> readArgs=new ArrayList<>();readArgs.add(json(cases.keySet()));readArgs.addAll(args);readArgs.add(size);readArgs.add(offset);
        // Resolve dates for the authorized page via the existing period/time index, never today's schedule.
        String sql="WITH selected AS (SELECT *,"+AUDIT_DAY+" AS sort_day, "+
                "CASE WHEN COALESCE(root_process_instance_id,process_instance_id) IN (SELECT jsonb_array_elements_text(?::jsonb)) THEN 0 ELSE 1 END AS sort_case, "+
                STATUS_PRIORITY+" AS sort_status FROM application.delegation_audit_event"+where+
                " ORDER BY sort_day DESC,sort_case,sort_status,occurred_at DESC,id DESC LIMIT ? OFFSET ?) "+
                "SELECT e.*, dates.period_from_date, dates.period_to_date, dates.period_starts_at, dates.period_ends_at FROM selected e LEFT JOIN LATERAL ("+
                "SELECT (p.after_values::jsonb->>'fromDate')::date AS period_from_date, (p.after_values::jsonb->>'toDate')::date AS period_to_date, "+
                "(p.after_values::jsonb->>'startsAt')::timestamptz AS period_starts_at, (p.after_values::jsonb->>'endsAt')::timestamptz AS period_ends_at "+
                "FROM application.delegation_audit_event p WHERE p.period_id=e.period_id "+
                "AND (p.occurred_at,p.id)<=(e.occurred_at,e.id) AND p.action IN ('PERIOD_CREATED','PERIOD_UPDATED','PERIOD_CANCELLED') "+
                "AND p.after_values::jsonb->>'fromDate' IS NOT NULL AND p.after_values::jsonb->>'toDate' IS NOT NULL "+
                "ORDER BY p.occurred_at DESC,p.id DESC LIMIT 1) dates ON TRUE ORDER BY e.sort_day DESC,e.sort_case,e.sort_status,e.occurred_at DESC,e.id DESC";
        return executionContext.enrich(new Page<>(jdbc.query(sql,(rs,n)->new Audit(rs.getLong("id"),rs.getObject("event_id",UUID.class),rs.getTimestamp("occurred_at").toInstant(),
                rs.getString("actor_id"),rs.getString("actor_name"),rs.getString("owner_id"),rs.getString("owner_name"),rs.getString("delegate_id"),rs.getString("delegate_name"),rs.getObject("period_id",UUID.class),rs.getObject("rule_id",UUID.class),rs.getString("action"),rs.getString("outcome"),rs.getString("task_id"),rs.getString("task_name"),rs.getString("process_instance_id"),rs.getString("root_process_instance_id"),rs.getString("business_key"),rs.getString("trace_id"),rs.getString("reason"),rs.getString("summary"),object(rs.getString("before_values")),object(rs.getString("after_values")),null,null,
                rs.getObject("period_from_date",LocalDate.class),rs.getObject("period_to_date",LocalDate.class),instant(rs,"period_starts_at"),instant(rs,"period_ends_at")),readArgs.toArray()),count,page,size),cases);
    }
    private static Instant instant(ResultSet rs,String column)throws SQLException {Timestamp value=rs.getTimestamp(column);return value==null?null:value.toInstant();}
    private static void add(StringBuilder sql,List<Object> args,String column,Object value){if(value!=null&&!value.toString().isBlank()){sql.append(" AND ").append(column).append("=?");args.add(value);}}
}
