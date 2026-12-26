package com.uobkh.workflowplatform.caseinteraction;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class CaseInteractionOutbox {
    private final JdbcClient jdbc;
    private final Clock clock;
    private final boolean h2;
    private final org.springframework.context.ApplicationEventPublisher events;
    public CaseInteractionOutbox(JdbcClient jdbc, Clock clock, org.springframework.context.ApplicationEventPublisher events,
            @org.springframework.beans.factory.annotation.Value("${spring.datasource.url:}") String databaseUrl) {
        this.jdbc=jdbc;
        this.clock=clock;
        this.events=events;
        this.h2=databaseUrl.startsWith("jdbc:h2:");
    }

    @Transactional
    public void capture(String taskId) {
        jdbc.sql("INSERT INTO application.case_interaction_outbox(id,task_id,available_at,created_at) VALUES(:id,:task,:now,:now)")
                .param("id", UUID.randomUUID()).param("task", taskId).param("now", Timestamp.from(clock.instant())).update();
        events.publishEvent(new com.uobkh.workflowplatform.live.WorkflowWakeups.Work("cases"));
    }

    @Transactional
    public void captureParticipants(long caseId, String rootId, String taskId, String completedActor) {
        String sql = h2 ? """
                MERGE INTO application.case_participant_intent t
                USING (VALUES (CAST(:id AS UUID),CAST(:task AS VARCHAR(64)),CAST(:case AS BIGINT),CAST(:root AS VARCHAR(64)),
                    CAST(:actor AS VARCHAR(80)),CAST(:now AS TIMESTAMP WITH TIME ZONE)))
                    AS v(id,task_id,case_id,root_process_id,completed_actor,available_at)
                ON t.task_id=v.task_id
                WHEN MATCHED AND t.case_id=v.case_id AND t.root_process_id=v.root_process_id THEN UPDATE SET
                    generation=t.generation+1,completed_actor=COALESCE(t.completed_actor,v.completed_actor),
                    status='PENDING',attempts=0,backfill=FALSE,available_at=v.available_at,lease=NULL,locked_until=NULL,last_error=NULL
                WHEN NOT MATCHED THEN INSERT (id,task_id,case_id,root_process_id,generation,completed_actor,available_at,created_at)
                    VALUES (v.id,v.task_id,v.case_id,v.root_process_id,1,v.completed_actor,v.available_at,v.available_at)
                """ : """
                INSERT INTO application.case_participant_intent AS t
                    (id,task_id,case_id,root_process_id,generation,completed_actor,available_at,created_at)
                VALUES (:id,:task,:case,:root,1,:actor,:now,:now)
                ON CONFLICT (task_id) DO UPDATE SET
                    generation=t.generation+1,completed_actor=COALESCE(t.completed_actor,EXCLUDED.completed_actor),
                    status='PENDING',attempts=0,backfill=FALSE,available_at=EXCLUDED.available_at,lease=NULL,locked_until=NULL,last_error=NULL
                WHERE t.case_id=EXCLUDED.case_id AND t.root_process_id=EXCLUDED.root_process_id
                """;
        int changed = jdbc.sql(sql).param("id",UUID.randomUUID()).param("task",taskId).param("case",caseId)
                .param("root",rootId).param("actor",completedActor,java.sql.Types.VARCHAR)
                .param("now",Timestamp.from(clock.instant())).update();
        if(changed==0)throw new IllegalStateException("Case participant task binding changed");
        wakeParticipants();
    }

    @Transactional
    public boolean refreshParticipants(String taskId) {
        return captureCompletion(taskId,null);
    }

    public void reassignParticipants(String taskId, String assignee) {
        jdbc.sql("""
                UPDATE application.case_participant_intent SET reassigned_to=:assignee
                WHERE task_id=:task
                """).param("task",taskId).param("assignee",assignee).update();
    }

    public void refreshReassignedAssignee(String taskId, String assignee) {
        jdbc.sql("""
                UPDATE application.case_participant_intent SET reassigned_to=:assignee
                WHERE task_id=:task AND reassigned_to IS NOT NULL AND reassigned_to IS DISTINCT FROM :assignee
                """).param("task",taskId).param("assignee",assignee,java.sql.Types.VARCHAR).update();
    }

    @Transactional
    public boolean captureCompletion(String taskId, String verifiedActor) {
        return jdbc.sql("SELECT case_id,root_process_id FROM application.case_participant_intent WHERE task_id=:task")
                .param("task",taskId).query((rs,row)->new Binding(rs.getLong(1),rs.getString(2))).optional()
                .map(binding->{
                    captureParticipants(binding.caseId(),binding.rootId(),taskId,verifiedActor);
                    return true;
                }).orElse(false);
    }

    private void wakeParticipants() {
        events.publishEvent(new com.uobkh.workflowplatform.live.WorkflowWakeups.Work("participants"));
    }

    Capture participantCapture(long caseId, String taskId) {
        return jdbc.sql("""
                SELECT i.generation, CASE WHEN NOT EXISTS (
                    SELECT 1 FROM application.delegated_task_command c WHERE c.task_id=i.task_id
                    AND c.verified_completer IS DISTINCT FROM i.completed_actor
                ) THEN i.completed_actor END, i.reassigned_to
                FROM application.case_participant_intent i WHERE i.task_id=:task AND i.case_id=:case
                """).param("task",taskId).param("case",caseId)
                .query((rs,row)->new Capture(rs.getLong(1),rs.getString(2),rs.getString(3))).single();
    }

    private record Binding(long caseId, String rootId) {}
    record Capture(long generation,String completedActor,String reassignedTo) {}

    public boolean hasTask(String taskId) {
        return jdbc.sql("SELECT COUNT(*) FROM application.case_interaction_outbox WHERE task_id=:task")
                .param("task", taskId).query(Long.class).single() > 0;
    }

    @Transactional
    public List<Message> claim(int batch) {
        var now = Timestamp.from(clock.instant());
        var candidates = jdbc.sql("""
                SELECT id,task_id,sequence_no,attempts FROM application.case_interaction_outbox
                WHERE available_at<=:now AND (status='PENDING' OR (status='PROCESSING' AND locked_until<:now))
                ORDER BY sequence_no DESC LIMIT :batch
                """).param("now",now).param("batch",batch)
                .query((rs,row)->new Message(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),rs.getInt(4))).list();
        List<Message> claimed = new ArrayList<>();
        for (Message message : candidates) {
            int changed = jdbc.sql("""
                    UPDATE application.case_interaction_outbox SET status='PROCESSING',locked_until=:until
                    WHERE id=:id AND available_at<=:now AND
                    (status='PENDING' OR (status='PROCESSING' AND locked_until<:now))
                    """).param("id",message.id()).param("now",now)
                    .param("until",Timestamp.from(now.toInstant().plusSeconds(120))).update();
            if(changed==1)claimed.add(message);
        }
        return claimed;
    }

    @Transactional
    public List<ParticipantMessage> claimParticipants(int batch) {
        var claimed = new ArrayList<ParticipantMessage>();
        claimParticipants(false,batch,claimed);
        claimParticipants(true,Math.min(8,batch-claimed.size()),claimed);
        return claimed;
    }

    private void claimParticipants(boolean backfill,int batch,List<ParticipantMessage> claimed) {
        if(batch==0)return;
        Instant now=clock.instant();
        var candidates=jdbc.sql("""
                SELECT id,task_id,generation,attempts,case_id,root_process_id FROM application.case_participant_intent
                WHERE backfill=:backfill AND available_at<=:now AND (status='PENDING' OR (status='PROCESSING' AND locked_until<:now))
                ORDER BY available_at,created_at,task_id LIMIT :batch
                """).param("backfill",backfill).param("now",Timestamp.from(now)).param("batch",batch)
                .query((rs,row)->new ParticipantMessage(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),rs.getInt(4),
                        rs.getLong(5),rs.getString(6),UUID.randomUUID())).list();
        for(var message:candidates) {
            int changed=jdbc.sql("""
                    UPDATE application.case_participant_intent SET status='PROCESSING',lease=:lease,locked_until=:until
                    WHERE id=:id AND generation=:generation AND available_at<=:now
                      AND (status='PENDING' OR (status='PROCESSING' AND locked_until<:now))
                    """).param("id",message.id()).param("generation",message.generation()).param("lease",message.lease())
                    .param("now",Timestamp.from(now)).param("until",Timestamp.from(now.plusSeconds(360))).update();
            if(changed==1)claimed.add(message);
        }
    }

    public boolean settle(ParticipantMessage message,String status,String error) {
        int attempts=message.attempts()+("DELIVERED".equals(status)?0:1);
        return settle(message,status,error,attempts,backoff(attempts));
    }

    public boolean deferForProtocol(ParticipantMessage message) {
        return settle(message,"PENDING","CASE_PARTICIPANT_PROTOCOL_UNAVAILABLE",
                message.attempts(),Timestamp.from(clock.instant().plusSeconds(5)));
    }

    private boolean settle(ParticipantMessage message,String status,String error,int attempts,Timestamp available) {
        return jdbc.sql("""
                UPDATE application.case_participant_intent SET status=:status,attempts=:attempts,
                    available_at=:available,locked_until=NULL,lease=NULL,last_error=:error,delivered_at=:delivered
                WHERE id=:id AND generation=:generation AND status='PROCESSING' AND lease=:lease
                """).param("id",message.id()).param("generation",message.generation()).param("lease",message.lease())
                .param("status",status).param("attempts",attempts).param("error",error,java.sql.Types.VARCHAR)
                .param("available",available).param("delivered",Timestamp.from(clock.instant())).update() == 1;
    }

    private Timestamp backoff(int attempts) {
        return Timestamp.from(clock.instant().plusSeconds(Math.min(300,1L<<Math.min(attempts,8))));
    }

    public boolean superseded(Message message) {
        return jdbc.sql("SELECT COUNT(*) FROM application.case_interaction_outbox WHERE task_id=:task AND sequence_no>:seq")
                .param("task", message.taskId()).param("seq", message.sequence()).query(Long.class).single() > 0;
    }

    public void settle(Message message, boolean delivered) {
        jdbc.sql("""
                UPDATE application.case_interaction_outbox SET status=:status,delivered_at=:now,locked_until=NULL,last_error=NULL
                WHERE id=:id AND status='PROCESSING'
                """).param("id", message.id()).param("status", delivered ? "DELIVERED" : "SKIPPED")
                .param("now", Timestamp.from(clock.instant())).update();
    }

    public void retry(Message message, String safeCode) {
        int attempts = message.attempts() + 1;
        jdbc.sql("""
                UPDATE application.case_interaction_outbox SET status='PENDING',attempts=:attempts,
                available_at=:at,locked_until=NULL,last_error=:code WHERE id=:id AND status='PROCESSING'
                """).param("id", message.id()).param("attempts", attempts)
                .param("at", backoff(attempts))
                .param("code", safeCode).update();
    }

    public record Message(UUID id,String taskId,long sequence,int attempts) {}
    public record ParticipantMessage(UUID id,String taskId,long generation,int attempts,long caseId,String rootProcessId,UUID lease) {}
}
