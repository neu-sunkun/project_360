package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.*;

/** Two actual HTTP applications, independent pools/listeners, one disposable database and broker. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
@EnabledIfEnvironmentVariable(named="INBOX_TEST_RABBITMQ_PORT",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InboxMultiInstanceTest {
  static final String KEY="fixture_gateway_key_12345678901234567890";
  final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
  ConfigurableApplicationContext a,b;
  String url,user,password,database,adminUrl;
  Path directory;
  JdbcTemplate sql;

  @BeforeAll void startPods() throws Exception {
    URI source=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String[] credentials=source.getUserInfo().split(":",2); user=credentials[0];password=credentials[1];
    String base="jdbc:postgresql://"+source.getHost()+":"+source.getPort()+"/";
    adminUrl=base+"postgres";database="inbox_multi_"+UUID.randomUUID().toString().replace("-","");url=base+database;
    try(var connection=DriverManager.getConnection(adminUrl,user,password);var statement=connection.createStatement()) {
      statement.execute("create database "+database);
      statement.execute("do $$ begin if not exists(select 1 from pg_roles where rolname='workbench_inbox_service') then create role workbench_inbox_service; end if; end $$");
      statement.execute("alter role workbench_inbox_service login password 'inbox_runtime_fixture_only'");
    }
    sql=new JdbcTemplate(new DriverManagerDataSource(url,user,password));
    try(var connection=DriverManager.getConnection(url,user,password);var statement=connection.createStatement()) {
      connection.setAutoCommit(false);
      for(String file:List.of("V1__inbox.sql","V2__client_outbox.sql","V3__inbox_revisions.sql")) {
        try(var input=getClass().getResourceAsStream("/db/"+file)) {statement.execute(new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
      }
      statement.execute("grant usage on schema public to workbench_inbox_service; grant select,insert,update,delete on workbench_notifications,workbench_client_notification_receipts,workbench_case_notification_receipts,workbench_workflow_watches,workbench_workflow_review_receipts,workbench_inbox_outbox to workbench_inbox_service");
      connection.commit();
    }
    directory=Files.createTempDirectory("inbox-multi-fixture");
    Files.writeString(directory.resolve("gateway.key"),KEY);
    Files.writeString(directory.resolve("rabbit.key"),"inbox_fixture_only");
    a=pod();b=pod();
    InboxIntegrationTest.await(() -> a.getBean(InboxRevisionListener.class).ready() && b.getBean(InboxRevisionListener.class).ready());
    InboxIntegrationTest.await(() -> a.getBean(RabbitAdmin.class).getQueueInfo(BrokerConfiguration.COMMAND).getConsumerCount()>=2);
    assertEquals(200,http.send(HttpRequest.newBuilder(URI.create(base(a)+"/ready")).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
    assertEquals(200,http.send(HttpRequest.newBuilder(URI.create(base(b)+"/ready")).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
  }

  ConfigurableApplicationContext pod() {
    return new SpringApplicationBuilder(InboxApplication.class).run(
      "--server.port=0","--spring.datasource.url="+url,"--spring.datasource.username=workbench_inbox_service",
      "--spring.datasource.password=inbox_runtime_fixture_only",
      "--INBOX_GATEWAY_KEY_FILE="+directory.resolve("gateway.key"),
      "--INBOX_RABBITMQ_USERNAME=inbox-fixture","--INBOX_GATEWAY_BROKER_USER=inbox-fixture",
      "--INBOX_RABBITMQ_PASSWORD_FILE="+directory.resolve("rabbit.key"),
      "--INBOX_RABBITMQ_HOST="+System.getenv().getOrDefault("INBOX_TEST_RABBITMQ_HOST","localhost"),
      "--INBOX_RABBITMQ_PORT="+System.getenv("INBOX_TEST_RABBITMQ_PORT"));
  }
  String base(ConfigurableApplicationContext pod) {
    return "http://localhost:"+pod.getEnvironment().getRequiredProperty("local.server.port");
  }
  HttpResponse<String> call(ConfigurableApplicationContext pod,String action,Object body) throws Exception {
    return http.send(HttpRequest.newBuilder(URI.create(base(pod)+"/api/v1/inbox/"+action)).timeout(Duration.ofSeconds(8))
      .header("X-Inbox-Key",KEY).header("Content-Type","application/json")
      .POST(HttpRequest.BodyPublishers.ofString(Json.encode(body))).build(),HttpResponse.BodyHandlers.ofString());
  }
  Map<String,Object> event(String owner) {
    String id=UUID.randomUUID().toString();
    return Json.map("recipient",Json.map("provider","fixture","oid",owner),"source","master-search",
      "eventType","export-completed","eventId",id,"title","Fixture export ready","preview","Synthetic fixture",
      "targetPath","/clients/master-search/exports/"+id);
  }
  long revision(String owner) throws Exception {
    var response=call(a,"revisions",Map.of("owners",List.of("fixture:"+owner)));
    assertEquals(200,response.statusCode());
    return ((Number)Json.object(Json.object(Json.decode(response.body())).get("revisions")).get("fixture:"+owner)).longValue();
  }
  @BeforeEach void reset() throws Exception {
    a.getBean(ChangeFeed.class).close(); b.getBean(ChangeFeed.class).close();
    a.getBean(InboxRevisionListener.class).start();
    InboxIntegrationTest.await(() -> a.getBean(InboxRevisionListener.class).ready());
    sql.execute("truncate workbench_notifications,workbench_inbox_owner_state,workbench_client_notification_receipts,workbench_case_notification_receipts,workbench_workflow_watches,workbench_workflow_review_receipts,workbench_inbox_outbox");
    a.getBean(RabbitAdmin.class).purgeQueue(BrokerConfiguration.COMMAND,false);
  }

  @Test void concurrentSubmissionsDeduplicateOverlappingRecipientsAcrossPods() throws Exception {
    var first=InboxIntegrationTest.submission("WORKFLOW","fixture:alice","fixture:bob");
    var second=new LinkedHashMap<>(first);
    second.put("recipients",List.of("fixture:bob","fixture:alice","fixture:chris"));
    try (var workers=Executors.newVirtualThreadPerTaskExecutor()) {
      var one=workers.submit(()->call(a,"workflow-submission",first));
      var two=workers.submit(()->call(b,"workflow-submission",second));
      var firstReply=one.get(10,TimeUnit.SECONDS);
      var secondReply=two.get(10,TimeUnit.SECONDS);
      assertEquals(200,firstReply.statusCode());
      assertEquals(200,secondReply.statusCode());
      assertEquals(3,(Integer)Json.decode(firstReply.body())+(Integer)Json.decode(secondReply.body()));
    }
    for (String owner : List.of("alice","bob","chris")) {
      assertEquals(1L,revision(owner));
    }
  }

  final class Feed implements AutoCloseable {
    final InputStream stream;
    final BlockingQueue<String> owners=new LinkedBlockingQueue<>();
    final CompletableFuture<Void> ended=new CompletableFuture<>();
    Feed(ConfigurableApplicationContext pod) throws Exception {
      var response=http.send(HttpRequest.newBuilder(URI.create(base(pod)+"/api/v1/inbox/changes"))
        .header("X-Inbox-Key",KEY).GET().build(),HttpResponse.BodyHandlers.ofInputStream());
      assertEquals(200,response.statusCode());stream=response.body();
      Thread.startVirtualThread(() -> {
        try(var reader=new BufferedReader(new InputStreamReader(stream))) {
          String line;while((line=reader.readLine())!=null) if(line.startsWith("data:")) {
            var body=Json.object(Json.decode(line.substring(5)));
            assertEquals(Set.of("owner"),body.keySet());owners.add(Json.text(body.get("owner")));
          }
          ended.complete(null);
        } catch(Throwable failure) { ended.completeExceptionally(failure); }
      });
    }
    void expect(String owner) throws Exception {
      long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
      while(System.nanoTime()<until) if(("fixture:"+owner).equals(owners.poll(100,TimeUnit.MILLISECONDS))) return;
      fail("Cross-instance owner invalidation was not received");
    }
    @Override public void close() throws IOException { stream.close(); }
  }

  @Test void brokerAndHttpWritesWakeGatewaysConnectedToBothPods() throws Exception {
    try(var first=new Feed(a);var second=new Feed(b)) {
      var body=event("alice");
      var properties=new MessageProperties();properties.setUserId("inbox-fixture");properties.setContentType("application/json");
      var message=new Message(Json.encode(Json.map("version",1,"kind","client","body",body)).getBytes(java.nio.charset.StandardCharsets.UTF_8),properties);
      a.getBean(RabbitTemplate.class).send(BrokerConfiguration.EXCHANGE,BrokerConfiguration.COMMAND,message);
      first.expect("alice");second.expect("alice");
      assertEquals(1L,revision("alice"));
      assertEquals(200,call(b,"publish",event("bob")).statusCode());
      first.expect("bob");second.expect("bob");
      call(a,"mark-all",Map.of("owner","fixture:alice"));second.expect("alice");
      call(b,"clear",Map.of("owner","fixture:alice"));first.expect("alice");
      assertEquals(3L,revision("alice"));
      var summary=Json.object(Json.decode(call(a,"summary",Map.of("owner","fixture:alice")).body()));
      assertEquals(0,summary.get("unreadCount"));assertTrue(Json.array(summary.get("items")).isEmpty());
    }
  }

  @Test void revisionsSurviveClearAndIgnoreDuplicatesWrongOwnersAndNoOpReads() throws Exception {
    var body=event("alice");call(b,"publish",body);assertEquals(1L,revision("alice"));
    call(a,"publish",body);assertEquals(1L,revision("alice"));
    var first=Json.object(Json.decode(call(a,"publish",body).body()));
    String id=Json.text(Json.object(first.get("notification")).get("id"));
    call(b,"mark",Json.map("owner","fixture:bob","id",id));assertEquals(0L,revision("bob"));
    call(b,"mark",Json.map("owner","fixture:alice","id",id));assertEquals(2L,revision("alice"));
    call(b,"mark",Json.map("owner","fixture:alice","id",id));call(a,"mark-all",Map.of("owner","fixture:alice"));
    assertEquals(2L,revision("alice"));
    call(b,"clear",Map.of("owner","fixture:alice"));call(a,"clear",Map.of("owner","fixture:alice"));
    call(b,"publish",body);assertEquals(3L,revision("alice"));
    assertEquals(1,sql.queryForObject("select count(*) from workbench_client_notification_receipts",Integer.class));
    assertEquals(400,call(a,"revisions",Map.of("owners",Collections.nCopies(201,"fixture:alice"))).statusCode());
    assertEquals(400,call(a,"revisions",Map.of("owners",List.of("invalid owner"))).statusCode());
  }

  @Test void rollbackProducesNeitherPersistedRevisionNorVisibleSignal() throws Exception {
    try(var feed=new Feed(b)) {
      a.getBean(org.springframework.transaction.support.TransactionTemplate.class).executeWithoutResult(status -> {
        a.getBean(InboxService.class).client(event("rollback"));status.setRollbackOnly();
      });
      assertEquals(0L,revision("rollback"));
      assertEquals(0,sql.queryForObject("select count(*) from workbench_client_notification_receipts",Integer.class));
      assertNull(feed.owners.poll(200,TimeUnit.MILLISECONDS));
    }
  }

  @Test void listenerGapRetainsRevisionAndReconnectionClosesOldFeedForResync() throws Exception {
    try(var feed=new Feed(a)) {
      var listener=a.getBean(InboxRevisionListener.class);
      listener.stop();InboxIntegrationTest.await(() -> !listener.ready());
      assertEquals(503,http.send(HttpRequest.newBuilder(URI.create(base(a)+"/ready")).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
      call(b,"publish",event("gap"));assertEquals(1L,revision("gap"));
      assertNull(feed.owners.poll(200,TimeUnit.MILLISECONDS));
      listener.start();InboxIntegrationTest.await(listener::ready);
      feed.ended.get(5,TimeUnit.SECONDS);
      var summary=Json.object(Json.decode(call(a,"summary",Map.of("owner","fixture:gap")).body()));
      assertEquals(1,summary.get("unreadCount"));
      try(var fresh=new Feed(a)) { call(b,"mark-all",Map.of("owner","fixture:gap"));fresh.expect("gap"); }
    }
  }

  @Test void batchBumpsOncePerOwnerAndConcurrentPodsKeepAllCommittedRevisions() throws Exception {
    var service=a.getBean(InboxService.class);var batch=new ArrayList<Map<String,Object>>();
    for(int i=0;i<100;i++)batch.add(service.normalize(event("batch")));
    assertEquals(100,service.cases(batch));assertEquals(1L,revision("batch"));
    assertEquals(0,b.getBean(InboxService.class).cases(batch));assertEquals(1L,revision("batch"));
    try(var workers=Executors.newFixedThreadPool(8)) {
      var tasks=new ArrayList<Future<?>>();
      for(int i=0;i<32;i++) {
        var writer=(i%2==0?a:b).getBean(InboxService.class);tasks.add(workers.submit(() -> writer.client(event("concurrent"))));
      }
      for(var task:tasks)task.get(10,TimeUnit.SECONDS);
    }
    assertEquals(32L,revision("concurrent"));
    assertEquals(32,sql.queryForObject("select count(*) from workbench_notifications where recipient_key='fixture:concurrent'",Integer.class));
  }

  @Test void restrictedRuntimeCannotRewriteRevisionsOrInvokeOwnerFunction() throws Exception {
    call(b,"publish",event("alice"));
    try(var runtime=DriverManager.getConnection(url,"workbench_inbox_service","inbox_runtime_fixture_only");var statement=runtime.createStatement()) {
      assertThrows(SQLException.class,() -> statement.executeUpdate("update workbench_inbox_owner_state set revision=999"));
      assertThrows(SQLException.class,() -> statement.execute("select public.workbench_inbox_touch_owners(array['fixture:alice'])"));
    }
    assertEquals(1L,revision("alice"));
  }

  @Test void terminatedDatabaseListenerAutomaticallyReconnectsAndResynchronizes() throws Exception {
    try(var feed=new Feed(a)) {
      var listener=a.getBean(InboxRevisionListener.class);
      int previous=listener.connection.unwrap(org.postgresql.PGConnection.class).getBackendPID();
      assertTrue(Boolean.TRUE.equals(sql.queryForObject("select pg_terminate_backend(?)",Boolean.class,previous)));
      feed.ended.get(8,TimeUnit.SECONDS);
      InboxIntegrationTest.await(() -> {
        var connection=listener.connection;
        return listener.ready() && connection!=null && connection.unwrap(org.postgresql.PGConnection.class).getBackendPID()!=previous;
      });
      try(var fresh=new Feed(a)) {call(b,"publish",event("reconnected"));fresh.expect("reconnected");}
    }
  }

  @Test void migrationRerunPreservesMessagesReceiptsAndEmptyInboxRevisions() throws Exception {
    var event=event("cleared");call(a,"publish",event);call(b,"clear",Map.of("owner","fixture:cleared"));
    call(b,"publish",event("retained"));
    try(var connection=DriverManager.getConnection(url,user,password);var statement=connection.createStatement();
        var migration=getClass().getResourceAsStream("/db/V3__inbox_revisions.sql")) {
      connection.setAutoCommit(false);
      statement.execute(new String(migration.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));connection.commit();
    }
    assertEquals(2L,revision("cleared"));assertEquals(1L,revision("retained"));
    assertEquals(1,sql.queryForObject("select count(*) from workbench_notifications",Integer.class));
    assertEquals(2,sql.queryForObject("select count(*) from workbench_client_notification_receipts",Integer.class));
    call(a,"publish",event);assertEquals(2L,revision("cleared"));
  }

  @AfterAll void closePods() throws Exception {
    if(b!=null)b.close();if(a!=null)a.close();
    if(database!=null)try(var connection=DriverManager.getConnection(adminUrl,user,password);var statement=connection.createStatement()) {
      statement.execute("drop database "+database+" with (force)");
    }
    if(directory!=null) {Files.deleteIfExists(directory.resolve("gateway.key"));Files.deleteIfExists(directory.resolve("rabbit.key"));Files.deleteIfExists(directory);}
  }
}
