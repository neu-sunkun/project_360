package com.workbench.rws;

import com.workbench.reports.DomainReport;
import com.workbench.security.User;
import java.util.*;
import java.util.function.*;
import org.springframework.stereotype.Component;

@Component
public class RwsDomainReport implements DomainReport {
  private final RwsReportDefinition report;
  public RwsDomainReport(RwsReportDefinition report) { this.report = report; }
  public String key() { return "rws-accounts"; }
  public Map<String,Object> validate(Map<String,Object> input, User user) {
    return report.validate(input, user);
  }
  public List<Map<String,Object>> columns(Map<String,Object> spec) { return report.columns(spec); }
  public Long count(Map<String,Object> spec, String cutoff) { return report.estimate(spec); }
  public void rows(Map<String,Object> spec, String cutoff, User user,
      Consumer<Map<String,Object>> sink, BooleanSupplier cancelled) {
    report.rows(spec, Map.of(), sink, cancelled);
  }
}
