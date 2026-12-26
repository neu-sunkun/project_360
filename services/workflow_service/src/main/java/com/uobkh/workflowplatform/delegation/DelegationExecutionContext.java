package com.uobkh.workflowplatform.delegation;

import java.util.*;
import org.flowable.engine.HistoryService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.springframework.stereotype.Component;
import static com.uobkh.workflowplatform.delegation.DelegationModels.*;

/** Native root history supplies origin; business-key formatting never establishes case ownership. */
@Component
public class DelegationExecutionContext {
    private final HistoryService history;
    public DelegationExecutionContext(HistoryService history) { this.history=history; }
    public record Context(String rootId,String origin,String caseNumber,String businessKey) { }
    public Context resolve(String processId) {
        return com.uobkh.workflowplatform.access.WorkflowCaseAccess.requestValue(DelegationExecutionContext.class.getName()+":"+processId,()->resolveUncached(processId));
    }
    private Context resolveUncached(String processId) {
        if(processId==null)return new Context(null,"UNKNOWN",null,null);
        String current=processId;
        for(int depth=0;depth<64;depth++) {
            String selected=current;
            var process=com.uobkh.workflowplatform.access.WorkflowCaseAccess.history(history,selected);
            if(process==null)return new Context(current,"UNKNOWN",null,null);
            if(process.getSuperProcessInstanceId()!=null){current=process.getSuperProcessInstanceId();continue;}
            String origin=com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions.origin(process);
            String number="CASE".equals(origin)&&process.getReferenceId()!=null&&!process.getReferenceId().isBlank()?process.getBusinessKey():null;
            return new Context(current,origin,number,process.getBusinessKey());
        }
        throw new IllegalStateException("Workflow nesting exceeds supported depth");
    }
    /** Resolve a bounded batch through native public history, including legacy child references. */
    public Map<String,Context> resolveAll(Set<String> processIds) {
        Map<String,HistoricProcessInstance> processes=new HashMap<>();
        Set<String> queried=new HashSet<>(),pending=new HashSet<>(processIds);
        pending.remove(null);
        for(int depth=0;depth<64&&!pending.isEmpty();depth++) {
            queried.addAll(pending);
            var found=history.createHistoricProcessInstanceQuery().processInstanceIds(pending).list();
            pending=new HashSet<>();
            for(var process:found) {
                processes.put(process.getId(),process);
                String parent=process.getSuperProcessInstanceId();
                if(parent!=null&&!queried.contains(parent))pending.add(parent);
            }
        }
        Map<String,Context> result=new HashMap<>();
        for(String id:processIds) {
            if(id==null)continue;
            String current=id;boolean resolved=false;
            for(int depth=0;depth<64;depth++) {
                var process=processes.get(current);
                if(process==null){result.put(id,new Context(current,"UNKNOWN",null,null));resolved=true;break;}
                if(process.getSuperProcessInstanceId()!=null){current=process.getSuperProcessInstanceId();continue;}
                String origin=com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions.origin(process);
                String number="CASE".equals(origin)&&process.getReferenceId()!=null&&!process.getReferenceId().isBlank()?process.getBusinessKey():null;
                result.put(id,new Context(current,origin,number,process.getBusinessKey()));resolved=true;break;
            }
            if(!resolved)throw new IllegalStateException("Workflow nesting exceeds supported depth");
        }
        return result;
    }
    public Page<Audit> enrich(Page<Audit> page) {return enrich(page,Map.of());}
    public Page<Audit> enrich(Page<Audit> page,Map<String,Context> known) {
        Map<String,Context> cache=new HashMap<>();
        return new Page<>(page.items().stream().map(event->{
            String process=event.rootProcessInstanceId()==null?event.processInstanceId():event.rootProcessInstanceId();
            Context context=cache.computeIfAbsent(process,id->id!=null&&known.containsKey(id)?known.get(id):resolve(id));
            return event.withContext(context.origin(),context.caseNumber());
        }).toList(),page.totalElements(),page.page(),page.size());
    }
}
