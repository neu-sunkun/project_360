package com.uobkh.workflowplatform.workflowdefinition.application;

import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import java.util.*;
import java.nio.charset.StandardCharsets;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Reads/patches application pins only. Deployment, mappings and diagrams remain canonical BPMN. */
@Component
public class DependencyBindings {
    private static final ObjectMapper JSON=new ObjectMapper();
    private final WorkflowBpmnService bpmn;
    public DependencyBindings(WorkflowBpmnService bpmn) { this.bpmn = bpmn; }
    public record Binding(String elementId, String kind, UUID dependencyId, int version) { }
    public List<Binding> read(String xml) {
        try {
            var document = bpmn.parse(xml);
            List<Binding> result = new ArrayList<>();
            for (String type : List.of("businessRuleTask", "callActivity")) {
                var nodes = document.getElementsByTagNameNS(WorkflowBpmnService.BPMN_NS, type);
                for (int i=0; i<nodes.getLength(); i++) {
                    var element = (Element) nodes.item(i);
                    String kind = type.equals("callActivity") ? "REUSABLE" : "DMN";
                    String id = element.getAttributeNS(WorkflowBpmnService.APP_NS, idAttribute(kind));
                    String version = element.getAttributeNS(WorkflowBpmnService.APP_NS, versionAttribute(kind));
                    // Incomplete bindings are normal while an author is modeling.
                    try {
                        int number = Integer.parseInt(version);
                        if (number > 0) result.add(new Binding(element.getAttribute("id"), kind, UUID.fromString(id), number));
                    } catch (IllegalArgumentException ignored) { }
                }
            }
            var all=document.getElementsByTagNameNS(WorkflowBpmnService.BPMN_NS,"*");
            for(int i=0;i<all.getLength();i++) {
                var element=(Element)all.item(i);
                String action=element.getAttributeNS(WorkflowBpmnService.APP_NS,"action");
                if(Set.of("SEND_NOTIFICATION","SEND_REMINDER").contains(action)) {
                    template(result,element.getAttribute("id"),"EMAIL_TEMPLATE",
                            element.getAttributeNS(WorkflowBpmnService.APP_NS,"notificationTemplateKey"),element.getAttributeNS(WorkflowBpmnService.APP_NS,"notificationTemplateVersion"));
                    if(action.equals("SEND_REMINDER") && element.getAttributeNS(WorkflowBpmnService.APP_NS,"reminderEndAction").equals("FINAL_THEN_REJECT"))
                        template(result,element.getAttribute("id"),"EMAIL_FINAL",element.getAttributeNS(WorkflowBpmnService.APP_NS,"reminderFinalTemplateKey"),element.getAttributeNS(WorkflowBpmnService.APP_NS,"reminderFinalTemplateVersion"));
                }
                if(element.getLocalName().equals("callActivity")) {
                    var overrides=ReusableOverrides.parse(element.getAttributeNS(WorkflowBpmnService.APP_NS,"elementOverrides"));
                    for(var item:overrides)if(item.property().equals("notificationTemplateKey"))
                        overrides.stream().filter(v->v.elementId().equals(item.elementId()) && v.property().equals("notificationTemplateVersion")).findFirst()
                                .ifPresent(v->template(result,overrideSlot(element.getAttribute("id"),item.elementId()),"EMAIL_OVERRIDE",item.value(),v.value()));
                }
            }
            return result;
        } catch (Exception e) { throw WorkflowExceptions.validation("Dependency references could not be read from BPMN"); }
    }
    public String patch(String xml, Map<Binding, Integer> changes) {
        if (changes.isEmpty()) return xml;
        try {
            var document = bpmn.parse(xml);
            var nodes = document.getElementsByTagNameNS(WorkflowBpmnService.BPMN_NS, "*");
            for (int i=0; i<nodes.getLength(); i++) {
                var element = (Element) nodes.item(i);
                for (var change : changes.entrySet()) {
                    var pin = change.getKey();
                    if(pin.kind().equals("EMAIL_OVERRIDE")) {
                        patchOverrides(element,pin,change.getValue());
                        continue;
                    }
                    if (pin.elementId().equals(element.getAttribute("id"))
                            && pin.dependencyId().equals(dependencyId(pin.kind(),element.getAttributeNS(WorkflowBpmnService.APP_NS, idAttribute(pin.kind()))))
                            && Integer.toString(pin.version()).equals(element.getAttributeNS(WorkflowBpmnService.APP_NS, versionAttribute(pin.kind())))) {
                        element.setAttributeNS(WorkflowBpmnService.APP_NS, "app:"+versionAttribute(pin.kind()), change.getValue().toString());
                    }
                }
            }
            return bpmn.write(document);
        } catch (Exception e) { throw WorkflowExceptions.validation("Dependency versions could not be updated in BPMN"); }
    }
    public static UUID templateId(String key) { return UUID.nameUUIDFromBytes(("email-template:"+key).getBytes(StandardCharsets.UTF_8)); }
    private static UUID dependencyId(String kind,String value) {
        if(kind.startsWith("EMAIL_"))return templateId(value);
        try{return UUID.fromString(value);}catch(IllegalArgumentException invalid){return null;}
    }
    private static String overrideSlot(String call,String child) {
        return "email-override:"+UUID.nameUUIDFromBytes((call+"/"+child).getBytes(StandardCharsets.UTF_8));
    }
    private static void template(List<Binding> result,String slot,String kind,String key,String version) {
        if(key==null || !key.matches("[a-z0-9][a-z0-9._-]{1,99}"))return;
        try{int number=Integer.parseInt(version);if(number>0)result.add(new Binding(slot,kind,templateId(key),number));}
        catch(NumberFormatException incomplete){/* Incomplete or runtime expression pins are not static dependencies. */}
    }
    private static void patchOverrides(Element element,Binding pin,int target) throws Exception {
        if(!element.getLocalName().equals("callActivity"))return;
        var values=new ArrayList<>(ReusableOverrides.parse(element.getAttributeNS(WorkflowBpmnService.APP_NS,"elementOverrides")));
        boolean changed=false;
        for(int i=0;i<values.size();i++) {
            var item=values.get(i);
            if(!item.property().equals("notificationTemplateVersion") || !overrideSlot(element.getAttribute("id"),item.elementId()).equals(pin.elementId()) || !item.value().equals(Integer.toString(pin.version())))continue;
            boolean matches=values.stream().anyMatch(v->v.elementId().equals(item.elementId()) && v.property().equals("notificationTemplateKey") && templateId(v.value()).equals(pin.dependencyId()));
            if(matches){values.set(i,new ReusableOverrides.Override(item.elementId(),item.property(),Integer.toString(target)));changed=true;}
        }
        if(changed)element.setAttributeNS(WorkflowBpmnService.APP_NS,"app:elementOverrides",JSON.writeValueAsString(values));
    }
    private static String idAttribute(String kind) { return switch(kind) {
        case "DMN"->"decisionDefinitionId";case "EMAIL_TEMPLATE"->"notificationTemplateKey";case "EMAIL_FINAL"->"reminderFinalTemplateKey";default->"reusableWorkflowId";
    }; }
    private static String versionAttribute(String kind) { return switch(kind) {
        case "DMN"->"decisionVersion";case "EMAIL_TEMPLATE"->"notificationTemplateVersion";case "EMAIL_FINAL"->"reminderFinalTemplateVersion";default->"reusableWorkflowVersion";
    }; }
}
