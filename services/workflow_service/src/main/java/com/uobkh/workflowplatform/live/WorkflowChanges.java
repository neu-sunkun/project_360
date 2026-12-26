package com.uobkh.workflowplatform.live;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.flowable.engine.HistoryService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class WorkflowChanges {
    public record Change(String id,String type,String processId,String actor,String resourceId,String caseId){}
    final JdbcTemplate db;final Clock clock;final ApplicationEventPublisher events;final WorkflowBroker broker;
    final HistoryService history;
    public WorkflowChanges(JdbcTemplate db,Clock clock,ApplicationEventPublisher events,WorkflowBroker broker,HistoryService history){this.db=db;this.clock=clock;this.events=events;this.broker=broker;this.history=history;}
    @Transactional public void capture(String type,String process,String actor,String resource){
        if(!broker.enabled())return;
        var now=Timestamp.from(clock.instant());
        db.update("INSERT INTO application.workflow_change_outbox(id,event_type,process_id,actor_id,resource_id,created_at,available_at) VALUES(?,?,?,?,?,?,?)",
                UUID.randomUUID(),type,process,actor,resource,now,now);
        events.publishEvent(new WorkflowWakeups.Work("changes"));
    }
    public Change envelope(UUID id,String type,String process,String actor,String resource){
        String caseId=null;
        if(process!=null){
            var current=history.createHistoricProcessInstanceQuery().processInstanceId(process).singleResult();
            for(int depth=0;current!=null&&current.getSuperProcessInstanceId()!=null&&depth<64;depth++)
                current=history.createHistoricProcessInstanceQuery().processInstanceId(current.getSuperProcessInstanceId()).singleResult();
            if(current!=null){process=current.getId();if("CASE".equals(current.getReferenceType()))caseId=current.getReferenceId();}
        }
        return new Change(id.toString(),type,process,actor,resource,caseId);
    }
}
