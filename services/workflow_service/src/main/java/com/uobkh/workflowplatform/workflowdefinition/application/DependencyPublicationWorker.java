package com.uobkh.workflowplatform.workflowdefinition.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.authoring.SubmissionAlertChannel;
import com.uobkh.workflowplatform.live.WorkflowWakeups;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** At-least-once durable publication processing. Parent transactions remain independent and short. */
@Component
public class DependencyPublicationWorker {
    private static final Logger LOG = LoggerFactory.getLogger(DependencyPublicationWorker.class);
    private static final String REVIEW_ALERT = "workflow_review_alert";
    private static final String SUBMISSION_ALERT = "authoring_submission_alert";
    private static final Duration MAX_SUBMISSION_AGE = Duration.ofDays(7);
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.live.WorkflowBroker broker;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private EmailTemplatePublications emailTemplates;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.authoring.PersonalDraftService personalDrafts;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private org.springframework.context.ApplicationEventPublisher events;
    private final JdbcClient jdbc;
    private final WorkflowDependencyReview review;
    private final Clock clock;
    private final ObjectMapper json;
    private final URI endpoint;
    private final URI submissionEndpoint;
    private final SubmissionAlertChannel channel;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    public DependencyPublicationWorker(JdbcClient jdbc,WorkflowDependencyReview review,Clock clock,ObjectMapper json,
            SubmissionAlertChannel channel) {
        this.jdbc=jdbc;this.review=review;this.clock=clock;this.json=json;this.channel=channel;
        String notifications = channel.workbenchUrl().replaceAll("/$", "") + "/api/notifications/internal/";
        endpoint = channel.configured() ? URI.create(notifications + "workflows") : null;
        submissionEndpoint = channel.configured() ? URI.create(notifications + "workflow-submissions") : null;
    }
    @EventListener(ApplicationReadyEvent.class)
    public void warnIfSubmissionChannelMissing() {
        if (!channel.configured()) {
            LOG.warn("Submission alerts require a configured Workbench HTTP channel");
        }
    }

    @Scheduled(fixedDelayString="${workflow.dependency-review.delay-ms:60000}")
    public void tick() {
        if(emailTemplates!=null)emailTemplates.discover();
        processPublications();
        boolean httpEnabled = channel.configured();
        if ((broker != null && broker.enabled()) || httpEnabled) deliverAlerts();
        if (httpEnabled) deliverSubmissionAlert();
    }
    public void processPublications() {
        var rows=jdbc.sql("SELECT id FROM application.workflow_dependency_publication WHERE completed=FALSE AND available_at<=:now AND (locked_until IS NULL OR locked_until<:now) ORDER BY created_at,id LIMIT 1")
                .param("now",Timestamp.from(clock.instant())).query(UUID.class).list();
        for(var event:rows) {
            UUID token=UUID.randomUUID();
            if(!lease("workflow_dependency_publication",event,token)) continue;
            try {
                UUID cursor=jdbc.sql("SELECT cursor_id FROM application.workflow_dependency_publication WHERE id=:id").param("id",event)
                        .query((rs,n)->Optional.ofNullable(rs.getObject(1,UUID.class))).single().orElse(null);
                var publication=jdbc.sql("SELECT dependency_kind,dependency_id,published_version,created_at FROM application.workflow_dependency_publication WHERE id=:id")
                        .param("id",event).query((rs,n)->new Publication(rs.getString(1),rs.getObject(2,UUID.class),rs.getInt(3),rs.getTimestamp(4).toInstant())).single();
                var parents=jdbc.sql("SELECT id FROM application.workflow_definition WHERE "+(cursor==null?"1=1":"id>:cursor")+" ORDER BY id LIMIT 25");
                if(cursor!=null) parents.param("cursor",cursor);
                var ids=parents.query(UUID.class).list();
                for(var id:ids) {
                    review.reconcilePublication(id,publication.kind(),publication.id(),publication.version(),publication.createdAt());
                    if(personalDrafts!=null)personalDrafts.reconcilePublication(id,publication.kind(),publication.id(),publication.version());
                    jdbc.sql("UPDATE application.workflow_dependency_publication SET cursor_id=:cursor WHERE id=:id AND lease_token=:token")
                            .param("cursor",id).param("id",event).param("token",token).update();
                }
                jdbc.sql("UPDATE application.workflow_dependency_publication SET completed=:complete,locked_until=NULL,lease_token=NULL WHERE id=:id AND lease_token=:token")
                        .param("complete",ids.size()<25).param("id",event).param("token",token).update();
                if(events!=null)events.publishEvent(new com.uobkh.workflowplatform.live.WorkflowWakeups.Work("dependencies"));
            } catch(Exception error) {
                retry("workflow_dependency_publication",event,token,10);
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Dependency publication processing will retry; event={}, failure={}",event,error.getClass().getSimpleName());
            }
        }
    }
    private boolean lease(String table,UUID id,UUID token) {
        // Table names are internal constants, never request data.
        String pending = switch (table) {
            case "workflow_dependency_publication" -> "completed=FALSE";
            case SUBMISSION_ALERT -> "delivered=FALSE AND failed=FALSE";
            default -> "delivered=FALSE";
        };
        return jdbc.sql("UPDATE application."+table+" SET lease_token=:token,locked_until=:until WHERE id=:id AND available_at<=:now AND "+pending+" AND (locked_until IS NULL OR locked_until<:now)")
                .param("id",id).param("token",token).param("now",Timestamp.from(clock.instant()))
                .param("until",Timestamp.from(clock.instant().plusSeconds(120))).update()==1;
    }
    private void retry(String table,UUID id,UUID token,int seconds) {
        jdbc.sql("UPDATE application."+table+" SET available_at=:at,locked_until=NULL,lease_token=NULL WHERE id=:id AND lease_token=:token")
                .param("at",Timestamp.from(clock.instant().plusSeconds(seconds))).param("id",id).param("token",token).update();
    }
    public void deliverAlerts() {
        var alerts=jdbc.sql("SELECT * FROM application.workflow_review_alert WHERE delivered=FALSE AND available_at<=:now AND (locked_until IS NULL OR locked_until<:now) ORDER BY created_at,id LIMIT 1")
                .param("now",Timestamp.from(clock.instant())).query((rs,n)->new Alert(rs.getObject("id",UUID.class),rs.getObject("workflow_definition_id",UUID.class),rs.getString("workflow_name"),rs.getInt("draft_version"),rs.getLong("review_revision"),rs.getTimestamp("created_at").toInstant(),rs.getInt("attempts"),rs.getBoolean("personal_signal"))).list();
        for(var alert:alerts) {
            UUID token=UUID.randomUUID();
            if(!lease(REVIEW_ALERT,alert.id(),token)) continue;
            try {
                boolean current=alert.personalSignal()?personalDrafts!=null&&personalDrafts.hasPending(alert.workflowId()):jdbc.sql("SELECT COUNT(*) FROM application.workflow_review_state s JOIN application.workflow_definition d ON d.id=s.workflow_definition_id WHERE s.workflow_definition_id=:id AND s.draft_version=d.latest_draft_version AND s.revision=:revision AND EXISTS (SELECT 1 FROM application.workflow_dependency_review r WHERE r.workflow_definition_id=s.workflow_definition_id AND r.draft_version=s.draft_version AND r.pending=TRUE)")
                        .param("id",alert.workflowId()).param("revision",alert.revision()).query(Long.class).single()>0;
                if(!current) {
                    finishAlert(REVIEW_ALERT, alert.id(), token);
                    continue;
                }
                var body=Map.of("eventId",alert.id().toString(),"workflowId",alert.workflowId().toString(),"workflowName",alert.name(),
                        "draftVersion",alert.draftVersion(),"reviewRevision",alert.revision(),"createdAt",alert.createdAt().toString());
                if(broker!=null&&broker.enabled())broker.inbox("workflows",alert.id().toString(),body);
                else {
                    int status = postNotification(endpoint, json.writeValueAsString(body));
                    if (status != 200 && status != 201) throw new IllegalStateException("Review notification intake unavailable");
                }
                finishAlert(REVIEW_ALERT, alert.id(), token);
                if(events!=null)events.publishEvent(new com.uobkh.workflowplatform.live.WorkflowWakeups.Work("dependencies"));
            } catch(Exception error) {
                if(error instanceof InterruptedException) Thread.currentThread().interrupt();
                int seconds = Math.min(300, 1 << Math.min(alert.attempts() + 1, 8));
                retryAlert(REVIEW_ALERT, alert.id(), token, clock.instant().plusSeconds(seconds));
            }
        }
    }

    private void deliverSubmissionAlert() {
        var pending = jdbc.sql("""
                SELECT id FROM application.authoring_submission_alert
                WHERE delivered=FALSE AND failed=FALSE AND available_at<=:now AND (locked_until IS NULL OR locked_until<:now)
                ORDER BY created_at,id LIMIT 1
                """).param("now", Timestamp.from(clock.instant())).query(UUID.class).optional();
        if (pending.isEmpty()) return;
        UUID id = pending.get();
        UUID token = UUID.randomUUID();
        if (!lease(SUBMISSION_ALERT, id, token)) return;
        var alert = jdbc.sql("""
                SELECT a.payload,a.created_at,a.attempts,EXISTS (
                    SELECT 1 FROM application.authoring_draft d
                    WHERE d.id=a.draft_id AND d.revision=a.revision AND d.state='SUBMITTED'
                ) FROM application.authoring_submission_alert a WHERE a.id=:id AND a.lease_token=:token
                """).param("id", id).param("token", token)
                .query((row, index) -> new SubmissionAlert(row.getString(1), row.getTimestamp(2).toInstant(),
                        row.getInt(3), row.getBoolean(4))).optional().orElse(null);
        if (alert == null) return;

        Instant expiresAt = alert.createdAt().plus(MAX_SUBMISSION_AGE);
        if (!alert.current()) {
            finishAlert(SUBMISSION_ALERT, id, token);
        } else if (!clock.instant().isBefore(expiresAt)) {
            failSubmissionAlert(id, token, alert.attempts(), null);
        } else {
            var response = sendSubmission(alert.payload());
            Integer status = response.status();
            if (status == null || status == 404 || status == 408 || status == 429 || (status >= 500 && status < 600)) {
                retrySubmissionAlert(id, token, alert.attempts(), expiresAt, response);
                return;
            }
            if (status >= 200 && status < 300) finishAlert(SUBMISSION_ALERT, id, token);
            else failSubmissionAlert(id, token, alert.attempts() + 1, status);
        }
        if (events != null) events.publishEvent(new WorkflowWakeups.Work("dependencies"));
    }

    private SubmissionResponse sendSubmission(String payload) {
        try {
            return new SubmissionResponse(postNotification(submissionEndpoint, payload), "HttpStatus");
        } catch (IOException | InterruptedException | RuntimeException error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            return new SubmissionResponse(null, error.getClass().getSimpleName());
        }
    }

    private void retrySubmissionAlert(UUID id, UUID token, int attempts, Instant expiresAt, SubmissionResponse response) {
        int seconds = Math.min(3600, 1 << Math.min(attempts + 1, 12));
        Instant next = clock.instant().plusSeconds(seconds);
        int updated = retryAlert(SUBMISSION_ALERT, id, token, next.isBefore(expiresAt) ? next : expiresAt);
        if (updated == 1) {
            if (attempts == 0) LOG.warn("Submission alert will retry eventId={} failure={} status={}", id, response.failureClass(), response.status());
            else LOG.debug("Submission alert will retry eventId={} failure={} status={}", id, response.failureClass(), response.status());
        }
    }

    private void failSubmissionAlert(UUID id, UUID token, int attempts, Integer status) {
        int updated = jdbc.sql("""
                UPDATE application.authoring_submission_alert SET failed=TRUE,attempts=:attempts,locked_until=NULL,lease_token=NULL
                WHERE id=:id AND lease_token=:token
                """).param("attempts", attempts).param("id", id).param("token", token).update();
        if (updated == 1) LOG.warn("Submission alert failed eventId={} status={}", id, status);
    }

    private int postNotification(URI target, String payload) throws IOException, InterruptedException {
        String key = Files.readString(Path.of(channel.keyFile())).trim();
        if (!key.matches("[A-Za-z0-9_-]{32,200}")) throw new IllegalStateException("Publisher credential unavailable");
        var request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").header("X-Case-Notification-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private void finishAlert(String table, UUID id, UUID token) {
        jdbc.sql("UPDATE application." + table + " SET delivered=TRUE,locked_until=NULL,lease_token=NULL WHERE id=:id AND lease_token=:token")
                .param("id", id).param("token", token).update();
    }

    private int retryAlert(String table, UUID id, UUID token, Instant next) {
        return jdbc.sql("UPDATE application." + table + " SET attempts=attempts+1,available_at=:at,locked_until=NULL,lease_token=NULL WHERE id=:id AND lease_token=:token")
                .param("at", Timestamp.from(next)).param("id", id).param("token", token).update();
    }

    private record Alert(UUID id,UUID workflowId,String name,int draftVersion,long revision,Instant createdAt,int attempts,boolean personalSignal) { }
    private record SubmissionAlert(String payload, Instant createdAt, int attempts, boolean current) { }
    private record SubmissionResponse(Integer status, String failureClass) { }
    private record Publication(String kind,UUID id,int version,Instant createdAt) { }
}
