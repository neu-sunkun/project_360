package com.uobkh.workflowplatform.directory;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.workflowplatform.decisiondefinition.api.*;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {"user-directory.provider=disabled", "spring.datasource.url=jdbc:h2:mem:entra;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("test")
@Import(EntraDmnAcceptanceTest.Transport.class)
class EntraDmnAcceptanceTest {
    @TestConfiguration static class Transport {
        static String email = "alice@example.com";
        @Bean(destroyMethod = "stop") MockGraph mockGraph() throws Exception { return new MockGraph(); }
        @Bean @Primary UserDirectory testDirectory(MockGraph mock) {
            return new EntraUserDirectory(EntraUserDirectoryTest.TENANT, EntraUserDirectoryTest.APP, "test-secret",
                    HttpClient.newHttpClient(), URI.create(mock.base + "/token"), mock.base + "/v1.0");
        }
    }
    static class MockGraph {
        final HttpServer server;
        final String base;
        MockGraph() throws Exception {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            base = "http://127.0.0.1:" + server.getAddress().getPort();
            server.createContext("/token", exchange -> EntraUserDirectoryTest.respond(exchange, 200,
                    "{\"access_token\":\"mock-token\",\"expires_in\":3600}"));
            server.createContext("/v1.0/users", exchange -> EntraUserDirectoryTest.respond(exchange, 200,
                    "{\"id\":\"" + EntraUserDirectoryTest.OBJECT + "\",\"displayName\":\"Alice Entra\",\"mail\":\""
                            + Transport.email + "\",\"accountEnabled\":true}"));
            server.start();
        }
        public void stop() { server.stop(0); }
    }
    @Autowired DecisionDefinitionService decisions;
    @Autowired WorkflowDefinitionService workflows;
    @Autowired WorkflowExecutionService executions;
    @Autowired TaskService tasks;
    @Autowired JdbcClient jdbc;

    @Test void resolvesGraphContactsFromPinnedDmnAssignsStableUserAndQueuesCurrentEmail() {
        String key = "entra_" + UUID.randomUUID().toString().replace("-", "");
        var decision = decisions.create(new CreateDecisionRequest("Entra selection", key, null), "test");
        String dmn = "<definitions xmlns=\"https://www.omg.org/spec/DMN/20191111/MODEL/\" xmlns:directory=\"https://uobkh.example/workflow-platform/dmn\" id=\"defs\" name=\"Entra\" namespace=\"test\">"
                + "<decision id=\"decision\" name=\"Entra\"><decisionTable id=\"table\" hitPolicy=\"FIRST\">"
                + "<input id=\"input\"><inputExpression id=\"expr\" typeRef=\"number\"><text>amount</text></inputExpression></input>"
                + "<output id=\"output\" name=\"approverUser\" typeRef=\"string\" directory:userSelection=\"directory\"/>"
                + "<rule id=\"rule\"><inputEntry id=\"in\"><text>-</text></inputEntry><outputEntry id=\"out\"><text>&quot;"
                + EntraUserDirectoryTest.ID + "&quot;</text></outputEntry></rule></decisionTable></decision></definitions>";
        decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(dmn, decision.draft().lockVersion()));
        decisions.publish(decision.definition().id(), "test");
        assertThat(decisions.evaluate(new EvaluateDecisionRequest(key, 1, Map.of("amount", 12))).outputs())
                .containsEntry("approverUser", EntraUserDirectoryTest.ID).containsEntry("approverEmail", "alice@example.com");
        Transport.email = "changed@example.com";
        var workflow = workflows.create(new CreateWorkflowRequest("Entra flow", key, WorkflowType.MAIN, null), "test");
        String bpmn = "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\" xmlns:app=\"https://uobkh.example/workflow-platform/bpmn\" targetNamespace=\"test\">"
                + "<process id=\"" + key + "\" isExecutable=\"true\"><startEvent id=\"start\"/><businessRuleTask id=\"route\" name=\"Select approver\" app:decisionDefinitionId=\""
                + decision.definition().id() + "\" app:decisionVersion=\"1\" app:inputMappings='[{\"source\":\"amount\",\"target\":\"amount\"}]' app:outputMappings='[{\"source\":\"approverUser\",\"target\":\"approverUser\"},{\"source\":\"approverName\",\"target\":\"approverName\"},{\"source\":\"approverEmail\",\"target\":\"approverEmail\"}]'/>"
                + "<serviceTask id=\"notify\" name=\"Notify approver\" app:activityType=\"INTERNAL\" app:action=\"SEND_NOTIFICATION\" app:notificationTemplateKey=\"workflow.directory-test\" app:notificationTemplateVersion=\"1\" app:notificationTo=\"${approverEmail}\" app:notificationRecipientName=\"${approverName}\" app:notificationDataMappings='[{\"source\":\"${approverName}\",\"target\":\"name\"}]'/>"
                + "<userTask id=\"approve\" name=\"Review request\" app:assignee=\"${approverUser}\"/><endEvent id=\"end\"/>"
                + "<sequenceFlow id=\"f1\" sourceRef=\"start\" targetRef=\"route\"/><sequenceFlow id=\"f2\" sourceRef=\"route\" targetRef=\"notify\"/>"
                + "<sequenceFlow id=\"f3\" sourceRef=\"notify\" targetRef=\"approve\"/><sequenceFlow id=\"f4\" sourceRef=\"approve\" targetRef=\"end\"/></process></definitions>";
        workflows.saveDraft(workflow.definition().id(), new SaveDraftRequest(bpmn, workflow.draft().lockVersion()));
        workflows.publish(workflow.definition().id(), "test");
        var instance = executions.start(new StartProcessRequest(key, 1, key, Map.of("amount", 12)));
        assertThat(tasks.createTaskQuery().processInstanceId(instance.processInstanceId()).singleResult().getAssignee())
                .isEqualTo(EntraUserDirectoryTest.ID);
        assertThat(jdbc.sql("select payload from application.notification_outbox where aggregate_id = :id")
                .param("id", instance.processInstanceId()).query(String.class).single())
                .contains("changed@example.com", "Alice Entra").doesNotContain("alice@example.com", "test-secret", "mock-token");
        assertThat(decisions.versionResponse(decision.definition().id(), 1).dmnXml()).doesNotContain("changed@example.com");
    }
}
