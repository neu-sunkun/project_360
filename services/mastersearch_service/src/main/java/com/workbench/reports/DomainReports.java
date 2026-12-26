package com.workbench.reports;
import com.workbench.security.User;import com.workbench.shared.*;import java.util.*;import java.util.function.*;import org.springframework.stereotype.Component;
@Component public class DomainReports implements DomainReport {final com.workbench.mastersearch.SearchRepository repository;
 public DomainReports(com.workbench.mastersearch.SearchRepository repository){this.repository=repository;}
 public Map<String,Object> validate(Map<String,Object> input,User user){return com.workbench.mastersearch.SearchRepository.definition(input);}
 public List<Map<String,Object>> columns(Map<String,Object> spec){var labels=new HashMap<String,Object>();for(Object value:repository.columns()){var col=Json.object(value);labels.put(Json.text(col.get("key")),col.get("label"));}return Json.array(spec.get("resultColumns")).stream().map(key->Json.map("key",key,"label",labels.get(Json.text(key)))).toList();}
 public Long count(Map<String,Object> spec,String cutoff){return repository.count(spec);}
 public void rows(Map<String,Object> spec,String cutoff,User user,Consumer<Map<String,Object>> sink,BooleanSupplier cancelled){repository.export(spec,sink,cancelled);}}
