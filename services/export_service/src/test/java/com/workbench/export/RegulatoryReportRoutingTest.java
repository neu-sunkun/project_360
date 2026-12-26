package com.workbench.export;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.workbench.security.User;
import com.workbench.servicebridge.FeatureHttp;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.core.env.*;

class RegulatoryReportRoutingTest {
  @Test void cdbIsAnIndependentRemoteReportAndNeverUsesRegulatorySql(){
    var http=mock(FeatureHttp.class);var source=new StandardEnvironment();source.getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("CDB_SERVICE_URL","http://cdb.invalid")));
    var reports=new ReportAdapters(http,new Env(source),new StaticListableBeanFactory().getBeanProvider(ReportDefinition.class));
    var spec=Json.map("type","joint","cutoff","2026-01-01T00:00:00Z");when(http.call(anyString(),any(),any())).thenReturn(List.of());
    assertEquals(1,reports.version("cdb-history"));reports.columns("cdb-history",spec);verify(http).call("http://cdb.invalid/internal/reports/columns",Json.map("reportType","cdb-history","parameters",spec,"cutoff",null),null);
    reports.execute("cdb-history",spec,"2026-01-01T00:00:00Z",row->{},()->false,Json.map("roles",List.of("forged")));
    verify(http).rows(eq("http://cdb.invalid/internal/reports/rows"),eq(Json.map("reportType","cdb-history","parameters",spec,"cutoff","2026-01-01T00:00:00Z")),isNull(),any(),any());
  }
  @Test void bothReportsUseOneServiceAndIncludeTheirDiscriminator() {
    var http = mock(FeatureHttp.class);
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
        "INHOUSESYSTEMS_SERVICE_URL", "http://regulatory.invalid",
        "PDPA_SERVICE_URL", "http://retired-pdpa.invalid",
        "RWS_SERVICE_URL", "http://retired-rws.invalid")));
    var reports = new ReportAdapters(http, new Env(environment),
        new StaticListableBeanFactory().getBeanProvider(ReportDefinition.class));
    var spec = Json.map("action", "FIXTURE");
    when(http.call(anyString(), any(), any())).thenReturn(List.of());
    for (String key : List.of("pdpa-audit", "rws-accounts")) {
      assertEquals("http://regulatory.invalid", reports.base(key));
      reports.columns(key, spec);
      verify(http).call("http://regulatory.invalid/internal/reports/columns",
          Json.map("reportType", key, "parameters", spec, "cutoff", null), null);
      reports.execute(key, spec, "fixture-cutoff", row -> {}, () -> false);
      verify(http).rows(eq("http://regulatory.invalid/internal/reports/rows"),
          eq(Json.map("reportType", key, "parameters", spec, "cutoff", "fixture-cutoff")),
          isNull(), any(), any());
    }
  }

  @Test void retiredRwsUrlIsIgnoredWhenTheCombinedUrlIsAbsent() {
    var environment = new org.springframework.mock.env.MockEnvironment()
        .withProperty("PDPA_SERVICE_URL", "http://legacy-pdpa.invalid")
        .withProperty("RWS_SERVICE_URL", "http://legacy-rws.invalid");
    var reports = new ReportAdapters(mock(FeatureHttp.class), new Env(environment),
        new StaticListableBeanFactory().getBeanProvider(ReportDefinition.class));
    assertEquals("http://legacy-pdpa.invalid", reports.base("pdpa-audit"));
    assertEquals("http://inhousesystems-service:8080", reports.base("rws-accounts"));
  }
}
