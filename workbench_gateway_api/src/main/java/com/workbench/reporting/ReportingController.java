package com.workbench.reporting;


import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/reporting/reports", "/api/services/reporting/reports"})
public class ReportingController {
  final List<Map<String, Object>> catalogue =
      Json.objects(Resources.json("config/report-catalogue.json"));
  final Map<String, Object> data = Json.object(Resources.json("config/report-sample-data.json"));

  boolean visible(Map<String, Object> report, User user) {
    return Json.array(report.get("roles")).stream().anyMatch(r -> user.has(Json.text(r)));
  }

  Map<String, Object> report(String key, User user) {
    return catalogue.stream()
        .filter(r -> key.equals(r.get("key")) && visible(r, user))
        .findFirst()
        .orElseThrow(() -> new ApiException(404, "Report not found"));
  }

  @GetMapping
  public Object catalogue(HttpServletRequest request) {
    User user = User.from(request);
    return Json.map(
        "reports",
        catalogue.stream()
            .filter(r -> visible(r, user))
            .map(
                r -> {
                  Map<String, Object> result = new LinkedHashMap<>(r);
                  result.remove("roles");
                  return result;
                })
            .toList());
  }

  @GetMapping("/{key}")
  public Object metadata(@PathVariable String key, HttpServletRequest request) {
    Map<String, Object> result = new LinkedHashMap<>(report(key, User.from(request)));
    result.remove("roles");
    return result;
  }

  public List<Map<String, Object>> filtered(Map<String, Object> report, Map<String, String> input) {
    List<Map<String, Object>> columns = Json.objects(report.get("columns"));
    List<Map<String, Object>> rows =
        new ArrayList<>(
            Json.objects(data.get(Json.text(report.get("key")))).stream()
                .filter(
                    row ->
                        columns.stream()
                            .allMatch(
                                c -> {
                                  if (!Boolean.TRUE.equals(c.get("filterable"))) return true;
                                  String key = Json.text(c.get("key")),
                                      value = Json.text(row.get(key)),
                                      raw = input.getOrDefault("filter." + key, ""),
                                      type = Json.text(c.get("type"));
                                  if (type.equals("string"))
                                    return raw.isEmpty()
                                        || value.toLowerCase().contains(raw.toLowerCase());
                                  if (type.equals("enum"))
                                    return raw.isEmpty()
                                        || Arrays.stream(raw.split(","))
                                            .map(String::trim)
                                            .anyMatch(v -> v.equalsIgnoreCase(value));
                                  String
                                      lower =
                                          input.get(
                                              "filter."
                                                  + key
                                                  + (type.equals("number") ? "_min" : "_from")),
                                      upper =
                                          input.get(
                                              "filter."
                                                  + key
                                                  + (type.equals("number") ? "_max" : "_to"));
                                  if (type.equals("number")) {
                                    double number = number(value);
                                    return (lower == null || !(number < number(lower)))
                                        && (upper == null || !(number > number(upper)));
                                  }
                                  return (lower == null || value.compareTo(lower) >= 0)
                                      && (upper == null || value.compareTo(upper) <= 0);
                                }))
                .toList());
    Map<String, Object> defaults = Json.object(report.get("defaultSort"));
    String field = input.getOrDefault("sortBy", Json.text(defaults.get("field"))),
        dir = input.getOrDefault("sortDir", Json.text(defaults.get("dir")));
    Map<String, Object> column =
        columns.stream()
            .filter(c -> field.equals(c.get("key")) && Boolean.TRUE.equals(c.get("sortable")))
            .findFirst()
            .orElse(null);
    if (column != null) {
      Comparator<Map<String, Object>> ordering =
          column.get("type").equals("number")
              ? Comparator.comparingDouble(r -> number(Json.text(r.get(field))))
              : Comparator.comparing(r -> Json.text(r.get(field)));
      rows.sort(dir.equals("desc") ? ordering.reversed() : ordering);
    }
    return rows;
  }

  static double number(String text) {
    try {
      return Double.parseDouble(text);
    } catch (Exception e) {
      return Double.NaN;
    }
  }

  @GetMapping("/{key}/data")
  public Object results(
      @PathVariable String key,
      @RequestParam Map<String, String> input,
      HttpServletRequest request) {
    Map<String, Object> report = report(key, User.from(request));
    List<Map<String, Object>> rows = filtered(report, input);
    int page = Math.max(Json.integer(input.get("page"), 1), 1),
        size = Math.min(Math.max(Json.integer(input.get("pageSize"), 25), 1), 500),
        start = Math.min((page - 1) * size, rows.size());
    return Json.map(
        "rows",
        rows.subList(start, Math.min(start + size, rows.size())),
        "total",
        rows.size(),
        "page",
        page,
        "pageSize",
        size);
  }

  @GetMapping("/{key}/export")
  public void export(
      @PathVariable String key,
      @RequestParam Map<String, String> input,
      HttpServletRequest request,
      HttpServletResponse response)
      throws Exception {
    Map<String, Object> report = report(key, User.from(request));
    List<Map<String, Object>> columns = Json.objects(report.get("columns"));
    response.setContentType("text/csv; charset=utf-8");
    response.setHeader(
        "Content-Disposition",
        "attachment; filename=\""
            + key
            + "-"
            + java.time.LocalDate.now(java.time.ZoneOffset.UTC)
            + ".csv\"");
    response.getWriter().write(Csv.line(columns.stream().map(c -> c.get("label")).toList()));
    for (Map<String, Object> row : filtered(report, input))
      response
          .getWriter()
          .write(Csv.line(columns.stream().map(c -> row.get(Json.text(c.get("key")))).toList()));
  }
}
