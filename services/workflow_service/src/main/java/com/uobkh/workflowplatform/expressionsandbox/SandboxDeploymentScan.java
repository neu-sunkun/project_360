package com.uobkh.workflowplatform.expressionsandbox;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.function.Supplier;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.stream.XMLInputFactory;
import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.bpmn.constants.BpmnXMLConstants;
import org.flowable.common.engine.impl.de.odysseus.el.tree.Node;
import org.flowable.common.engine.impl.de.odysseus.el.tree.impl.Builder;
import org.flowable.common.engine.impl.de.odysseus.el.tree.impl.ast.*;
import org.flowable.dmn.api.DmnRepositoryService;
import org.flowable.engine.RepositoryService;
import org.w3c.dom.Element;

/** Offline analysis only: never evaluates expressions or resolves/initializes application classes. */
public final class SandboxDeploymentScan {
    public record Finding(String engine, String definition, String resource, String element, String status, String detail) { }
    private static final String FLOWABLE_NS = BpmnXMLConstants.FLOWABLE_EXTENSIONS_NAMESPACE;
    private static final List<String> FORM_NAMESPACES = List.of(FLOWABLE_NS,
            BpmnXMLConstants.ACTIVITI_EXTENSIONS_NAMESPACE, BpmnXMLConstants.CAMUNDA_EXTENSIONS_NAMESPACE);

    private SandboxDeploymentScan() { }

    public static List<Finding> scan(RepositoryService processes, DmnRepositoryService decisions) {
        List<Finding> findings = new ArrayList<>();
        for (var deployment : processes.createDeploymentQuery().list()) {
            String id = deployment.getId();
            for (String name : processes.getDeploymentResourceNames(id))
                scanResource(id, name, () -> processes.getResourceAsStream(id, name), findings);
        }
        for (var deployment : decisions.createDeploymentQuery().list()) {
            String id = deployment.getId();
            for (String name : decisions.getDeploymentResourceNames(id))
                scanResource(id, name, () -> decisions.getResourceAsStream(id, name), findings);
        }
        return findings;
    }

    static void scanResource(String deployment, String name, Supplier<InputStream> open, List<Finding> findings) {
        if (name.endsWith(".channel") || name.endsWith(".event")) {
            findings.add(new Finding("EVENT", deployment, name, "resource", "REFUSED", "event-registry-disabled"));
            return;
        }
        if (name.endsWith(".form")) {
            findings.add(new Finding("FORM", deployment, name, "resource", "REFUSED", "native-form-engines-disabled"));
            return;
        }
        String engine;
        if (name.endsWith(".bpmn") || name.endsWith(".bpmn20.xml") || name.endsWith(".bpmn.xml")) engine = "BPMN";
        else if (name.endsWith(".dmn") || name.endsWith(".dmn.xml")) engine = "DMN";
        else return;
        try (var resource = open.get()) {
            if (resource == null) throw new IllegalStateException("Repository resource missing");
            var resourceFindings = inspect(engine, name, resource.readAllBytes());
            for (var finding : resourceFindings) findings.add(deployed(finding, deployment));
        } catch (Exception invalid) {
            findings.add(new Finding(engine, deployment, name, "resource", "ERROR", invalid.getClass().getSimpleName()));
        }
    }

    private static Finding deployed(Finding finding, String deployment) {
        return new Finding(finding.engine(), finding.definition() + "#" + deployment, finding.resource(),
                finding.element(), finding.status(), finding.detail());
    }

    static List<Finding> inspect(String engine, String resource, byte[] bytes) throws Exception {
        List<Finding> findings = new ArrayList<>();
        var dom = DocumentBuilderFactory.newInstance();
        dom.setNamespaceAware(true);
        dom.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dom.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dom.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dom.setXIncludeAware(false);
        dom.setExpandEntityReferences(false);
        var builder = dom.newDocumentBuilder();
        builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
        var document = builder.parse(new ByteArrayInputStream(bytes));
        if (engine.equals("BPMN")) {
            var factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
            var reader = factory.createXMLStreamReader(new ByteArrayInputStream(bytes));
            try {
                var model = new BpmnXMLConverter().convertToBpmnModel(reader);
                for (var process : model.getProcesses()) if (process.isExecutable()) {
                    try { SandboxBpmnParseHandler.check(process); }
                    catch (org.flowable.common.engine.api.FlowableException refusal) {
                        findings.add(new Finding(engine, process.getId(), resource, "process", "REFUSED", refusal.getMessage()));
                    }
                }
            } finally { reader.close(); }
        }
        var definitions = document.getElementsByTagNameNS("*", engine.equals("BPMN") ? "process" : "decision");
        for (int i = 0; i < definitions.getLength(); i++) {
            Element definition = (Element) definitions.item(i);
            int before = findings.size();
            expressions(engine, resource, definition.getAttribute("id"), definition, findings);
            if (before == findings.size() && findings.stream().noneMatch(f -> f.definition().equals(definition.getAttribute("id"))))
                findings.add(new Finding(engine, definition.getAttribute("id"), resource, "definition", "STATIC_OK", "runtime-data-types-and-bindings-unverified"));
        }
        return findings;
    }

    private static void expressions(String engine, String resource, String definition, Element element, List<Finding> findings) {
        String id = element.getAttribute("id");
        if (id.isBlank()) id = element.getLocalName();
        if (engine.equals("BPMN")) {
            if (!element.getAttributeNS(FLOWABLE_NS, "eventType").isBlank()
                    || FLOWABLE_NS.equals(element.getNamespaceURI()) && "eventType".equals(element.getLocalName()))
                findings.add(new Finding(engine, definition, resource, id, "REVIEW", "event-registry-disabled"));
            if (FORM_NAMESPACES.stream().anyMatch(ns -> !element.getAttributeNS(ns, "formKey").isBlank()))
                findings.add(new Finding(engine, definition, resource, id, "REVIEW", "native-form-engines-disabled"));
        }
        for (int i = 0; i < element.getAttributes().getLength(); i++) {
            String text = element.getAttributes().item(i).getNodeValue();
            if (text.contains("${") || text.contains("#{")) expression(engine, definition, resource, id, text, findings);
        }
        boolean children = false;
        for (var child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element nested) { children = true; expressions(engine, resource, definition, nested, findings); }
        }
        if (!children) {
            String text = element.getTextContent().trim();
            if (text.contains("${") || text.contains("#{")) expression(engine, definition, resource, id, text, findings);
            else if (engine.equals("DMN") && "text".equals(element.getLocalName()) && !text.isBlank() && !text.equals("-")) {
                String normalized = text.startsWith(".") ? "input" + text
                        : text.matches("^[<>=!].*") ? "input " + text : text;
                expression(engine, definition, resource, id, "${" + normalized + "}", findings);
            }
        }
    }

    private static void expression(String engine, String definition, String resource, String element, String text, List<Finding> findings) {
        Set<String> issues = new LinkedHashSet<>();
        try { walk(new Builder(Builder.Feature.METHOD_INVOCATIONS).build(text).getRoot(), engine, issues); }
        catch (RuntimeException unsupported) { issues.add("REVIEW:expression-syntax-or-DMN-preprocessing"); }
        for (String issue : issues) {
            int separator = issue.indexOf(':');
            findings.add(new Finding(engine, definition, resource, element, issue.substring(0, separator), issue.substring(separator + 1)));
        }
    }

    private static void walk(Node node, String engine, Set<String> issues) {
        if (node instanceof AstIdentifier id) {
            if (id.getName().equals("variableContainer")) issues.add("REFUSED:identifier-variableContainer");
            else if (engine.equals("DMN") && SandboxExpressions.BEANS.containsKey(id.getName())) issues.add("REFUSED:platform-bean-in-DMN");
            else if (!SandboxExpressions.BEANS.containsKey(id.getName())
                    && !Set.of("execution", "task", "authenticatedUserId", "currentTenantId", "input").contains(id.getName()))
                issues.add("REVIEW:requires-variable-" + id.getName());
        }
        if (node instanceof AstMethod method) {
            Node property = method.getChild(0);
            if (property instanceof AstDot dot) {
                String name = dot.toString().substring(2);
                Node base = dot.getChild(0);
                if (base instanceof AstIdentifier id && SandboxExpressions.BEANS.containsKey(id.getName())) {
                    if (!SandboxExpressions.BEANS.get(id.getName()).contains(name)) issues.add("REFUSED:platform-method-" + name);
                    else issues.add("REVIEW:platform-method-position-" + name);
                } else if (!SandboxExpressions.STRING_METHODS.contains(name) && !SandboxExpressions.COLLECTION_METHODS.contains(name)
                        && !SandboxExpressions.MAP_METHODS.contains(name)) issues.add("REFUSED:method-" + name);
                else issues.add("REVIEW:exact-JDK-data-type-required-" + name);
            } else issues.add("REVIEW:dynamic-method-name");
            for (int i = 0; i < property.getCardinality(); i++) walk(property.getChild(i), engine, issues);
            for (int i = 1; i < method.getCardinality(); i++) walk(method.getChild(i), engine, issues);
            return;
        } else if (node instanceof AstDot dot) {
            Node base = dot.getChild(0);
            if (base instanceof AstIdentifier id && Set.of("execution", "task").contains(id.getName()))
                issues.add("REFUSED:opaque-engine-object-property");
            else issues.add("REVIEW:structured-data-property-required");
        } else if (node instanceof AstFunction function) {
            if (!engine.equals("DMN") || !Set.of("date:toDate", "date:addDate", "date:subtractDate", "date:now",
                    "collection:allOf", "collection:anyOf", "collection:noneOf", "collection:notAllOf",
                    "collection:containsAny", "collection:contains", "collection:notContainsAny", "collection:notContains").contains(function.getName()))
                issues.add("REFUSED:function-" + function.getName());
        }
        for (int i = 0; i < node.getCardinality(); i++) walk(node.getChild(i), engine, issues);
    }

    /** A separate command: loopback-only, server-enforced read-only, no Spring application or schedulers. */
    public static void main(String[] args) throws Exception {
        String url = System.getenv("DB_URL");
        if (url == null || !url.matches("jdbc:postgresql://(?:localhost|127\\.0\\.0\\.1|\\[::1])[:][0-9]+/[a-zA-Z0-9_-]+"))
            throw new IllegalArgumentException("Scan requires an explicit local loopback PostgreSQL URL");
        ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME))
                .setLevel(ch.qos.logback.classic.Level.WARN);
        var dataSource = new org.springframework.jdbc.datasource.DriverManagerDataSource(
                url + "?readOnly=true&readOnlyMode=always&currentSchema=flowable&options=-c%20default_transaction_read_only%3Don",
                System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"));
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement();
                var result = statement.executeQuery("SHOW transaction_read_only")) {
            if (!result.next() || !result.getString(1).equals("on")) throw new IllegalStateException("Read-only scan connection required");
            System.out.println("scan_read_only=true");
        }
        var processConfiguration = new org.flowable.engine.impl.cfg.StandaloneProcessEngineConfiguration() {
            // A query-only tool owns no job locks; normal engine shutdown would UPDATE execution locks.
            @Override public Runnable getProcessEngineCloseRunnable() { return () -> { }; }
        };
        processConfiguration.setDataSource(dataSource);
        processConfiguration.setDatabaseSchema("flowable");
        processConfiguration.setDatabaseTablePrefix("flowable.");
        processConfiguration.setTablePrefixIsSchema(true);
        processConfiguration.setDatabaseSchemaUpdate("false");
        processConfiguration.setAsyncExecutorActivate(false);
        processConfiguration.setDisableEventRegistry(true);
        processConfiguration.setDisableIdmEngine(true);
        processConfiguration.setEnableConfiguratorServiceLoader(false);
        var decisionConfiguration = new org.flowable.dmn.engine.impl.cfg.StandaloneDmnEngineConfiguration();
        decisionConfiguration.setDataSource(dataSource);
        decisionConfiguration.setDatabaseSchema("flowable");
        decisionConfiguration.setDatabaseTablePrefix("flowable.");
        decisionConfiguration.setTablePrefixIsSchema(true);
        decisionConfiguration.setDatabaseSchemaUpdate("false");
        decisionConfiguration.setEnableConfiguratorServiceLoader(false);
        var processes = processConfiguration.buildProcessEngine();
        try {
            var decisions = decisionConfiguration.buildDmnEngine();
            try {
            System.out.println("engine\tdefinition\tresource\telement\tstatus\tdetail");
            for (var finding : scan(processes.getRepositoryService(), decisions.getDmnRepositoryService())) {
                System.out.println(String.join("\t", Arrays.asList(finding.engine(), finding.definition(), finding.resource(),
                        finding.element(), finding.status(), finding.detail()).stream()
                        .map(s -> s.replaceAll("[^a-zA-Z0-9_.:#-]", "_")).toList()));
            }
            } finally { decisions.close(); }
        } finally { processes.close(); }
    }
}
