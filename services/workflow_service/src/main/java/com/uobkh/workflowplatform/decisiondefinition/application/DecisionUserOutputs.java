package com.uobkh.workflowplatform.decisiondefinition.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.decisiondefinition.infrastructure.DecisionVersionRepository;
import com.uobkh.workflowplatform.directory.UserDirectory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.w3c.dom.*;
import org.xml.sax.InputSource;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.*;

@Service
public class DecisionUserOutputs {
    public static final String NAMESPACE = "https://uobkh.example/workflow-platform/dmn";
    private final UserDirectory directory;
    private final DecisionVersionRepository versions;

    public DecisionUserOutputs(UserDirectory directory, DecisionVersionRepository versions) {
        this.directory = directory; this.versions = versions;
    }

    /** Validate authoring metadata without adding personal data to immutable DMN rules. */
    public void validate(Document document) {
        List<UserOutput> selections = outputs(document);
        NodeList tables = document.getElementsByTagNameNS("*", "decisionTable");
        if (tables.getLength() != 1) return;
        Element table = (Element) tables.item(0);
        List<Element> columns = children(table, "output");
        for (UserOutput selection : selections) {
            for (Element rule : children(table, "rule")) {
                List<Element> entries = children(rule, "outputEntry");
                if (entries.size() != columns.size()) throw invalid("Each rule must have an entry for every output");
                Element entry = entries.get(selection.index());
                String text = entry.getTextContent().trim();
                if (text.isBlank() || text.equals("null")) continue;
                if (!text.matches("\"[A-Za-z0-9@._-]{1,120}\""))
                    throw invalid("User outputs require a selected directory user or no approver");
                directory.requireAvailable(text.substring(1, text.length() - 1));
            }
        }
    }

    public Map<String, Object> enrich(String executableKey, Map<String, Object> result) {
        var version = versions.findByFlowableDecisionKey(executableKey).orElseThrow(() ->
                invalid("The exact published decision version could not be found"));
        List<UserOutput> selections = outputs(parse(version.getDmnXml()));
        if (selections.isEmpty()) return result;
        Map<String, Object> enriched = new LinkedHashMap<>(result == null ? Map.of() : result);
        for (UserOutput selection : selections) {
            Object value = enriched.get(selection.name());
            if (value == null) {
                enriched.put(selection.name(), null);
                enriched.put(selection.base() + "Name", null);
                enriched.put(selection.base() + "Email", null);
                continue;
            }
            if (!(value instanceof String id) || id.isBlank()) throw invalid("A user output did not return a directory user ID");
            var user = directory.requireAvailable(id);
            enriched.put(selection.base() + "Name", user.name());
            enriched.put(selection.base() + "Email", user.email());
        }
        return enriched;
    }

    Set<String> outputNames(String executableKey) {
        return versions.findByFlowableDecisionKey(executableKey)
                .map(version -> outputs(parse(version.getDmnXml())).stream()
                        .map(UserOutput::name).collect(java.util.stream.Collectors.toUnmodifiableSet()))
                .orElse(Set.of());
    }

    private List<UserOutput> outputs(Document document) {
        NodeList nodes = document.getElementsByTagNameNS("*", "output");
        Set<String> names = new HashSet<>();
        for (int i = 0; i < nodes.getLength(); i++) names.add(((Element) nodes.item(i)).getAttribute("name"));
        List<UserOutput> selections = new ArrayList<>();
        Set<String> generated = new HashSet<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Element output = (Element) nodes.item(i);
            String mode = output.getAttributeNS(NAMESPACE, "userSelection");
            if (mode.isBlank()) continue;
            String name = output.getAttribute("name");
            if (!"directory".equals(mode) || !"string".equals(output.getAttribute("typeRef"))
                    || !name.matches("[A-Za-z_][A-Za-z0-9_]{0,99}"))
                throw invalid("User columns require string type and a valid output variable name");
            String base = name.endsWith("User") ? name.substring(0, name.length() - 4) : name;
            if (base.isBlank()) throw invalid("Choose a descriptive user output name, for example approverUser");
            for (String suffix : List.of("Name", "Email")) {
                String companion = base + suffix;
                if (names.contains(companion) || !generated.add(companion))
                    throw invalid("User name/email output names conflict with another column: " + companion);
            }
            selections.add(new UserOutput(i, name, base));
        }
        return selections;
    }

    private Document parse(String xml) {
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        } catch (Exception exception) { throw invalid("Could not read decision user-selection metadata"); }
    }

    private List<Element> children(Element element, String localName) {
        List<Element> children = new ArrayList<>();
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling())
            if (child instanceof Element item && localName.equals(item.getLocalName())) children.add(item);
        return children;
    }
    private ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "DECISION_USER_OUTPUT_INVALID", message);
    }
    private record UserOutput(int index, String name, String base) { }
}
