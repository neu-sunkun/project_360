package com.uobkh.workflowplatform.decisiondefinition.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.StringReader;
import java.io.StringWriter;

@Service
public class DecisionDmnService {
    private final DecisionUserOutputs userOutputs;
    public DecisionDmnService(DecisionUserOutputs userOutputs) { this.userOutputs = userOutputs; }
    public PreparedDmn prepare(String xml, String logicalKey, int version, String name) {
        try {
            Document document = parse(xml);
            NodeList decisions = document.getElementsByTagNameNS("*", "decision");
            if (decisions.getLength() != 1) throw invalid("DMN must contain exactly one decision");
            Element decision = (Element) decisions.item(0);
            NodeList tables = decision.getElementsByTagNameNS("*", "decisionTable");
            if (tables.getLength() != 1) throw invalid("DMN decision must contain exactly one Decision Table");
            userOutputs.validate(document);
            String executableKey = logicalKey + "__v" + version;
            decision.setAttribute("id", executableKey);
            decision.setAttribute("name", name);
            return new PreparedDmn(write(document), executableKey);
        } catch (ApiException exception) {
            throw exception;
        } catch (Exception exception) {
            throw invalid("DMN XML could not be parsed: " + exception.getMessage());
        }
    }

    private Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private String write(Document document) throws Exception {
        TransformerFactory factory = TransformerFactory.newInstance();
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        var transformer = factory.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        StringWriter output = new StringWriter();
        transformer.transform(new DOMSource(document), new StreamResult(output));
        return output.toString();
    }

    private ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "DECISION_VALIDATION_FAILED", message);
    }
}
