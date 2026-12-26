package com.workbench.reports;
import com.workbench.security.User;import java.util.*;import java.util.function.*;
public interface DomainReport {
 String key();
 Map<String,Object> validate(Map<String,Object> input,User user);
 List<Map<String,Object>> columns(Map<String,Object> spec);
 default Object cutoff(Map<String,Object> spec){return null;}
 Long count(Map<String,Object> spec,String cutoff);
 void rows(Map<String,Object> spec,String cutoff,User user,Consumer<Map<String,Object>> sink,BooleanSupplier cancelled);
}
