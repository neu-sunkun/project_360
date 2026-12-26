package com.uobkh.workflowplatform.executionhistory;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowVersionRepository;
import java.util.*;
import java.util.regex.Pattern;
import org.flowable.engine.RepositoryService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Published versions and isolated draft tests have distinct durable engine mappings. */
@Component
public class ExecutionDefinitions {
    public static final String TEST_KEY_PREFIX="authoring_test_";
    public static void requirePublicKey(String key) {
        if(key.toLowerCase(Locale.ROOT).startsWith(TEST_KEY_PREFIX))
            throw new ApiException(HttpStatus.BAD_REQUEST,"WORKFLOW_KEY_RESERVED","The authoring_test_ workflow key prefix is reserved for personal-draft tests");
    }
    private static final String PREFIX = "authoring-test-v1:";
    private static final Pattern CATEGORY = Pattern.compile("^" + PREFIX + "([a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}):([1-9][0-9]{0,15}):([a-f0-9]{64}):([a-f0-9]{64})$");
    private final WorkflowVersionRepository versions;
    private final RepositoryService repository;
    private final JdbcClient jdbc;
    public ExecutionDefinitions(WorkflowVersionRepository versions, RepositoryService repository, JdbcClient jdbc) {
        this.versions=versions;this.repository=repository;this.jdbc=jdbc;
    }
    public record Definition(UUID definitionId, int version, String xml) {}
    private record Revision(UUID draft, long revision) {}
    private record Stored(UUID definition, String hash, String xml) {}
    /** Only isolated draft definitions and their server-written reference establish TEST origin. */
    public static String origin(org.flowable.engine.history.HistoricProcessInstance root) {
        String origin=Objects.toString(root.getReferenceType(),"UNKNOWN");
        if(!"TEST".equals(origin))return origin;
        return root.getProcessDefinitionKey()!=null && root.getProcessDefinitionKey().matches("authoring_test_[a-f0-9]{32}")
            && root.getReferenceId()!=null && root.getReferenceId().matches("draft:[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}:r[1-9][0-9]{0,15}") ? "TEST" : "UNKNOWN";
    }
    public static String testKey(UUID definition) { return TEST_KEY_PREFIX + definition.toString().replace("-", ""); }
    public static String testCategory(UUID draft, long revision, String hash, String executableHash) { return PREFIX + draft + ":" + revision + ":" + hash + ":" + executableHash; }
    public Definition require(String processDefinition) {
        var result=findAll(Set.of(processDefinition)).get(processDefinition);
        if(result==null)throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,"PROCESS_VERSION_MAPPING_NOT_FOUND","Execution definition mapping is unavailable");
        return result;
    }
    public Map<String,Definition> findAll(Set<String> ids) {
        var result=new HashMap<String,Definition>();
        if(ids.isEmpty())return result;
        if(ids.size()>100) {
            var ordered=new ArrayList<>(ids);
            for(int start=0;start<ordered.size();start+=100)result.putAll(findAll(new HashSet<>(ordered.subList(start,Math.min(start+100,ordered.size())))));
            return result;
        }
        for(var version:versions.findAllByFlowableProcessDefinitionIdIn(ids))
            result.put(version.getFlowableProcessDefinitionId(),new Definition(version.getWorkflowDefinitionId(),version.getVersion(),version.getBpmnXml()));
        var missing=new HashSet<>(ids);missing.removeAll(result.keySet());
        if(missing.isEmpty())return result;
        var nativeDefinitions=repository.createProcessDefinitionQuery().processDefinitionIds(missing).list();
        var deploymentIds=nativeDefinitions.stream().map(org.flowable.engine.repository.ProcessDefinition::getDeploymentId).distinct().toList();
        if(deploymentIds.isEmpty())return result;
        var deployments=new HashMap<String,org.flowable.engine.repository.Deployment>();
        repository.createDeploymentQuery().deploymentIds(deploymentIds).list().forEach(d->deployments.put(d.getId(),d));
        var requested=new LinkedHashMap<Revision,String>();
        var references=new HashMap<String,Revision>();
        for(var definition:nativeDefinitions) {
            var deployment=deployments.get(definition.getDeploymentId());
            if(deployment==null||deployment.getCategory()==null||!definition.getKey().equals(deployment.getKey()))continue;
            var match=CATEGORY.matcher(deployment.getCategory());if(!match.matches())continue;
            var revision=new Revision(UUID.fromString(match.group(1)),Long.parseLong(match.group(2)));
            requested.put(revision,match.group(3));references.put(definition.getId(),revision);
        }
        if(requested.isEmpty())return result;
        var clauses=new ArrayList<String>();var parameters=new HashMap<String,Object>();int index=0;
        for(var revision:requested.keySet()) {
            clauses.add("(r.draft_id=:draft"+index+" AND r.revision=:revision"+index+")");
            parameters.put("draft"+index,revision.draft());parameters.put("revision"+index,revision.revision());index++;
        }
        var saved=new HashMap<Revision,Stored>();
        jdbc.sql("SELECT d.definition_id,r.draft_id,r.revision,r.content_sha256,r.content FROM application.authoring_revision r JOIN application.authoring_draft d ON d.id=r.draft_id WHERE d.definition_type='WORKFLOW' AND ("+String.join(" OR ",clauses)+")")
            .params(parameters).query((r,n)->Map.entry(new Revision(r.getObject(2,UUID.class),r.getLong(3)),new Stored(r.getObject(1,UUID.class),r.getString(4),r.getString(5))))
            .list().forEach(entry->saved.put(entry.getKey(),entry.getValue()));
        for(var definition:nativeDefinitions) {
            var revision=references.get(definition.getId());var source=saved.get(revision);
            if(source!=null&&source.hash().equals(requested.get(revision))&&testKey(source.definition()).equals(definition.getKey()))
                result.put(definition.getId(),new Definition(source.definition(),0,source.xml()));
        }
        return result;
    }
}
