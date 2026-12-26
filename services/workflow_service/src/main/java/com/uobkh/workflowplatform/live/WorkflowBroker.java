package com.uobkh.workflowplatform.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Dedicated connection; does not change the existing email RabbitTemplate or its credentials. */
@Component
public class WorkflowBroker {
    public static final String EXCHANGE="workflow-changes",CASE_QUEUE="workflow-changes.cases";
    final Environment env;final ObjectMapper json;
    final AtomicBoolean returned=new AtomicBoolean();
    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.context.ApplicationEventPublisher events;
    Connection connection;Channel publisher;Consumer<WorkflowChanges.Change> subscriber=event->{};
    public WorkflowBroker(Environment env,ObjectMapper json){this.env=env;this.json=json;}
    public boolean enabled(){return env.getProperty("workflow.live.enabled",Boolean.class,false);}
    public synchronized void subscribe(Consumer<WorkflowChanges.Change> subscriber){this.subscriber=subscriber;}
    public synchronized void connect()throws Exception{
        if(connection!=null&&connection.isOpen()&&publisher!=null&&publisher.isOpen())return;
        close();
        var factory=new ConnectionFactory();
        factory.setHost(env.getProperty("workflow.live.rabbit.host","inbox-rabbitmq"));
        factory.setPort(env.getProperty("workflow.live.rabbit.port",Integer.class,5672));
        factory.setUsername(env.getProperty("workflow.live.rabbit.username","workflow-service"));
        factory.setPassword(Files.readString(Path.of(env.getRequiredProperty("workflow.live.rabbit.password-file"))).trim());
        factory.setVirtualHost(env.getProperty("workflow.live.rabbit.virtual-host","/"));
        if(env.getProperty("workflow.live.rabbit.tls",Boolean.class,false)){
            factory.useSslProtocol(javax.net.ssl.SSLContext.getDefault());factory.enableHostnameVerification();
        }
        factory.setConnectionTimeout(3000);factory.setHandshakeTimeout(5000);factory.setRequestedHeartbeat(30);
        factory.setAutomaticRecoveryEnabled(true);factory.setTopologyRecoveryEnabled(true);factory.setNetworkRecoveryInterval(5000);
        try{
        connection=factory.newConnection("workflow-domain-events");
        if(connection instanceof Recoverable recoverable)recoverable.addRecoveryListener(new RecoveryListener(){
            public void handleRecoveryStarted(Recoverable ignored){}
            public void handleRecovery(Recoverable ignored){for(String kind:new String[]{"changes","cases","dependencies","delegation"})events.publishEvent(new WorkflowWakeups.Work(kind));}
        });
        publisher=connection.createChannel();publisher.exchangeDeclare(EXCHANGE,"topic",true);
        publisher.queueDeclare(CASE_QUEUE,true,false,false,Map.of());publisher.queueBind(CASE_QUEUE,EXCHANGE,"workflow.changed");
        publisher.confirmSelect();publisher.addReturnListener(message->returned.set(true));
        Channel receiver=connection.createChannel();String queue="workflow-changes.live."+UUID.randomUUID();
        receiver.queueDeclare(queue,false,true,true,Map.of());receiver.queueBind(queue,EXCHANGE,"workflow.changed");
        receiver.basicConsume(queue,true,(tag,message)->{
            if(message.getBody().length>262144)return;
            try{subscriber.accept(json.readValue(message.getBody(),WorkflowChanges.Change.class));}
            catch(Exception invalid){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Workflow live invalidation could not be delivered; reconciliation retained");}
        },tag->{});
        }catch(Exception failure){close();throw failure;}
    }
    public synchronized void publish(WorkflowChanges.Change event)throws Exception{
        send(EXCHANGE,"workflow.changed",event.id(),json.writeValueAsBytes(event));
    }
    public synchronized void inbox(String kind,String id,Object body)throws Exception{
        send("workbench-inbox","workbench-inbox.notify.v1",id,json.writeValueAsBytes(Map.of("version",1,"kind",kind,"body",body)));
    }
    private void send(String exchange,String routing,String id,byte[] body)throws Exception{
        connect();returned.set(false);
        publisher.basicPublish(exchange,routing,true,new AMQP.BasicProperties.Builder().contentType("application/json")
                .deliveryMode(2).messageId(id).userId(env.getProperty("workflow.live.rabbit.username","workflow-service")).build(),body);
        publisher.waitForConfirmsOrDie(5000);if(returned.get())throw new IllegalStateException("Workflow event was unroutable");
    }
    @jakarta.annotation.PreDestroy public synchronized void close(){
        try{if(connection!=null)connection.close(5000);}catch(Exception ignored){}connection=null;publisher=null;
    }
}
