package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named="INBOX_TEST_DATABASE_URL",matches=".+")
@EnabledIfEnvironmentVariable(named="INBOX_TEST_RABBITMQ_PORT",matches=".+")
class InboxIntegrationTest {
  static final String KEY="fixture_gateway_key_12345678901234567890";
  static Path secret;
  @DynamicPropertySource static void configure(DynamicPropertyRegistry properties) throws Exception {
    secret=Files.createTempFile("inbox-fixture-key", ".tmp");Files.writeString(secret,KEY);
    String url=System.getenv("INBOX_TEST_DATABASE_URL");
    try(var connection=DriverManager.getConnection(url,"fixture","fixture_local_only");
        var sql=connection.createStatement()) {
      connection.setAutoCommit(false);
      sql.execute("do $$ begin if not exists(select 1 from pg_roles where rolname='workbench_inbox_service') then create role workbench_inbox_service; end if; end $$");
      for (String file : List.of("V1__inbox.sql", "V2__client_outbox.sql", "V3__inbox_revisions.sql")) {
        try (var stream=InboxIntegrationTest.class.getResourceAsStream("/db/"+file)) {
          sql.execute(new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
        }
      }
      connection.commit();
    }
    properties.add("spring.datasource.url",()->url);
    properties.add("spring.datasource.username",()->"fixture");
    properties.add("spring.datasource.password",()->"fixture_local_only");
    properties.add("INBOX_GATEWAY_KEY_FILE",()->secret.toString());
    properties.add("INBOX_RABBITMQ_USERNAME",()->"inbox-fixture");
    properties.add("INBOX_GATEWAY_BROKER_USER",()->"inbox-fixture");
    properties.add("INBOX_RABBITMQ_PORT",()->System.getenv("INBOX_TEST_RABBITMQ_PORT"));
    properties.add("INBOX_RABBITMQ_HOST",()->System.getenv().getOrDefault("INBOX_TEST_RABBITMQ_HOST","localhost"));
    properties.add("INBOX_RABBITMQ_PASSWORD_FILE",()-> {
      try { Path path=secret.resolveSibling(secret.getFileName()+".rabbit");Files.writeString(path,"inbox_fixture_only");return path.toString(); }
      catch(Exception failure) {throw new IllegalStateException(failure);}
    });
  }
  @Autowired InboxService service;
  @Autowired ChangeFeed feed;
  @Autowired RabbitTemplate rabbit;
  @Autowired RabbitAdmin admin;
  @Autowired JdbcTemplate jdbc;
  @org.springframework.beans.factory.annotation.Value("${local.server.port}") int port;
  final HttpClient http=HttpClient.newHttpClient();
  @BeforeEach void reset() {
    jdbc.execute("truncate public.workbench_notifications,public.workbench_inbox_owner_state,public.workbench_client_notification_receipts,public.workbench_case_notification_receipts,public.workbench_workflow_watches,public.workbench_workflow_review_receipts,public.workbench_inbox_outbox");
    admin.purgeQueue(BrokerConfiguration.COMMAND,false);admin.purgeQueue(BrokerConfiguration.COMMAND+".dlq",false);
  }
  @AfterEach void closeStreams() { feed.close(); }
  @AfterAll static void removeSecret() throws Exception {
    if(secret!=null) {Files.deleteIfExists(secret);Files.deleteIfExists(secret.resolveSibling(secret.getFileName()+".rabbit"));}
  }
  Map<String,Object> event(String owner) {
    String id=UUID.randomUUID().toString();
    return Json.map("recipient",Json.map("provider","fixture","oid",owner),"source","master-search",
        "eventType","export-completed","eventId",id,"title","CSV export ready","preview","Ready to download",
        "targetPath","/clients/master-search/exports/"+id);
  }
  void send(Map<String,Object> body) {
    var properties=new MessageProperties();properties.setUserId("inbox-fixture");
    properties.setContentType("application/json");properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
    rabbit.send(BrokerConfiguration.EXCHANGE,BrokerConfiguration.COMMAND,
        new Message(Json.encode(Json.map("version",1,"kind","client","body",body)).getBytes(java.nio.charset.StandardCharsets.UTF_8),properties));
  }
  HttpResponse<String> call(String action,Object body,String key) throws Exception {
    var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1/inbox/"+action))
        .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(Json.encode(body)));
    if(key!=null)request.header("X-Inbox-Key",key);
    return http.send(request.build(),HttpResponse.BodyHandlers.ofString());
  }
  int count(String table) {
    String name=switch(table){case "notification"->"workbench_notifications";case "client_receipt"->"workbench_client_notification_receipts";default->throw new IllegalArgumentException();};
    return jdbc.queryForObject("select count(*) from public."+name,Integer.class);
  }

  @Test void brokerToPrivateApiPreservesRecipientReadClearAndDeduplication() throws Exception {
    var alice=event("alice");send(alice);send(alice);send(event("bob"));
    await(()->count("notification")==2 && count("client_receipt")==2);
    var response=call("summary",Json.map("owner","fixture:alice","review",false),KEY);
    assertEquals(200,response.statusCode());var summary=Json.object(Json.decode(response.body()));
    assertEquals(1,summary.get("unreadCount"));var item=Json.objects(summary.get("items")).getFirst();
    assertEquals(200,call("mark",Json.map("owner","fixture:bob","id",item.get("id")),KEY).statusCode());
    assertEquals(1,Json.object(Json.decode(call("summary",Map.of("owner","fixture:alice"),KEY).body())).get("unreadCount"));
    call("mark",Json.map("owner","fixture:alice","id",item.get("id")),KEY);
    assertEquals(0,Json.object(Json.decode(call("summary",Map.of("owner","fixture:alice"),KEY).body())).get("unreadCount"));
    call("clear",Map.of("owner","fixture:alice"),KEY);send(alice);
    await(()->admin.getQueueInfo(BrokerConfiguration.COMMAND).getMessageCount()==0);
    assertEquals(1,count("notification"));assertEquals(2,count("client_receipt"));
  }
  @Test void privateApiRejectsBrowserAndSpoofedRequests() throws Exception {
    assertEquals(401,call("summary",Map.of("owner","fixture:alice"),null).statusCode());
    assertEquals(401,call("publish",event("alice"),"wrong").statusCode());
    var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1/inbox/changes")).GET().build();
    assertEquals(401,http.send(request,HttpResponse.BodyHandlers.ofString()).statusCode());
    assertEquals(0,count("notification"));
    var unsafe=event("alice");unsafe.put("targetPath","https://example.com");
    assertEquals(400,call("publish",unsafe,KEY).statusCode());
  }
  @Test void serviceChangesWakeEachGatewayWithoutSendingNotificationContent() throws Exception {
    var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1/inbox/changes"))
        .header("X-Inbox-Key",KEY).GET().build();
    var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());assertEquals(200,response.statusCode());
    try(var reader=new java.io.BufferedReader(new java.io.InputStreamReader(response.body()))) {
      await(()->!feed.clients.isEmpty());send(event("alice"));
      var next=CompletableFuture.supplyAsync(()-> {
        try {String line;while((line=reader.readLine())!=null)if(line.startsWith("data:"))return line;return "";}
        catch(Exception closed) {return "";}
      });
      assertEquals("data:{\"owner\":\"fixture:alice\"}",next.get(5,TimeUnit.SECONDS));
    }
  }
  @Test void databaseFailureRollsBackReceiptAndParksCommandForRecovery() throws Exception {
    jdbc.execute("create sequence public.fixture_intake_attempts;"
        +"create or replace function public.reject_fixture() returns trigger language plpgsql as 'begin perform nextval(''public.fixture_intake_attempts''); raise exception ''fixture unavailable''; end';"
        +"create trigger reject_fixture before insert on public.workbench_notifications for each row execute function public.reject_fixture()");
    try {
      send(event("alice"));await(()->admin.getQueueInfo(BrokerConfiguration.COMMAND+".dlq").getMessageCount()==1);
      assertEquals(3L,jdbc.queryForObject("select last_value from public.fixture_intake_attempts",Long.class));
      assertEquals(0,count("client_receipt"));assertEquals(0,count("notification"));
    } finally {jdbc.execute("drop trigger reject_fixture on public.workbench_notifications; drop function public.reject_fixture(); drop sequence public.fixture_intake_attempts");}
    Message parked=rabbit.receive(BrokerConfiguration.COMMAND+".dlq",1000);assertNotNull(parked);
    var command=Json.object(Json.decode(new String(parked.getBody(),java.nio.charset.StandardCharsets.UTF_8)));
    send(Json.object(command.get("body")));await(()->count("notification")==1);
  }
  @Test void workflowWatchesKeepAuthorizationVisibilityAndClearReceipts() throws Exception {
    String workflow=UUID.randomUUID().toString();
    var args=Json.map("owner","fixture:alice","review",true,"workflowId",workflow,"watching",true);
    service.query("watch-set",args);
    var event=Json.map("eventId",UUID.randomUUID().toString(),"workflowId",workflow,"createdAt",Instant.now().toString(),
        "workflowName","Fixture workflow","draftVersion",1,"reviewRevision",1);
    assertEquals(1,service.workflow(event));assertEquals(0,service.workflow(event));
    assertEquals(0,Json.object(service.query("summary",Map.of("owner","fixture:alice"))).get("unreadCount"));
    assertEquals(1,Json.object(service.query("summary",args)).get("unreadCount"));
    service.query("clear",args);assertEquals(0,service.workflow(event));assertEquals(0,count("notification"));
    args.put("review",false);assertThrows(InboxException.class,()->service.query("watch-set",args));
  }
  @Test void reusablePublishKeepsResponseShapeAndReceiptsAfterClear() throws Exception {
    var body=event("alice");
    var first=Json.object(Json.decode(call("publish",body,KEY).body()));
    assertEquals(true,first.get("created"));assertNotNull(first.get("notification"));
    call("clear",Map.of("owner","fixture:alice"),KEY);
    var duplicate=Json.object(Json.decode(call("publish",body,KEY).body()));
    assertEquals(false,duplicate.get("created"));assertNull(duplicate.get("notification"));
    assertEquals(0,count("notification"));
  }
  static Map<String,Object> submission(String kind, String... recipients) {
    return Json.map("kind",kind,"eventId",UUID.randomUUID().toString(),"definitionId",UUID.randomUUID().toString(),
        "definitionName","N".repeat(200),"revision",2147483648L,"createdAt",Instant.now().toString(),
        "recipients",List.of(recipients));
  }
  @Test void submissionsDeduplicatePerRecipientAndKeepPublisherScopesSeparate() throws Exception {
    var workflow=submission("WORKFLOW","fixture:alice","fixture:bob","fixture:alice");
    var decision=submission("DECISION","fixture:alice");
    decision.put("eventId",workflow.get("eventId"));
    var first=call("workflow-submission",workflow,KEY);
    assertEquals(200,first.statusCode());
    assertEquals(2,Json.decode(first.body()));
    assertEquals(0,Json.decode(call("workflow-submission",workflow,KEY).body()));
    assertEquals(1,Json.decode(call("workflow-submission",decision,KEY).body()));
    assertEquals(3,count("notification"));

    var unscoped=Json.map("owner","fixture:alice","review",true);
    assertTrue(Json.objects(service.query("list",unscoped)).isEmpty());
    assertEquals(0,Json.object(service.query("summary",unscoped)).get("unreadCount"));
    var scopes=Map.of("WORKFLOW","publishWorkflows","DECISION","publishDecisions");
    for (var event : List.of(workflow,decision)) {
      boolean isWorkflow=event==workflow;
      var access=Json.map("owner","fixture:alice",scopes.get(event.get("kind")),true);
      var other=Json.map("owner","fixture:alice",scopes.get(isWorkflow ? "DECISION" : "WORKFLOW"),true);
      var items=Json.objects(service.query("list",access));
      assertEquals(1,items.size());
      var item=items.getFirst();
      assertEquals("admin-workflows",item.get("source"));
      assertEquals(isWorkflow ? "workflow-submission" : "decision-submission",item.get("eventType"));
      String title=(isWorkflow ? "Workflow" : "Decision table")+" awaiting publication: "+event.get("definitionName");
      assertEquals(title.substring(0,120),item.get("title"));
      assertEquals("Revision R2147483648 was submitted for publication. Open it to review.",item.get("preview"));
      assertEquals("/workflow/"+(isWorkflow ? "workflows" : "decisions")+"/"+event.get("definitionId")+"/edit",item.get("targetPath"));
      var summary=Json.object(service.query("summary",access));
      assertEquals(1,summary.get("unreadCount"));
      assertEquals(items,summary.get("items"));
      other.put("id",item.get("id"));
      assertNull(service.query("mark",other));
      access.put("id",item.get("id"));
      assertNotNull(Json.object(service.query("mark",access)).get("readAt"));
      assertEquals(0,Json.object(service.query("summary",access)).get("unreadCount"));
    }
    service.query("clear",Json.map("owner","fixture:alice","publishWorkflows",true,"publishDecisions",true));
    assertEquals(0,Json.decode(call("workflow-submission",workflow,KEY).body()));
    assertEquals(1,count("notification"));
  }
  @Test void submissionUsesEventTimeAndTrimsAndClipsTheTitleWithoutSplittingEmoji() throws Exception {
    String prefix="Decision table awaiting publication: ";
    String stem="N".repeat(119-prefix.length());
    var body=submission("DECISION","fixture:alice");
    body.put("createdAt","2025-02-03T04:05:06.123456Z");
    body.put("definitionName","  "+stem+"😀 remainder  ");
    var response=call("workflow-submission",body,KEY);
    assertEquals(200,response.statusCode());
    var scope=Json.map("owner","fixture:alice","publishDecisions",true);
    var item=Json.objects(service.query("list",scope)).getFirst();
    assertEquals(body.get("createdAt"),item.get("createdAt"));
    assertEquals(prefix+stem+"😀",item.get("title"));

    body.put("eventId",UUID.randomUUID().toString());
    body.put("definitionName","  Short title  ");
    assertEquals(200,call("workflow-submission",body,KEY).statusCode());
    assertTrue(Json.objects(service.query("list",scope)).stream()
        .anyMatch(row -> (prefix+"Short title").equals(row.get("title"))));
  }
  @Test void bulkActionsOnlyAffectRowsVisibleToTheCurrentScope() throws Exception {
    String owner="fixture:alice", workflowId=UUID.randomUUID().toString();
    var reviewer=Json.map("owner",owner,"review",true);
    var workflowPublisher=Json.map("owner",owner,"publishWorkflows",true);
    var decisionPublisher=Json.map("owner",owner,"publishDecisions",true);
    var noRoles=Json.map("owner",owner);
    service.query("watch-set",Json.map("owner",owner,"review",true,"workflowId",workflowId,"watching",true));
    assertEquals(1,service.workflow(Json.map("eventId",UUID.randomUUID().toString(),"workflowId",workflowId,
        "createdAt",Instant.now().toString(),"workflowName","Review fixture","draftVersion",1,"reviewRevision",1)));
    assertEquals(1,service.workflowSubmission(submission("WORKFLOW",owner)));
    assertEquals(1,service.workflowSubmission(submission("DECISION",owner)));
    service.publish(event("alice"));

    assertEquals(1,service.query("mark-all",noRoles));
    assertEquals(1,service.query("clear",noRoles));
    assertEquals(0,service.query("mark-all",noRoles));
    assertEquals(0,service.query("clear",noRoles));
    for (var scope : List.of(reviewer,workflowPublisher,decisionPublisher)) {
      assertEquals(1,Json.object(service.query("summary",scope)).get("unreadCount"));
      assertEquals(1,service.query("mark-all",scope));
      assertEquals(0,Json.object(service.query("summary",scope)).get("unreadCount"));
      assertEquals(1,service.query("clear",scope));
    }
    assertEquals(0,count("notification"));
  }
  @Test void genericBrokerNotificationsCannotCreatePublicationAlerts() throws Exception {
    var body=event("alice");
    body.put("source","admin-workflows");
    body.put("eventType","workflow-submission");
    body.put("targetPath","/workflow/workflows/"+UUID.randomUUID()+"/edit");
    var properties=new MessageProperties();
    properties.setUserId("inbox-fixture");
    properties.setContentType("application/json");
    rabbit.send(BrokerConfiguration.EXCHANGE,BrokerConfiguration.COMMAND,
        new Message(Json.encode(Json.map("version",1,"kind","notification","body",body))
            .getBytes(java.nio.charset.StandardCharsets.UTF_8),properties));
    await(()->admin.getQueueInfo(BrokerConfiguration.COMMAND+".dlq").getMessageCount()==1);
    assertEquals(0,count("notification"));
  }
  interface Check {boolean ready() throws Exception;}
  static void await(Check check) throws Exception {
    long until=System.nanoTime()+15_000_000_000L;
    while(!check.ready() && System.nanoTime()<until)Thread.sleep(20);
    assertTrue(check.ready(),"expected durable inbox state");
  }
}
