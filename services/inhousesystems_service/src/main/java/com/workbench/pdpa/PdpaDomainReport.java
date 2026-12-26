package com.workbench.pdpa;

import com.workbench.reports.DomainReport;
import com.workbench.security.User;
import java.util.*;
import java.util.function.*;
import org.springframework.stereotype.Component;

@Component
public class PdpaDomainReport implements DomainReport {
  private final AuditRepository audit;
  private final PdpaReports reports;

  public PdpaDomainReport(AuditRepository audit, PdpaReports reports) {
    this.audit = audit;
    this.reports = reports;
  }

  public String key() { return "pdpa-audit"; }
  public Map<String,Object> validate(Map<String,Object> input, User user) {
    return AuditRepository.reportDefinition(input);
  }
  public List<Map<String,Object>> columns(Map<String,Object> spec) { return reports.columns(spec); }
  public Object cutoff(Map<String,Object> spec) {
    return spec.containsKey("cutoff") ? spec.get("cutoff") : audit.cutoff();
  }
  public Long count(Map<String,Object> spec, String cutoff) { return audit.count(spec, cutoff); }
  public void rows(Map<String,Object> spec, String cutoff, User user,
      Consumer<Map<String,Object>> sink, BooleanSupplier cancelled) {
    audit.report(spec, cutoff, 2000, row -> sink.accept(PdpaReports.row(row)), cancelled);
  }
}
