package com.uobkh.workflowplatform.expressionsandbox;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import com.uobkh.workflowplatform.common.PlatformBpmn;
import org.flowable.bpmn.model.*;
import java.util.*;
import java.util.stream.Stream;
import org.flowable.common.engine.impl.el.VariableContainerWrapper;
import org.flowable.common.engine.impl.identity.Authentication;
import org.flowable.common.engine.impl.tenant.CurrentTenant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:sandbox-review;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(ExpressionSandboxTest.CanaryConfiguration.class)
class SandboxReviewTest {
    @Autowired org.springframework.context.ApplicationContext application;
    @Autowired org.flowable.engine.RepositoryService repository;
    @Autowired org.flowable.engine.ProcessEngine processEngine;
    @Autowired org.flowable.engine.RuntimeService runtime;
    @Autowired org.flowable.dmn.api.DmnRepositoryService dmnRepository;
    @Autowired org.flowable.dmn.api.DmnDecisionService decisions;
    @BeforeEach void reset() { System.clearProperty(ExpressionSandboxTest.CANARY); }
    @AfterEach void untouched() { assertThat(System.getProperty(ExpressionSandboxTest.CANARY)).isNull(); }

    static Stream<Object[]> pureMethods() {
        return Stream.of(new Object[]{"s.startsWith('x')", "xyz", true},
                new Object[]{"s.startsWith('y', 1)", "xyz", true}, new Object[]{"s.endsWith('z')", "xyz", true},
                new Object[]{"s.contains('y')", "xyz", true}, new Object[]{"s.equals('xyz')", "xyz", true},
                new Object[]{"s.equalsIgnoreCase('XYZ')", "xyz", true}, new Object[]{"s.isEmpty()", "", true},
                new Object[]{"s.length()", "xyz", 3}, new Object[]{"s.toUpperCase()", "xyz", "XYZ"},
                new Object[]{"s.toLowerCase()", "XYZ", "xyz"}, new Object[]{"s.trim()", " x ", "x"},
                new Object[]{"s.size()", List.of("x"), 1}, new Object[]{"s.isEmpty()", new ArrayList<>(), true},
                new Object[]{"s.contains('x')", Set.of("x"), true}, new Object[]{"s.containsKey('x')", Map.of("x", 1), true},
                new Object[]{"s.size()", new HashMap<>(Map.of("x", 1)), 1}, new Object[]{"s.isEmpty()", Map.of(), true});
    }
    @ParameterizedTest @MethodSource("pureMethods")
    void permitsPureJdkMethods(String text, Object value, Object expected) {
        for (var manager : List.of(SandboxExpressions.process(name -> null), SandboxExpressions.decision()))
            assertThat(manager.createExpression("${" + text + "}").getValue(new VariableContainerWrapper(Map.of("s", value)))).isEqualTo(expected);
    }

    static Stream<Object[]> unsafeMethods() {
        var tree = new TreeSet<String>((a, b) -> { touch(); return a.compareTo(b); });
        return Stream.of(new Object[]{"s.getClass()", "x", "x"}, new Object[]{"s.hashCode()", "x", "x"},
                new Object[]{"s.containsKey('x')", new CustomMap(), "x"},
                new Object[]{"s.size()", new CustomList(), "x"},
                new Object[]{"s.contains(probe)", new ArrayList<>(List.of("x")), new Callback()},
                new Object[]{"s.containsKey(probe)", new HashMap<>(Map.of("x", 1)), new Callback()},
                new Object[]{"s.startsWith(probe)", "xyz", new Callback()},
                new Object[]{"s.contains('x')", Collections.singletonList(new Callback()), "x"},
                new Object[]{"s.contains('x')", tree, "x"},
                new Object[]{"s.size()", Collections.unmodifiableMap(new CustomMap()), "x"});
    }
    @ParameterizedTest(name = "unsafe method case {index}") @MethodSource("unsafeMethods")
    void refusesMethodsThatCouldInvokeCustomCode(String text, Object value, Object probe) {
        var manager = SandboxExpressions.process(name -> null);
        assertThatThrownBy(() -> manager.createExpression("${" + text + "}")
                .getValue(new VariableContainerWrapper(Map.of("s", value, "probe", probe))))
                .hasStackTraceContaining("Expression sandbox refused");
    }

    @Test void structuredLookupsRequireApprovedStorageClasses() {
        for (var manager : List.of(SandboxExpressions.process(name -> null), SandboxExpressions.decision())) {
            var variables = new VariableContainerWrapper(Map.of(
                    "map", new HashMap<>(Map.of("k", "value")), "list", new ArrayList<>(List.of("value")),
                    "customMap", new CustomMap(), "customList", new CustomList(),
                    "wrapped", Collections.unmodifiableMap(new CustomMap())));
            assertThat(manager.createExpression("${map['k']}").getValue(variables)).isEqualTo("value");
            assertThat(manager.createExpression("${list[0]}").getValue(variables)).isEqualTo("value");
            for (String rejected : List.of("${customMap['k']}", "${customList[0]}", "${wrapped['k']}"))
                assertThatThrownBy(() -> manager.createExpression(rejected).getValue(variables))
                        .hasStackTraceContaining("Expression sandbox refused");
        }
    }

    @Test void readsOrdinaryJsonAndRefusesEmbeddedJavaObjects() throws Exception {
        String json = "{\"items\":[\"value\",17,true]}";
        var jackson2 = new com.fasterxml.jackson.databind.ObjectMapper();
        var jackson3 = new tools.jackson.databind.ObjectMapper();
        var embedded = jackson2.createObjectNode().putPOJO("value", new Callback());
        var manager = SandboxExpressions.decision();
        for (Object tree : List.of(jackson2.readTree(json), jackson3.readTree(json))) {
            var variables = new VariableContainerWrapper(Map.of("data", tree));
            assertThat(manager.createExpression("${data.items[0]}").getValue(variables)).isEqualTo("value");
            assertThat(manager.createExpression("${data.items[1]}").getValue(variables)).isEqualTo(17);
            assertThat(manager.createExpression("${data.items[-1]}").getValue(variables)).isEqualTo(true);
        }
        assertThatThrownBy(() -> manager.createExpression("${data.value}")
                .getValue(new VariableContainerWrapper(Map.of("data", embedded))))
                .hasStackTraceContaining("non-data-json-node");
    }

    @Test void safeMembershipUsesProbeEqualityInStandardContainers() {
        var manager = SandboxExpressions.decision();
        var table = new Hashtable<Object, String>();
        var key = new Callback();
        table.put(key, "value");
        System.clearProperty(ExpressionSandboxTest.CANARY);
        var variables = new VariableContainerWrapper(Map.of("table", table, "items", new ArrayList<>(List.of(key, "value"))));
        assertThat(manager.createExpression("${table.containsKey('missing')}").getValue(variables)).isEqualTo(false);
        assertThat(manager.createExpression("${items.contains('value')}").getValue(variables)).isEqualTo(true);
    }

    @Test void platformHelpersAreCheckedInDocumentationAndExtensionText() {
        var process = new org.flowable.bpmn.model.Process();
        process.setId("test-model");
        var task = new UserTask();
        task.setId("task");
        task.addAttribute(platformAttribute("approvalMode", "GROUP_VOTING"));
        var loop = new MultiInstanceLoopCharacteristics();
        loop.setInputDataItem(PlatformBpmn.VOTING_BEGIN);
        loop.setCompletionCondition(PlatformBpmn.VOTING_FINISHED);
        task.setLoopCharacteristics(loop);
        process.addFlowElement(task);
        assertThatCode(() -> SandboxPlatformExpressions.check(process)).doesNotThrowAnyException();

        task.setDocumentation(PlatformBpmn.VOTING_FINISHED);
        assertThatThrownBy(() -> SandboxPlatformExpressions.check(process)).hasMessageContaining("platformMethod.position");
        task.setDocumentation("Task description");

        var extension = new ExtensionElement();
        extension.setName("fixture");
        extension.setElementText(PlatformBpmn.VOTING_FINISHED);
        task.addExtensionElement(extension);
        assertThatThrownBy(() -> SandboxPlatformExpressions.check(process)).hasMessageContaining("platformMethod.position");
    }

    @Test void reusableHelperRequiresTheSameMetadataAsTheRuntimeGuard() {
        var process = new org.flowable.bpmn.model.Process();
        process.setId("test-model");
        var call = new CallActivity();
        call.setId("call");
        call.addAttribute(platformAttribute("reusableWorkflowId", "fixture"));
        call.addAttribute(platformAttribute("reusableWorkflowVersion", "1"));
        var parameter = new IOParameter();
        parameter.setSourceExpression(PlatformBpmn.REUSABLE_FOR_CALL);
        parameter.setTarget("__reusableOverrides");
        call.getInParameters().add(parameter);
        process.addFlowElement(call);
        assertThatThrownBy(() -> SandboxPlatformExpressions.check(process)).hasMessageContaining("platformMethod.position");
        call.addAttribute(platformAttribute("inputMappings", "[]"));
        assertThatCode(() -> SandboxPlatformExpressions.check(process)).doesNotThrowAnyException();
    }

    @Test void validatesLongLinkedProcessesWithoutWalkingNavigationLinks() {
        var process = new org.flowable.bpmn.model.Process();
        process.setId("test-model");
        UserTask last = null;
        for (int index = 0; index < 4_000; index++) {
            var task = new UserTask();
            task.setId("task" + index);
            task.setParentContainer(process);
            process.addFlowElement(task);
            if (last != null) {
                var flow = new SequenceFlow(last.getId(), task.getId());
                flow.setId("flow" + index);
                flow.setSourceFlowElement(last);
                flow.setTargetFlowElement(task);
                last.getOutgoingFlows().add(flow);
                task.getIncomingFlows().add(flow);
                process.addFlowElement(flow);
            }
            last = task;
        }
        assertThatCode(() -> SandboxPlatformExpressions.check(process)).doesNotThrowAnyException();
    }

    @Test void scannerIsolatesResourceFailuresAndFlagsDisabledFeatures() {
        var findings = new ArrayList<SandboxDeploymentScan.Finding>();
        for (String invalid : List.of("<!DOCTYPE definitions><definitions/>", "<definitions>"))
            SandboxDeploymentScan.scanResource("fixture", "bad.bpmn", () -> bytes(invalid), findings);
        SandboxDeploymentScan.scanResource("fixture", "unreadable.dmn", () -> { throw new IllegalStateException(); }, findings);
        for (String resource : List.of("fixture.channel", "fixture.event", "fixture.form"))
            SandboxDeploymentScan.scanResource("fixture", resource, () -> bytes(""), findings);
        String valid = process("valid", """
                <userTask id="target" flowable:formKey="fixture"/>
                <receiveTask id="event"><extensionElements><flowable:eventType>fixture</flowable:eventType></extensionElements></receiveTask>
                """);
        SandboxDeploymentScan.scanResource("fixture", "valid.bpmn", () -> bytes(valid), findings);
        assertThat(findings.stream().filter(f -> f.status().equals("ERROR"))).hasSize(3);
        assertThat(findings.stream().filter(f -> f.status().equals("REFUSED"))).hasSize(3);
        assertThat(findings.stream().filter(f -> f.status().equals("REVIEW")).map(SandboxDeploymentScan.Finding::detail))
                .containsExactlyInAnyOrder("event-registry-disabled", "native-form-engines-disabled");
    }

    @Test void scannerDistinguishesMethodsFromPropertyReads() throws Exception {
        String xml = process("valid", "<userTask id=\"target\" flowable:assignee=\"${person.name.trim()}\"/>");
        var findings = SandboxDeploymentScan.inspect("BPMN", "valid.bpmn", xml.getBytes(StandardCharsets.UTF_8));
        assertThat(findings).extracting(SandboxDeploymentScan.Finding::detail)
                .containsExactlyInAnyOrder("requires-variable-person", "structured-data-property-required", "exact-JDK-data-type-required-trim");

        String onlyMethod = process("valid", "<userTask id=\"target\" flowable:assignee=\"${person.trim()}\"/>");
        assertThat(SandboxDeploymentScan.inspect("BPMN", "valid.bpmn", onlyMethod.getBytes(StandardCharsets.UTF_8)))
                .extracting(SandboxDeploymentScan.Finding::detail)
                .containsExactlyInAnyOrder("requires-variable-person", "exact-JDK-data-type-required-trim");
    }

    private static ExtensionAttribute platformAttribute(String name, String value) {
        var attribute = new ExtensionAttribute(name, value);
        attribute.setNamespace(PlatformBpmn.APP_NS);
        return attribute;
    }

    private static ByteArrayInputStream bytes(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test void cachesBothManagersAndHonorsTheTextCacheLimit() {
        for (var manager : List.of(SandboxExpressions.process(name -> null), SandboxExpressions.decision())) {
            assertThat(manager.createExpression("${amount > 10}")).isSameAs(manager.createExpression("${amount > 10}"));
            manager.setExpressionTextLengthCacheLimit(3);
            assertThat(manager.createExpression("${amount > 10}")).isNotSameAs(manager.createExpression("${amount > 10}"));
        }
    }

    @Test void exposesOnlyScalarBuiltins() {
        String previousUser = Authentication.getAuthenticatedUserId();
        var tenant = CurrentTenant.getTenantContext();
        String previousTenant = tenant.getTenantId();
        try {
            Authentication.setAuthenticatedUserId("fixture-user"); tenant.setTenantId("fixture-tenant");
            for (var manager : List.of(SandboxExpressions.process(name -> null), SandboxExpressions.decision())) {
                var variables = new VariableContainerWrapper(Map.of("authenticatedUserId", "shadow", "variableContainer", "shadow"));
                assertThat(manager.createExpression("${authenticatedUserId}").getValue(variables)).isEqualTo("fixture-user");
                assertThat(manager.createExpression("${currentTenantId}").getValue(variables)).isEqualTo("fixture-tenant");
                assertThatThrownBy(() -> manager.createExpression("${variableContainer}").getValue(variables))
                        .hasStackTraceContaining("Expression sandbox refused");
                assertThatThrownBy(() -> manager.createExpression("${authenticatedUserId.class}").getValue(variables))
                        .hasStackTraceContaining("Expression sandbox refused");
            }
        } finally { Authentication.setAuthenticatedUserId(previousUser); tenant.setTenantId(previousTenant); }
    }

    @Test void eventRegistryIsAbsentAndChannelResourcesAreInert() {
        assertThat(application.containsBean("eventRegistryEngine")).isFalse();
        assertThat(application.getBeansOfType(org.flowable.eventregistry.impl.EventRegistryEngine.class)).isEmpty();
        assertThat(application.getEnvironment().getProperty("flowable.eventregistry.enabled", Boolean.class)).isFalse();
        assertThat(((org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl) processEngine.getProcessEngineConfiguration())
                .isDisableEventRegistry()).isTrue();
        String xml = process("channelInert", "<userTask id=\"target\"/>");
        var deployment = repository.createDeployment().addString("channel.bpmn20.xml", xml)
                .addString("canary.channel", "{\"key\":\"canary\",\"type\":\"outbound\",\"canary\":\"${securityCanary.touch()}\"}").deploy();
        try { assertThat(repository.createProcessDefinitionQuery().deploymentId(deployment.getId()).count()).isOne(); }
        finally { repository.deleteDeployment(deployment.getId(), true); }
    }

    @Test void dmnInputEntryRetainsDocumentedStringSyntax() {
        var deployment = dmnRepository.createDeployment().addClasspathResource("security/positive-data-methods.dmn").deploy();
        try {
            assertThat(decisions.createExecuteDecisionBuilder().decisionKey("sandboxDataMethods")
                    .variables(Map.of("word", "xyz")).execute()).containsExactly(Map.of("result", true));
        } finally { dmnRepository.deleteDeployment(deployment.getId()); }
    }

    @Test void malformedDmnKeepsFlowablesSchemaDiagnostic() {
        assertThatThrownBy(() -> dmnRepository.createDeployment()
                .addClasspathResource("security/missing-input-expression.dmn").deploy())
                .hasStackTraceContaining("inputExpression").isNotInstanceOf(NullPointerException.class);
    }

    @Test void staticScanDoesNotEvaluateEvenAnUnreachableCanaryCall() throws Exception {
        String xml = process("scanOnly", "<serviceTask id=\"target\" flowable:expression=\"${true ? 1 : securityCanary.touch()}\"/>");
        var findings = SandboxDeploymentScan.inspect("BPMN", "scan.bpmn20.xml", xml.getBytes(StandardCharsets.UTF_8));
        assertThat(findings).anyMatch(f -> f.status().equals("REFUSED") && f.detail().equals("method-touch"));
    }

    @Test void messageStartNamesAreLiteralAtDeploymentAndStart() {
        var deployment = repository.createDeployment().addClasspathResource("security/message-start-canary.bpmn20.xml").deploy();
        try {
            assertThat(runtime.startProcessInstanceByMessage("${securityCanary.touch()}")).isNotNull();
        } finally { repository.deleteDeployment(deployment.getId(), true); }
    }

    @Test void mapExceptionsAreRefusedForEveryAllowedActivityType() {
        for (org.flowable.bpmn.model.Activity activity : List.of(new org.flowable.bpmn.model.ServiceTask(),
                new org.flowable.bpmn.model.CallActivity(), new org.flowable.bpmn.model.UserTask(),
                new org.flowable.bpmn.model.ManualTask(),
                new org.flowable.bpmn.model.ReceiveTask(), new org.flowable.bpmn.model.SubProcess(),
                new org.flowable.bpmn.model.Transaction(), new org.flowable.bpmn.model.AdhocSubProcess(),
                new org.flowable.bpmn.model.EventSubProcess())) {
            activity.setId("target");
            activity.getMapExceptions().add(new org.flowable.bpmn.model.MapExceptionEntry("CANARY",
                    "com.uobkh.workflowplatform.expressionsandbox.ExpressionSandboxTest$StaticCanary", true, null));
            var process = new org.flowable.bpmn.model.Process(); process.setId("guard-model"); process.addFlowElement(activity);
            assertThatThrownBy(() -> SandboxBpmnParseHandler.check(process)).hasMessageContaining("activity.mapException");
        }
    }

    @Test void legacyDefinitionIsRefusedOnReparseAfterCacheEviction() {
        var configuration = new org.flowable.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration();
        configuration.setJdbcUrl("jdbc:h2:mem:legacy-sandbox;DB_CLOSE_DELAY=-1");
        configuration.setDatabaseSchemaUpdate("true"); configuration.setAsyncExecutorActivate(false);
        configuration.setEnableConfiguratorServiceLoader(false);
        var legacy = configuration.buildProcessEngine();
        try {
            var deployment = legacy.getRepositoryService().createDeployment().disableBpmnValidation()
                    .addClasspathResource("security/map-exception-serviceTask.bpmn20.xml").deploy();
            var definition = legacy.getRepositoryService().createProcessDefinitionQuery().deploymentId(deployment.getId()).singleResult();
            configuration.getBpmnParser().getBpmnParserHandlers().getHandlersFor(org.flowable.bpmn.model.Process.class)
                    .addFirst(new SandboxBpmnParseHandler());
            configuration.getProcessDefinitionCache().remove(definition.getId());
            assertThatThrownBy(() -> legacy.getRepositoryService().getProcessDefinition(definition.getId()))
                    .hasStackTraceContaining("Expression sandbox refused activity.mapException");
        } finally { legacy.close(); }
    }

    private static String process(String key, String body) {
        return "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\" xmlns:flowable=\"http://flowable.org/bpmn\" targetNamespace=\"security\"><process id=\""
                + key + "\" isExecutable=\"true\"><startEvent id=\"start\"/><sequenceFlow id=\"s1\" sourceRef=\"start\" targetRef=\"target\"/>" + body + "</process></definitions>";
    }
    private static void touch() { System.setProperty(ExpressionSandboxTest.CANARY, "touched"); }
    static class CustomMap extends HashMap<String, Object> { @Override public boolean containsKey(Object key) { touch(); return false; } }
    static class CustomList extends ArrayList<Object> { @Override public int size() { touch(); return 0; } }
    static class Callback {
        @Override public boolean equals(Object other) { touch(); return false; }
        @Override public int hashCode() { touch(); return 1; }
        @Override public String toString() { touch(); return "canary"; }
    }
}
