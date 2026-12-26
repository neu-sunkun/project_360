package com.workbench.reports;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.workbench.security.User;
import com.workbench.shared.Json;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ReportControllerTest {
  private final DomainReport report = mock(DomainReport.class);
  private final User user =
      new User("fixture", "export-user", "Export Test", "export-test", List.of("reviewer"),
          Map.of(), "fixture-session");
  private final Map<String, Object> parameters = Map.of("fixture", "selected");
  private MockMvc mvc;

  @BeforeEach
  void setup() {
    mvc = MockMvcBuilders.standaloneSetup(new ReportController(report)).build();
  }

  @Test
  void streamsOrderedRowsAndCompletionThroughSpringMvc() throws Exception {
    var first = Map.<String, Object>of("accountNumber", "0001", "name", "Quoted \"name\"\nnext line");
    var second = Map.<String, Object>of("accountNumber", "0002", "name", "Unicode: café");
    doAnswer(invocation -> {
      Consumer<Map<String, Object>> sink = invocation.getArgument(3);
      BooleanSupplier cancelled = invocation.getArgument(4);
      assertFalse(cancelled.getAsBoolean());
      sink.accept(first);
      sink.accept(second);
      return null;
    }).when(report).rows(eq(parameters), eq("fixture-cutoff"), same(user), any(), any());

    MvcResult pending = mvc.perform(post("/internal/reports/rows")
        .requestAttr("user", user).contentType(MediaType.APPLICATION_JSON).content(body()))
        .andExpect(request().asyncStarted()).andReturn();
    String output = mvc.perform(asyncDispatch(pending))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/x-ndjson"))
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    var frames = output.lines().map(Json::decode).toList();
    assertEquals(List.of(Json.map("row", first), Json.map("row", second),
        Json.map("complete", true)), frames);
    assertTrue(output.endsWith("\n"));
    verify(report).rows(eq(parameters), eq("fixture-cutoff"), same(user), any(), any());
  }

  @Test
  void emptyReportStillStreamsCompletion() throws Exception {
    MvcResult pending = mvc.perform(post("/internal/reports/rows")
        .requestAttr("user", user).contentType(MediaType.APPLICATION_JSON).content(body()))
        .andExpect(request().asyncStarted()).andReturn();
    mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
        .andExpect(content().string("{\"complete\":true}\n"));
    verify(report).rows(eq(parameters), eq("fixture-cutoff"), same(user), any(), any());
  }

  @Test
  void metadataKeepsExistingJsonEnvelopeAndContext() throws Exception {
    when(report.validate(parameters, user)).thenReturn(parameters);
    when(report.columns(parameters)).thenReturn(List.of(Map.of("key", "accountNumber")));
    when(report.cutoff(parameters)).thenReturn("fixture-cutoff");
    when(report.count(parameters, "fixture-cutoff")).thenReturn(2L);

    mvc.perform(post("/internal/reports/validate").requestAttr("user", user)
        .contentType(MediaType.APPLICATION_JSON).content(body()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.value.fixture").value("selected"));
    mvc.perform(post("/internal/reports/columns").contentType(MediaType.APPLICATION_JSON)
        .content(body())).andExpect(status().isOk())
        .andExpect(jsonPath("$.value[0].key").value("accountNumber"));
    mvc.perform(post("/internal/reports/cutoff").contentType(MediaType.APPLICATION_JSON)
        .content(body())).andExpect(status().isOk())
        .andExpect(jsonPath("$.value").value("fixture-cutoff"));
    mvc.perform(post("/internal/reports/count").contentType(MediaType.APPLICATION_JSON)
        .content(body())).andExpect(status().isOk()).andExpect(jsonPath("$.value").value(2));
    verify(report).validate(parameters, user);
    verify(report).count(parameters, "fixture-cutoff");
    verify(report, never()).rows(any(), any(), any(), any(), any());
  }

  private String body() {
    return Json.encode(Json.map("parameters", parameters, "cutoff", "fixture-cutoff"));
  }
}

