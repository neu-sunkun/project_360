package com.workbench.cdb;

import com.workbench.shared.ApiException;
import com.workbench.shared.Json;
import java.util.*;

import static com.workbench.cdb.CdbMapper.str;
import static com.workbench.cdb.CdbRepository.markers;

/** Uses the same assignment scopes for account details and risk-tag search. */
final class CdbRiskTags {
  private static final List<String> AREAS = List.of("AML", "TAX");

  record PersonSource(String table, String staticView, String sequenceColumn) {}

  record Scope(String amlTable, String parentKey, String subjectKey, String kind, String role, PersonSource person) {
    String table(String area) {
      return area.equals("TAX") ? amlTable.replace("risk_assessment", "tax_risk_assessment") : amlTable;
    }
  }

  static List<Scope> scopes(String type) {
    return switch (type) {
      case "individual" -> List.of(account("individual.risk_assessment"));
      case "joint" -> List.of(account("joint.account_risk_assessment"),
          new Scope("joint.holder_risk_assessment", "account_id", "holder_id", "HOLDER", "Holder",
              new PersonSource("joint.holder", null, "holder_sequence")));
      case "corporate" -> List.of(account("corporate.account_risk_assessment"),
          new Scope("corporate.person_risk_assessment", "account_id", "corporate_person_id", "CORPORATE_PERSON", "Corporate person",
              new PersonSource("corporate.corporate_person", "corporate.person_static", null)));
      case "third-party" -> List.of(
          new Scope("third_party.risk_assessment", "account_id", "authorisation_id", "AUTHORISATION", "Authorised third party",
              new PersonSource("third_party.authorisation", "third_party.person_static", null)));
      case "estate-trustee" -> List.of(
          new Scope("estate_trustee.trustee_risk_assessment", "account_id", "trustee_assignment_id", "TRUSTEE", "Trustee / administrator",
              new PersonSource("estate_trustee.trustee_assignment", "estate_trustee.person_static", null)));
      case "da-sub" -> List.of(
          new Scope("da_sub.individual_risk_assessment", "da_id", "applicant_id", "DA_APPLICANT", "DA applicant",
              new PersonSource("da_sub.individual_applicant", "da_sub.individual_static", "applicant_sequence")),
          new Scope("da_sub.corporate_risk_assessment", "da_id", "da_id", "DA_COMPANY", "DA corporate applicant", null),
          new Scope("da_sub.person_risk_assessment", "da_id", "corporate_person_id", "DA_PERSON", "Corporate person",
              new PersonSource("da_sub.corporate_person", "da_sub.person_static", null)));
      default -> throw ApiException.bad("Unknown account type");
    };
  }

  private static Scope account(String table) {
    return new Scope(table, "account_id", "account_id", "ACCOUNT", "Account", null);
  }

  record Tag(UUID id, String area, String label, Object code, List<UUID> riskTypeIds) {
    Map<String, Object> option() {
      return Json.map("id", id.toString(), "area", area, "label", label, "code", code);
    }
  }

  static List<Tag> catalogue(ReadDatabase.Session session, String type) throws Exception {
    var groups = session.rows("""
        WITH active AS (
          SELECT t.risk_type_id,t.risk_area,btrim(t.description) AS label,t.display_order,
                 coalesce(nullif(btrim(t.risk_code),''),nullif(btrim(t.item_code),'')) AS code
          FROM ref.risk_type t
          WHERE t.is_active IS TRUE AND EXISTS (
            SELECT 1 FROM ref.risk_type_scope s
            WHERE s.risk_type_id=t.risk_type_id AND s.domain_schema=? AND s.is_active IS TRUE
          )
        )
        SELECT json_build_object('area',risk_area,'label',label,'code',code,
            'riskTypeIds',array_agg(risk_type_id ORDER BY risk_type_id))::text
        FROM active
        GROUP BY risk_area,label,code
        ORDER BY risk_area,min(display_order),label,code
        """, List.of(CdbQuery.SCHEMAS.get(type)));
    return groups.stream().map(row -> {
      List<UUID> ids = Json.array(row.get("riskTypeIds")).stream().map(value -> CdbQuery.id(str(value))).toList();
      return new Tag(ids.getFirst(), str(row.get("area")), str(row.get("label")), row.get("code"), ids);
    }).toList();
  }

  record Selection(Map<UUID, Tag> tags) {
    List<UUID> ids(String area) {
      return tags.entrySet().stream().filter(entry -> area.equals(entry.getValue().area()))
          .map(Map.Entry::getKey).toList();
    }
  }

  static List<UUID> requestedIds(String riskTags) {
    if (riskTags.isBlank()) return List.of();
    return Arrays.stream(riskTags.split(",", -1)).map(CdbQuery::id).distinct().toList();
  }

  static Selection select(List<UUID> requested, List<Tag> catalogue) {
    var remaining = new HashSet<>(requested);
    var selected = new LinkedHashMap<UUID, Tag>();
    for (var tag : catalogue) {
      if (remaining.remove(tag.id())) {
        tag.riskTypeIds().forEach(id -> selected.put(id, tag));
      }
    }
    if (!remaining.isEmpty()) {
      throw ApiException.bad("A selected risk tag is unavailable for this account type");
    }
    return new Selection(selected);
  }

  static void restrict(String type, Selection selection, StringBuilder where, List<Object> values) {
    for (String area : AREAS) {
      List<UUID> ids = selection.ids(area);
      if (ids.isEmpty()) continue;
      var sources = new ArrayList<String>();
      for (Scope scope : scopes(type)) {
        sources.add("SELECT "+scope.parentKey()+" FROM "+scope.table(area)+" WHERE risk_type_id IN ("+markers(ids.size())+")");
        values.addAll(ids);
      }
      where.append(" AND r.id IN (").append(String.join(" UNION ALL ", sources)).append(')');
    }
  }

  static Map<String, List<Map<String, Object>>> matches(ReadDatabase.Session session, String type,
      Selection selection, List<UUID> accountIds) throws Exception {
    if (accountIds.isEmpty() || selection.tags().isEmpty()) return Map.of();
    var sources = new ArrayList<String>();
    var values = new ArrayList<Object>();
    for (String area : AREAS) {
      List<UUID> ids = selection.ids(area);
      if (ids.isEmpty()) continue;
      for (Scope scope : scopes(type)) {
        sources.add("SELECT "+scope.parentKey()+" AS account_id,"+scope.subjectKey()+" AS subject_id,'"+scope.kind()
            +"' AS subject_kind,risk_type_id FROM "+scope.table(area)
            +" WHERE "+scope.parentKey()+" IN ("+markers(accountIds.size())+") AND risk_type_id IN ("+markers(ids.size())+")");
        values.addAll(accountIds);
        values.addAll(ids);
      }
    }
    var rows = session.rows("SELECT to_jsonb(m)::text FROM (SELECT DISTINCT * FROM ("+String.join(" UNION ALL ", sources)
        +") assignments) m ORDER BY subject_kind,subject_id,risk_type_id", values);
    var matches = new HashMap<String, List<Map<String, Object>>>();
    for (Scope scope : scopes(type)) {
      var scoped = rows.stream().filter(row -> scope.kind().equals(row.get("subject_kind"))).toList();
      var subjects = subjects(session, scope, scoped);
      for (var row : scoped) {
        String subjectId = str(row.get("subject_id"));
        var tag = selection.tags().get(CdbQuery.id(str(row.get("risk_type_id"))));
        var subject = subjects.getOrDefault(subjectId, Map.of());
        var match = tag.option();
        match.put("subjectId", subjectId);
        match.put("subjectKind", scope.kind());
        match.put("subjectRole", subject.getOrDefault("role", scope.role()));
        match.put("subjectName", subject.get("name"));
        var accountMatches = matches.computeIfAbsent(str(row.get("account_id")), key -> new ArrayList<>());
        if (!accountMatches.contains(match)) accountMatches.add(match);
      }
    }
    return matches;
  }

  private static Map<String, Map<String, Object>> subjects(ReadDatabase.Session session, Scope scope,
      List<Map<String, Object>> assignments) throws Exception {
    PersonSource source = scope.person();
    if (source == null || assignments.isEmpty()) return Map.of();
    var ids = assignments.stream().map(row -> CdbQuery.id(str(row.get("subject_id")))).distinct().toList();
    String key = scope.subjectKey();
    String sequence = source.sequenceColumn() == null ? "NULL" : "p."+source.sequenceColumn();
    String effective = source.staticView() == null ? "'{}'::jsonb" : "v.static_values";
    String join = source.staticView() == null ? "" : " LEFT JOIN "+source.staticView()+" v USING("+key+")";
    var people = session.rows("SELECT json_build_object('id',p."+key+",'goldId',p.gold_customer_id,'sequence',"+sequence
        +",'effective',"+effective+")::text FROM "+source.table()+" p"+join
        +" WHERE p."+key+" IN ("+markers(ids.size())+")", ids);
    var goldIds = people.stream().filter(person -> !Json.object(person.get("effective")).containsKey("full_name"))
        .map(person -> person.get("goldId")).toList();
    var gold = CdbRepository.gold(session, "dim_customer", "customer_id", goldIds);
    var result = new HashMap<String, Map<String, Object>>();
    for (var person : people) {
      Object name = CdbMapper.field(Json.object(person.get("effective")), "full_name",
          gold.getOrDefault(str(person.get("goldId")), Map.of()), "name");
      Object slot = person.get("sequence");
      result.put(str(person.get("id")), Json.map("name", name, "role", slot == null ? scope.role() : scope.role()+" "+slot));
    }
    return result;
  }
}
