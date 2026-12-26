package com.workbench.entra;

import java.sql.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.slf4j.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Durable coalesced work lives in sync_state; session advisory lock fences replicas and old imports. */
@Component
public class DirectoryWorker {
  private static final Logger LOG=LoggerFactory.getLogger(DirectoryWorker.class);
  private final Settings settings;private final DataSource source;private final GraphClient graph;private final DirectoryPublisher publisher;
  private volatile Instant nextSubscriptionCheck=Instant.EPOCH;
  private final java.util.concurrent.atomic.AtomicLong renewalRequested=new java.util.concurrent.atomic.AtomicLong();
  private volatile long renewalCompleted;
  public DirectoryWorker(Settings settings,DataSource source,GraphClient graph,DirectoryPublisher publisher){this.settings=settings;this.source=source;this.graph=graph;this.publisher=publisher;}
  @Scheduled(fixedDelayString="${ENTRA_WORKER_POLL_MS:30000}",initialDelayString="${ENTRA_WORKER_INITIAL_DELAY_MS:10000}")
  public void tick() {
    if(!settings.flag("ENTRA_SYNC_ENABLED"))return;
    String tenant=graph.tenant();
    try(Connection c=source.getConnection()) {
      var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));
      boolean locked=Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_try_advisory_lock(hashtextextended('entra_access:directory:'||?,0))",Boolean.class,tenant));
      if(!locked)return;
      try {
        var state=jdbc.queryForMap("SELECT *,clock_timestamp()>=COALESCE(next_sync_at,'-infinity'::timestamptz) AS due FROM rbac.sync_state WHERE tenant_id=?::uuid AND is_active",tenant);
        if(settings.flag("ENTRA_WEBHOOK_ENABLED") && !Instant.now().isBefore(nextSubscriptionCheck)) {
          try {subscriptions(jdbc,tenant,state);nextSubscriptionCheck=renewalRequested.get()>renewalCompleted?Instant.EPOCH:Instant.now().plusSeconds(3600);}
          catch(Exception error){jdbc.update("UPDATE rbac.sync_state SET last_subscription_error_code='SUBSCRIPTION_MAINTENANCE_FAILED' WHERE tenant_id=?::uuid",tenant);nextSubscriptionCheck=Instant.now().plusSeconds(60);LOG.warn("Entra subscription maintenance failed; scheduled reconciliation remains active");}
        }
        boolean pending=((Number)state.get("sync_requested_version")).longValue()>((Number)state.get("sync_processed_version")).longValue();
        if(!Boolean.TRUE.equals(state.get("due")) && (!pending || ((Number)state.get("sync_failures")).intValue()>0))return;
        long requested=((Number)state.get("sync_requested_version")).longValue();
        jdbc.update("UPDATE rbac.sync_state SET last_run_status='RUNNING',last_run_started_at=clock_timestamp(),last_run_finished_at=NULL,last_error_code=NULL WHERE tenant_id=?::uuid",tenant);
        try {
          var snapshot=graph.snapshot((String)state.get("users_delta_link"),(String)state.get("groups_delta_link"));
          publisher.publish(c,tenant,snapshot,requested);
          LOG.info("Entra synchronization committed (user changes {}, group refreshes {}, direct memberships {})",snapshot.users().size(),snapshot.groups().size(),snapshot.memberships().size());
        }catch(Exception error) {
          String code=error instanceof Settings.Failure failure?failure.code:"DIRECTORY_PUBLICATION_FAILED";
          jdbc.update("UPDATE rbac.sync_state SET last_run_status='FAILED',last_run_finished_at=clock_timestamp(),last_error_code=?,sync_failures=least(sync_failures+1,20),next_sync_at=clock_timestamp()+least(3600,30*power(2,least(sync_failures,7)))::integer*interval '1 second' WHERE tenant_id=?::uuid",code,tenant);
          LOG.warn("Entra synchronization failed ({}); last committed directory/checkpoints retained",code);
        }
      }finally{jdbc.queryForObject("SELECT pg_advisory_unlock(hashtextextended('entra_access:directory:'||?,0))",Boolean.class,tenant);}
    }catch(Exception error){LOG.warn("Entra directory worker unavailable; no directory publication performed");}
  }
  void subscriptions(JdbcTemplate jdbc,String tenant,Map<String,Object> state)throws Exception {
    long requested=renewalRequested.get();
    boolean force=requested>renewalCompleted;
    String callback=settings.get("ENTRA_WEBHOOK_URL","");
    var uri=java.net.URI.create(callback);
    if(!"https".equals(uri.getScheme())||uri.getUserInfo()!=null||uri.getFragment()!=null||uri.getHost()==null)throw new Settings.Failure(503,"WEBHOOK_HTTPS_REQUIRED");
    String clientState=Settings.secret(settings.get("ENTRA_WEBHOOK_CLIENT_STATE_FILE",""));
    Map<String,Object> saved=GraphClient.JSON.readValue(String.valueOf(state.get("graph_subscriptions")),Map.class);
    var next=new LinkedHashMap<>(saved);
    for(String resource:List.of("users","groups")) {
      var previous=(Map<String,Object>)saved.getOrDefault(resource,Map.of());
      Instant expires=previous.get("expiresAt")==null?Instant.EPOCH:Instant.parse(String.valueOf(previous.get("expiresAt")));
      if(!force && expires.isAfter(Instant.now().plusSeconds(86400)))continue;
      var body=new LinkedHashMap<String,Object>();body.put("expirationDateTime",Instant.now().plusSeconds(172800).toString());
      Map<String,Object> subscription;
      if(previous.get("id")!=null) {
        String id=UUID.fromString(String.valueOf(previous.get("id"))).toString();
        try{subscription=graph.request("PATCH","https://graph.microsoft.com/v1.0/subscriptions/"+id,body);}
        catch(Settings.Failure error){if(!error.code.equals("GRAPH_HTTP_404"))throw error;subscription=createSubscription(resource,callback,clientState,body);}
      } else subscription=createSubscription(resource,callback,clientState,body);
      String id=UUID.fromString(String.valueOf(subscription.get("id"))).toString();
      String expiry=String.valueOf(subscription.get("expirationDateTime"));Instant.parse(expiry);
      next.put(resource,Map.of("id",id,"expiresAt",expiry));
      // Persist each subscription immediately so a later resource failure doesn't duplicate the first.
      jdbc.update("UPDATE rbac.sync_state SET graph_subscriptions=?::jsonb,last_subscription_error_code=NULL WHERE tenant_id=?::uuid",GraphClient.JSON.writeValueAsString(next),tenant);
    }
    renewalCompleted=requested;
  }
  private Map<String,Object> createSubscription(String resource,String callback,String clientState,Map<String,Object> expiry) {
    var body=new LinkedHashMap<>(expiry);body.put("changeType","updated,deleted");body.put("resource",resource);
    body.put("notificationUrl",callback);body.put("lifecycleNotificationUrl",callback);body.put("clientState",clientState);
    return graph.request("POST","https://graph.microsoft.com/v1.0/subscriptions",body);
  }
  public void renewSoon(){renewalRequested.incrementAndGet();nextSubscriptionCheck=Instant.EPOCH;}
}
