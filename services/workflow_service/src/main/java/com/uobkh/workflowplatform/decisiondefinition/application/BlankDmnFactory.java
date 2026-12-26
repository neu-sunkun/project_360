package com.uobkh.workflowplatform.decisiondefinition.application;

import org.springframework.stereotype.Component;

@Component
public class BlankDmnFactory {
    public String create(String key, String name) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/"
                  xmlns:dmndi="https://www.omg.org/spec/DMN/20191111/DMNDI/"
                  xmlns:dc="http://www.omg.org/spec/DMN/20180521/DC/"
                  xmlns:di="http://www.omg.org/spec/DMN/20180521/DI/"
                  id="Definitions_%s" name="%s" namespace="https://uobkh.example/workflow-platform/dmn">
                  <decision id="%s" name="%s">
                    <decisionTable id="DecisionTable_1" hitPolicy="FIRST">
                      <input id="InputClause_1" label="Input">
                        <inputExpression id="LiteralExpression_1" typeRef="string"><text>input</text></inputExpression>
                      </input>
                      <output id="OutputClause_1" label="Result" name="result" typeRef="string" />
                    </decisionTable>
                  </decision>
                </definitions>
                """.formatted(xml(key), xml(name), xml(key), xml(name));
    }

    private String xml(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
