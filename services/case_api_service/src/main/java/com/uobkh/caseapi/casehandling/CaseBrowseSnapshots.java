package com.uobkh.caseapi.casehandling;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.access.CaseAccess;
import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.live.CaseChangeStore;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Persist a private list projection once; navigation never reruns the changing filter/order. */
@Component
public class CaseBrowseSnapshots {
    private final JdbcTemplate db; private final TransactionTemplate tx; private final CaseAccess access;
    private final CaseChangeStore changes; private final ObjectMapper json; private final Clock clock;
    private final CaseSnapshotSessions sessions;
    public CaseBrowseSnapshots(JdbcTemplate db,TransactionTemplate transactions,CaseAccess access,CaseChangeStore changes,ObjectMapper json,Clock clock,CaseSnapshotSessions sessions) {
        this.db=db;this.tx=new TransactionTemplate(Objects.requireNonNull(transactions.getTransactionManager()));
        // Capture is one INSERT..SELECT snapshot. READ_COMMITTED sees the prior creator's
        // committed cache rows after the actor lock, keeping the cross-replica quota strict.
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.access=access;this.changes=changes;this.json=json;this.clock=clock;this.sessions=sessions;
    }
    public Map<String,Object> page(int page,int size,String search,LocalDate from,LocalDate to,UUID token) {
        var scope=access.scope();
        var session=sessions.current(scope.actor());
        if((from!=null&&(from.getYear()<1||from.getYear()>9999))||(to!=null&&(to.getYear()<1||to.getYear()>9999))||(from!=null&&to!=null&&from.isAfter(to)))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_CREATED_DATE_RANGE","Select a valid created date range");
        String term=search==null?"":search.trim();
        String grants=scope.requestTypes().isEmpty()?"":"\n"+new TreeMap<>(scope.requestTypes());
        String key=term+"\n"+from+"\n"+to+grants;
        return tx.execute(transaction->{
            UUID id=token;
            if(id==null) {
                // Same-actor creation is serialized, with a bounded number of retained snapshots.
                db.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0)) IS NULL",Boolean.class,"case-browse:"+scope.actor());
                var retained=db.queryForList("SELECT id FROM case_browse_snapshot WHERE actor=? ORDER BY created_at DESC,id OFFSET 5",UUID.class,scope.actor());
                for(UUID old:retained)db.update("DELETE FROM case_browse_snapshot WHERE id=?",old);
                id=UUID.randomUUID();Instant now=clock.instant();
                Instant fallback=now.plus(Duration.ofHours(8));Instant expiry=session.expiresAt().isBefore(fallback)?session.expiresAt():fallback;
                db.update("INSERT INTO case_browse_snapshot VALUES(?,?,?,?,?,?,?,?)",id,scope.actor(),UUID.fromString(session.id()),key,changes.revision(scope),Timestamp.from(now),Timestamp.from(expiry),Timestamp.from(now));
                var args=new ArrayList<Object>();args.add(id);
                String filter=scopeFilter(scope,args);
                if(!term.isEmpty()){filter+=" AND strpos(lower(concat_ws(' ',c.case_number,rt.name,rt.code,c.status,c.created_by)),lower(?))>0";args.add(term);}
                if(from!=null){filter+=" AND c.created_at>=?";args.add(Timestamp.from(from.atStartOfDay(ZoneId.of("Asia/Singapore")).toInstant()));}
                if(to!=null){filter+=" AND c.created_at<?";args.add(Timestamp.from(to.plusDays(1).atStartOfDay(ZoneId.of("Asia/Singapore")).toInstant()));}
                db.update("""
                    INSERT INTO case_browse_snapshot_row(snapshot_id,position,case_id,projection)
                    SELECT ?,row_number() OVER(ORDER BY c.created_at DESC,c.id DESC),c.id,
                    jsonb_build_object('id',c.id,'caseNumber',c.case_number,'requestTypeId',c.request_type_id,
                        'requestTypeCode',rt.code,'requestTypeName',rt.name,'numberingSchemeId',c.numbering_scheme_id,
                        'numberingSchemeVersion',c.numbering_scheme_version,'status',c.status,'currentStep',c.current_step,
                        'payload','{}'::jsonb,'createdBy',c.created_by,'createdAt',c.created_at,'updatedAt',c.updated_at,
                        'workflow',jsonb_build_object('workflowDefinitionKey',cw.workflow_definition_key,
                            'workflowDefinitionVersion',cw.workflow_definition_version,'workflowInstanceId',cw.workflow_instance_id,
                            'status',cw.workflow_status,'lastError',cw.last_error,'startedAt',cw.started_at))
                    FROM business_case c JOIN request_type rt ON rt.id=c.request_type_id
                    JOIN LATERAL(SELECT * FROM case_workflow w WHERE w.case_id=c.id ORDER BY w.id DESC LIMIT 1) cw ON TRUE
                    WHERE
                    """+filter+" ORDER BY c.created_at DESC,c.id DESC LIMIT 50001",args.toArray());
                if(db.queryForObject("SELECT count(*) FROM case_browse_snapshot_row WHERE snapshot_id=?",Long.class,id)>50000)
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,"CASE_SNAPSHOT_TOO_LARGE","Narrow the filters to browse at most 50,000 cases.");
            }
            var headers=db.queryForList("SELECT revision,query_key FROM case_browse_snapshot WHERE id=? AND actor=? AND session_id=? AND expires_at>?",id,scope.actor(),UUID.fromString(session.id()),Timestamp.from(clock.instant()));
            if(headers.isEmpty())throw new ApiException(HttpStatus.GONE,"CASE_SNAPSHOT_EXPIRED","This case result set has expired. Refresh to load current results.");
            if(!key.equals(headers.getFirst().get("query_key")))throw new ApiException(HttpStatus.CONFLICT,"CASE_SNAPSHOT_FILTER_CHANGED","Refresh to load the selected filters.");
            var args=new ArrayList<Object>();args.add(id);
            // Recheck CURRENT scope before count/paging. A saved projection never preserves revoked access.
            String filter="r.snapshot_id=? AND "+scopeFilter(scope,args);
            String relation=" FROM case_browse_snapshot_row r JOIN business_case c ON c.id=r.case_id WHERE "+filter;
            long total=db.queryForObject("SELECT count(*)"+relation,Long.class,args.toArray());
            args.add(size);args.add(Math.multiplyExact((long)page,size));
            var items=db.query("SELECT r.projection::text"+relation+" ORDER BY r.position LIMIT ? OFFSET ?",(row,n)->{
                try{return json.readValue(row.getString(1),CaseDtos.CaseResponse.class);}catch(Exception invalid){throw new IllegalStateException("Invalid private Case snapshot",invalid);}
            },args.toArray());
            long pages=total==0?0:(total+size-1)/size;
            return Map.<String,Object>of("items",items,"page",page,"size",size,"totalElements",total,"totalPages",pages,
                    "first",page==0,"last",pages==0||page>=pages-1,"snapshotToken",id.toString(),"snapshotRevision",headers.getFirst().get("revision"));
        });
    }
    private String scopeFilter(CaseAccess.Scope scope,List<Object> args) {
        return CaseAccess.predicate(scope,args);
    }
    public void cleanup() {
        db.update("DELETE FROM case_browse_snapshot WHERE id IN(SELECT id FROM case_browse_snapshot WHERE expires_at<? ORDER BY expires_at LIMIT 100)",Timestamp.from(clock.instant()));
        // Gateway outage retains snapshots until fallback expiry; never extends the user session.
        var owners=db.queryForList("SELECT actor,session_id FROM case_browse_snapshot GROUP BY actor,session_id HAVING min(session_checked_at)<? ORDER BY min(session_checked_at) LIMIT 25",Timestamp.from(clock.instant().minusSeconds(60)));
        for(var owner:owners)try {
            if(!sessions.valid(owner.get("actor").toString(),owner.get("session_id").toString()))
                db.update("DELETE FROM case_browse_snapshot WHERE actor=? AND session_id=?",owner.get("actor"),owner.get("session_id"));
            else db.update("UPDATE case_browse_snapshot SET session_checked_at=? WHERE actor=? AND session_id=?",Timestamp.from(clock.instant()),owner.get("actor"),owner.get("session_id"));
        }catch(Exception unavailable){break;}
    }
}
