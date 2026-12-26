package com.uobkh.workflowplatform.expressionsandbox;

import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import org.flowable.dmn.api.DmnDecisionService;
import org.flowable.dmn.api.DmnRepositoryService;
import org.flowable.engine.*;
import org.flowable.engine.delegate.*;
import org.flowable.task.service.delegate.DelegateTask;
import org.flowable.task.service.delegate.TaskListener;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:expression-sandbox;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(ExpressionSandboxTest.CanaryConfiguration.class)
class ExpressionSandboxTest {
    static final String CANARY = "expression.sandbox.canary";
    static final String SENTINEL = "SensitiveCanarySentinel937";
    @Autowired RepositoryService repository;
    @Autowired RuntimeService runtime;
    @Autowired TaskService tasks;
    @Autowired DmnRepositoryService dmnRepository;
    @Autowired DmnDecisionService decisions;
    @Autowired ProcessEngine engine;
    @Autowired org.springframework.context.ApplicationContext application;
    @Autowired org.springframework.jdbc.core.simple.JdbcClient jdbc;
    static final List<String> results = new ArrayList<>();
    private final ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> warnings =
            new ch.qos.logback.core.read.ListAppender<>();

    static Stream<String[]> attacks() throws Exception {
        try (var lines = Files.lines(Path.of("src/test/resources/security/attacks.tsv"))) {
            return lines.skip(1).map(line -> line.split("\t")).toList().stream();
        }
    }

    @BeforeEach void resetCanary() {
        System.clearProperty(CANARY);
        warnings.start();
        ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(SandboxRefusal.class)).addAppender(warnings);
    }

    @AfterEach void stopLogCapture() {
        ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(SandboxRefusal.class)).detachAppender(warnings);
        warnings.stop();
    }

    @AfterAll static void saveResults() throws Exception {
        Files.write(Path.of("target/security-results.tsv"), results);
        System.clearProperty(CANARY);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("attacks")
    void refusesDirectEngineAttack(String file, String position, String style, String expected) {
        String actual = "deploy";
        Throwable refusal = null;
        String deployment = null;
        String childDeployment = null;
        long votingBefore = jdbc.sql("SELECT count(*) FROM application.approval_vote_stage").query(Long.class).single();
        long notificationsBefore = jdbc.sql("SELECT count(*) FROM application.notification_outbox").query(Long.class).single();
        boolean dmn = file.endsWith(".dmn");
        Map<String, Object> variables = new HashMap<>(Map.of("amount", 100, "items", List.of("one", "two"),
                "customer", new HashMap<>(Map.of("tier", "GOLD")), "ordinary", new Ordinary(),
                "_FLOWABLE_SKIP_EXPRESSION_ENABLED", true, "member", SENTINEL, "array", new String[]{"one"}));
        if (file.equals("json-method.bpmn20.xml"))
            variables.put("customer", new tools.jackson.databind.ObjectMapper().createObjectNode().put("tier", "GOLD"));
        try {
            if (dmn) {
                deployment = dmnRepository.createDeployment().addClasspathResource("security/" + file).deploy().getId();
                actual = "evaluation";
                var decision = dmnRepository.createDecisionQuery().deploymentId(deployment).singleResult();
                var audit = decisions.createExecuteDecisionBuilder().decisionKey(decision.getKey()).variables(variables).executeWithAuditTrail();
                if (Boolean.TRUE.equals(audit.isFailed())) refusal = audit.getException();
            } else {
                // Child is also deployed directly, so call-activity mappings are exercised without application services.
                if (file.contains("call-")) childDeployment = deployChild();
                // Security must still hold when the caller skips Flowable's optional semantic validator.
                deployment = repository.createDeployment().disableBpmnValidation()
                        .addClasspathResource("security/" + file).deploy().getId();
                actual = "evaluation";
                var definition = repository.createProcessDefinitionQuery().deploymentId(deployment).singleResult();
                var instance = runtime.startProcessInstanceByKey(definition.getKey(), variables);
                for (var task : tasks.createTaskQuery().processInstanceId(instance.getId()).list()) tasks.complete(task.getId());
                if (file.contains("call-")) {
                    for (var child : runtime.createProcessInstanceQuery().superProcessInstanceId(instance.getId()).list())
                        for (var task : tasks.createTaskQuery().processInstanceId(child.getId()).list()) tasks.complete(task.getId());
                }
            }
        } catch (Throwable error) {
            refusal = error;
        } finally {
            boolean untouched = System.getProperty(CANARY) == null;
            results.add(file + "\t" + position + "\t" + style + "\t" + expected + "\t" + actual
                    + "\t" + untouched + "\t" + (refusal != null));
            if (deployment != null) {
                if (dmn) dmnRepository.deleteDeployment(deployment);
                else repository.deleteDeployment(deployment, true);
            }
            if (childDeployment != null) repository.deleteDeployment(childDeployment, true);
        }
        assertThat(System.getProperty(CANARY)).as("canary for %s", file).isNull();
        assertThat(refusal).as("attack must be refused: %s", file).isNotNull();
        assertThat(refusal).hasStackTraceContaining("Expression sandbox refused").hasMessageNotContaining(SENTINEL);
        assertThat(warnings.list).hasSize(1);
        assertThat(warnings.list.getFirst().getFormattedMessage()).contains("definition=attack_", "element=", "identifier=")
                .doesNotContain("GOLD", "touched", SENTINEL);
        assertThat(actual).isEqualTo(expected);
        assertThat(variables.get("customer")).isNotEqualTo(Map.of("tier", "touched"));
        assertThat(jdbc.sql("SELECT count(*) FROM application.approval_vote_stage").query(Long.class).single()).isEqualTo(votingBefore);
        assertThat(jdbc.sql("SELECT count(*) FROM application.notification_outbox").query(Long.class).single()).isEqualTo(notificationsBefore);
    }

    private String deployChild() {
        return repository.createDeployment().addString("sandbox-child.bpmn20.xml", process("sandboxChild",
                "<userTask id=\"target\"/>" )).deploy().getId();
    }

    static Stream<Object[]> positives() {
        return Stream.of(new Object[]{"amount > 10000", Map.of("amount", 12000), true},
                new Object[]{"approverUser", Map.of("approverUser", "alice"), "alice"},
                new Object[]{"status == 'APPROVED' && urgent", Map.of("status", "APPROVED", "urgent", true), true},
                new Object[]{"customer.tier", Map.of("customer", Map.of("tier", "GOLD")), "GOLD"},
                new Object[]{"customer.tier", Map.of("customer", new tools.jackson.databind.ObjectMapper().createObjectNode().put("tier", "GOLD")), "GOLD"},
                new Object[]{"customer.tier", Map.of("customer", new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("tier", "GOLD")), "GOLD"},
                new Object[]{"items[0]", Map.of("items", List.of("first")), "first"},
                new Object[]{"items[1]", Map.of("items", new String[]{"first", "second"}), "second"},
                new Object[]{"customer['class']", Map.of("customer", Map.of("class", "data")), "data"});
    }

    @ParameterizedTest(name = "positive {0}") @MethodSource("positives")
    void permitsDataExpressions(String expression, Map<String, Object> variables, Object expected) {
        String xml = process("sandboxPositive", "<serviceTask id=\"target\" flowable:expression=\"${"
                + expression.replace("&", "&amp;").replace("<", "&lt;")
                + "}\" flowable:resultVariable=\"result\"/><sequenceFlow id=\"s2\" sourceRef=\"target\" targetRef=\"wait\"/><userTask id=\"wait\"/>");
        var deployment = repository.createDeployment().addString("positive.bpmn20.xml", xml).deploy();
        try {
            var instance = runtime.startProcessInstanceByKey("sandboxPositive", variables);
            assertThat(runtime.getVariable(instance.getId(), "result")).isEqualTo(expected);
        } finally { repository.deleteDeployment(deployment.getId(), true); }
    }

    @Test void permitsDmnComparisonsAndStandardFunctions() {
        String[] expressions = {"date:toDate('2026-01-01')", "date:now()",
                "date:addDate(date:toDate('2026-01-01'), 0, 0, 1)",
                "date:subtractDate(date:toDate('2026-01-02'), 0, 0, 1)",
                "collection:anyOf(items, 'one')"};
        var manager = SandboxExpressions.decision();
        manager.setFunctionDelegates(List.of(new org.flowable.dmn.engine.impl.el.FlowableToDateFunctionDelegate(),
                new org.flowable.dmn.engine.impl.el.FlowableCurrentDateFunctionDelegate(),
                new org.flowable.dmn.engine.impl.el.FlowableAddDateFunctionDelegate(),
                new org.flowable.dmn.engine.impl.el.FlowableSubtractDateFunctionDelegate(),
                new org.flowable.dmn.engine.impl.el.CollectionsFunctionDelegate()));
        for (String expression : expressions) assertThat(manager.createExpression("${" + expression + "}")
                .getValue(new org.flowable.common.engine.impl.el.VariableContainerWrapper(Map.of("items", List.of("one"))))).isNotNull();
    }

    @Test void permitsFunctionsThroughTheDmnEngine() {
        var deployment = dmnRepository.createDeployment().addClasspathResource("security/positive-functions.dmn").deploy();
        try {
            assertThat(decisions.createExecuteDecisionBuilder().decisionKey("sandboxFunctions")
                    .variables(Map.of("amount", 12000, "items", List.of("one"))).execute())
                    .containsExactly(Map.of("result", true));
        } finally { dmnRepository.deleteDeployment(deployment.getId()); }
    }

    @Test void processVariablesCannotReplacePlatformBeans() {
        var configuration = (org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl) engine.getProcessEngineConfiguration();
        assertThat(configuration.getExpressionManager().createExpression("${internalActivityDelegate}")
                .getValue(new org.flowable.common.engine.impl.el.VariableContainerWrapper(
                        Map.of("internalActivityDelegate", "untrusted variable"))))
                .isSameAs(application.getBean("internalActivityDelegate"));
    }

    static Stream<String> nativeForms() { return Stream.of("start", "task"); }

    @ParameterizedTest(name = "native {0} form") @MethodSource("nativeForms")
    void refusesNativeFormRendering(String kind) {
        var deployment = repository.createDeployment()
                .addClasspathResource("security/form-" + kind + ".bpmn20.xml")
                .addClasspathResource("security/canary.form").deploy();
        try {
            var definition = repository.createProcessDefinitionQuery().deploymentId(deployment.getId()).singleResult();
            var instance = runtime.startProcessInstanceById(definition.getId(), Map.of("ordinary", new Ordinary()));
            var task = tasks.createTaskQuery().processInstanceId(instance.getId()).singleResult();
            for (String renderer : Arrays.asList(null, "juel")) {
                assertThatThrownBy(() -> {
                    if (kind.equals("start")) engine.getFormService().getRenderedStartForm(definition.getId(), renderer);
                    else engine.getFormService().getRenderedTaskForm(task.getId(), renderer);
                }).isInstanceOf(org.flowable.common.engine.api.FlowableException.class).hasMessageContaining("No formEngine");
            }
            // Form keys remain usable as platform metadata even though native rendering is disabled.
            if (kind.equals("task")) assertThat(task.getFormKey()).isEqualTo("security/canary.form");
            assertThat(System.getProperty(CANARY)).isNull();
        } finally { repository.deleteDeployment(deployment.getId(), true); }
    }

    private static String process(String key, String body) {
        return "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\" xmlns:flowable=\"http://flowable.org/bpmn\" targetNamespace=\"security\">"
                + "<process id=\"" + key + "\" isExecutable=\"true\"><startEvent id=\"start\"/>"
                + "<sequenceFlow id=\"s1\" sourceRef=\"start\" targetRef=\"target\"/>" + body + "</process></definitions>";
    }

    public static class Ordinary implements Serializable {
        public String getName() { System.setProperty(CANARY, "touched"); return "unsafe"; }
    }

    public static class Canary implements JavaDelegate, ExecutionListener, TaskListener {
        public Canary() { touch(); }
        public String touch() { System.setProperty(CANARY, "touched"); return "touched"; }
        public void execute(DelegateExecution execution) { touch(); }
        public void notify(DelegateExecution execution) { touch(); }
        public void notify(DelegateTask task) { touch(); }
    }
    public static class StaticCanary extends RuntimeException {
        static { System.setProperty(CANARY, "touched"); }
    }
    @TestConfiguration static class CanaryConfiguration {
        @Bean Canary sandboxCanary() { return new Canary(); }
        @Bean Canary securityCanary() { return new Canary(); }
    }
}
