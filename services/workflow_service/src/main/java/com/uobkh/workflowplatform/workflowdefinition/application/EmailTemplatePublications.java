package com.uobkh.workflowplatform.workflowdefinition.application;

import com.uobkh.workflowplatform.notification.NotificationTemplateClient;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

/** One bounded catalogue page per existing recovery tick. HTTP never holds a database transaction. */
@Component
public class EmailTemplatePublications {
    private final JdbcClient jdbc;
    private final NotificationTemplateClient client;
    private final TransactionTemplate transactions;
    private final Clock clock;
    public EmailTemplatePublications(JdbcClient jdbc, NotificationTemplateClient client,
            PlatformTransactionManager manager, Clock clock) {
        this.jdbc=jdbc; this.client=client; this.transactions=new TransactionTemplate(manager); this.clock=clock;
    }

    public void discover() {
        UUID token=UUID.randomUUID();
        Instant now=clock.instant();
        if(jdbc.sql("UPDATE application.workflow_email_template_scan SET lease_token=:token,locked_until=:until WHERE id=1 AND available_at<=:now AND (locked_until IS NULL OR locked_until<:now)")
                .param("token",token).param("until",Timestamp.from(now.plusSeconds(30))).param("now",Timestamp.from(now)).update()!=1)return;
        try {
            String cursor=jdbc.sql("SELECT after_key FROM application.workflow_email_template_scan WHERE id=1 AND lease_token=:token")
                    .param("token",token).query(String.class).single();
            var page=client.publishedPage(cursor);
            // Reject malformed/unsorted pages before recording any publication or moving the cursor.
            String previous=cursor;
            if(page.size()>100)throw new IllegalStateException("Template publication page exceeds its bound");
            for(var row:page) {
                if(row.key()==null || !row.key().matches("[a-z0-9][a-z0-9._-]{1,99}") || row.key().compareTo(previous)<=0
                        || row.latestVersion()<1 || row.updatedAt()==null)throw new IllegalStateException("Invalid template publication page");
                previous=row.key();
            }
            transactions.executeWithoutResult(status->{
                var leased=jdbc.sql("SELECT id FROM application.workflow_email_template_scan WHERE id=1 AND lease_token=:token FOR UPDATE")
                        .param("token",token).query(Integer.class).optional();
                if(leased.isEmpty())return;
                for(var row:page) {
                    UUID id=DependencyBindings.templateId(row.key());
                    int changed=jdbc.sql("INSERT INTO application.workflow_email_template_publication(dependency_id,template_key,published_version,published_at) VALUES(:id,:key,:version,:published) ON CONFLICT(dependency_id) DO UPDATE SET published_version=EXCLUDED.published_version,published_at=EXCLUDED.published_at WHERE workflow_email_template_publication.published_version<EXCLUDED.published_version")
                            .param("id",id).param("key",row.key()).param("version",row.latestVersion()).param("published",Timestamp.from(row.updatedAt())).update();
                    if(changed==0)continue;
                    for(String kind:List.of("EMAIL_TEMPLATE","EMAIL_FINAL","EMAIL_OVERRIDE"))
                        jdbc.sql("INSERT INTO application.workflow_dependency_publication(id,dependency_kind,dependency_id,published_version,created_at,available_at) VALUES(:event,:kind,:id,:version,:published,:now) ON CONFLICT(dependency_kind,dependency_id,published_version) DO NOTHING")
                                .param("event",UUID.randomUUID()).param("kind",kind).param("id",id).param("version",row.latestVersion())
                                .param("published",Timestamp.from(row.updatedAt())).param("now",Timestamp.from(clock.instant())).update();
                }
                jdbc.sql("UPDATE application.workflow_email_template_scan SET after_key=:cursor,available_at=:next,lease_token=NULL,locked_until=NULL WHERE id=1 AND lease_token=:token")
                        .param("cursor",page.size()<100?"":page.getLast().key()).param("next",Timestamp.from(clock.instant().plusSeconds(60))).param("token",token).update();
            });
        } catch(Exception failure) {
            jdbc.sql("UPDATE application.workflow_email_template_scan SET available_at=:next,lease_token=NULL,locked_until=NULL WHERE id=1 AND lease_token=:token")
                    .param("next",Timestamp.from(clock.instant().plusSeconds(60))).param("token",token).update();
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Email template publication discovery will retry; failure={}",failure.getClass().getSimpleName());
        }
    }
}
