package com.workbench.export;
import com.workbench.servicebridge.FeatureHttp;import com.workbench.security.User;import com.workbench.shared.*;
import java.util.*;import java.util.function.*;import org.springframework.stereotype.Component;
@Component public class ReportAdapters {
 final FeatureHttp http;final Env env;final Map<String,ReportDefinition> extensions=new LinkedHashMap<>();
 public ReportAdapters(FeatureHttp http,Env env,org.springframework.beans.factory.ObjectProvider<ReportDefinition> definitions){this.http=http;this.env=env;definitions.orderedStream().forEach(d->{if(!d.key().matches("[a-z][a-z0-9-]{1,63}")||d.version()<1||List.of("master-search","pdpa-audit","rws-accounts","cdb-history").contains(d.key())||extensions.putIfAbsent(d.key(),d)!=null)throw new IllegalStateException("Invalid report definition");});}
 String base(String key){return switch(key){case "master-search"->env.get("MASTERSEARCH_SERVICE_URL","http://mastersearch-service:8080");case "pdpa-audit"->env.get("INHOUSESYSTEMS_SERVICE_URL",env.get("PDPA_SERVICE_URL","http://inhousesystems-service:8080"));case "rws-accounts"->env.get("INHOUSESYSTEMS_SERVICE_URL","http://inhousesystems-service:8080");case "cdb-history"->env.get("CDB_SERVICE_URL","http://cdb-service:8080");default->throw ApiException.bad("Unsupported export report type");};}
 Map<String,Object> request(String key,Map<String,Object> spec,String cutoff){return Json.map("reportType",key,"parameters",spec,"cutoff",cutoff);}
 Object call(String key,String action,Map<String,Object> spec,String cutoff,User user){return http.call(base(key)+"/internal/reports/"+action,request(key,spec,cutoff),user);}
 public int version(String key){if(extensions.containsKey(key))return extensions.get(key).version();base(key);return 1;}
 public Object list(){var list=new ArrayList<Object>();for(String key:List.of("master-search","pdpa-audit","rws-accounts","cdb-history"))list.add(Json.map("key",key,"version",1));extensions.values().forEach(d->list.add(Json.map("key",d.key(),"version",d.version())));return list;}
 public Map<String,Object> validate(String key,Map<String,Object> spec){return validate(key,spec,null);}
 public Map<String,Object> validate(String key,Map<String,Object> spec,User user){return extensions.containsKey(key)?extensions.get(key).validate(spec,user):Json.object(call(key,"validate",spec,null,user));}
 public List<Map<String,Object>> columns(String key,Map<String,Object> spec){return extensions.containsKey(key)?extensions.get(key).columns(spec):Json.objects(call(key,"columns",spec,null,null));}
 public String cutoff(String key,Map<String,Object> spec){return extensions.containsKey(key)?null:Json.nullableText(call(key,"cutoff",spec,null,null));}
 public Long count(String key,Map<String,Object> spec,String cutoff){Object value=extensions.containsKey(key)?extensions.get(key).estimate(spec):call(key,"count",spec,cutoff,null);return value==null?null:((Number)value).longValue();}
 public void execute(String key,Map<String,Object> spec,String cutoff,Consumer<Map<String,Object>> sink,BooleanSupplier cancelled){execute(key,spec,cutoff,sink,cancelled,Map.of());}
 public void execute(String key,Map<String,Object> spec,String cutoff,Consumer<Map<String,Object>> sink,BooleanSupplier cancelled,Map<String,Object> principal){
  if(extensions.containsKey(key)){extensions.get(key).rows(spec,principal,sink,cancelled);return;}
  // Built-in remote readers authorize the export service, not stored user-role snapshots.
  // Extension definitions still receive principal metadata through their existing contract.
  http.rows(base(key)+"/internal/reports/rows",request(key,spec,cutoff),null,sink,cancelled);
 }
}
