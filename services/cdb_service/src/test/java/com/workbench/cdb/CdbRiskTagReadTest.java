package com.workbench.cdb;

import com.workbench.shared.Env;
import com.workbench.shared.Json;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

import static com.workbench.cdb.CdbRepository.markers;
import static org.junit.jupiter.api.Assertions.*;

/** Read-only checks for the SQL, paging and match labels using the local restricted login. */
@EnabledIfEnvironmentVariable(named="CDB_LIVE_READ_TEST", matches="true")
class CdbRiskTagReadTest {
  private static ReadDatabase reader() {
    return new ReadDatabase(new Env(new MockEnvironment().withProperty("CDB_DATABASE_URL", System.getenv("CDB_DATABASE_URL"))));
  }

  @Test void findsCurrentAssignmentsAndTheirExactSubjectsAcrossAccountTypes() {
    var db = reader();
    try {
      var repository = new CdbRepository(db);
      int verifiedScopes = 0;
      for (String type : CdbQuery.SCHEMAS.keySet()) {
        var catalogue = db.read(session -> CdbRiskTags.catalogue(session, type));
        assertFalse(catalogue.isEmpty(), type);
        var catalogueById = new HashMap<UUID,CdbRiskTags.Tag>();
        catalogue.forEach(tag -> tag.riskTypeIds().forEach(id -> catalogueById.put(id, tag)));
        var initial = Json.object(repository.accounts(type, "", "all", "all", "all", 1, 0, "", true));
        assertEquals(catalogue.stream().map(CdbRiskTags.Tag::option).toList(), initial.get("riskTags"), type);
        for (var scope : CdbRiskTags.scopes(type)) {
          boolean verified = false;
          for (String area : List.of("AML","TAX")) {
            var ids = catalogueById.entrySet().stream().filter(entry -> area.equals(entry.getValue().area()))
                .map(Map.Entry::getKey).toList();
            if (ids.isEmpty()) continue;
            var samples = db.read(session -> session.rows("""
                SELECT json_build_object('account',r.id,'number',r.account_number,'tag',a.risk_type_id,
                    'subject',a.%s)::text
                FROM %s a JOIN (%s) r ON r.id=a.%s
                WHERE a.risk_type_id IN (%s) AND r.account_number IS NOT NULL
                ORDER BY r.id LIMIT 1
                """.formatted(scope.subjectKey(),scope.table(area),CdbQuery.root(type),scope.parentKey(),markers(ids.size())),ids));
            if (samples.isEmpty()) continue;
            var sample = samples.getFirst();
            var tag = catalogueById.get(CdbQuery.id(Json.text(sample.get("tag"))));
            var result = Json.object(repository.accounts(type, Json.text(sample.get("number")), "all", "all", "all",
                100, 0, tag.id().toString(), false));
            var items = Json.objects(result.get("items"));
            assertEquals(items.size(), items.stream().map(item -> item.get("id")).distinct().count(), type);
            var item = items.stream().filter(row -> row.get("id").equals(sample.get("account"))).findFirst().orElseThrow();
            var match = Json.objects(item.get("riskTagMatches")).stream()
                .filter(row -> row.get("subjectId").equals(sample.get("subject")) && row.get("subjectKind").equals(scope.kind()))
                .findFirst().orElseThrow();
            assertEquals(tag.id().toString(), match.get("id"), type);
            assertEquals(area, match.get("area"), type);
            assertFalse(Json.text(match.get("subjectRole")).isBlank(), type);
            if (scope.person() != null) {
              var detail = Json.object(repository.detail(type, CdbQuery.id(Json.text(item.get("id")))));
              var subject = Json.objects(detail.get("riskSubjects")).stream()
                  .filter(person -> person.get("id").equals(match.get("subjectId")) && person.get("scope").equals(scope.kind()))
                  .findFirst().orElseThrow();
              assertTrue(Objects.equals(subject.get("name"), match.get("subjectName")), "Subject name differs from the profile for "+type);
              assertEquals(subject.get("role"), match.get("subjectRole"), type);
            }
            verified = true;
          }
          if (verified) verifiedScopes++;
        }
      }
      System.out.println("CDB risk-tag assignment scopes verified against local rows: "+verifiedScopes);
      assertTrue(verifiedScopes >= 6);
    } finally {
      db.close();
    }
  }

  @Test void combinesAnyAmlTagWithTaxAndCountsBeforePagination() {
    var db = reader();
    try {
      var repository = new CdbRepository(db);
      var tags = db.read(session -> CdbRiskTags.catalogue(session, "individual"));
      var amlCounts = new HashMap<UUID,Long>();
      var counts = db.read(session -> session.rows("""
          SELECT json_build_object('id',risk_type_id,'count',count(*))::text
          FROM individual.risk_assessment GROUP BY risk_type_id
          """,List.of()));
      for (var row : counts) amlCounts.put(CdbQuery.id(Json.text(row.get("id"))),((Number) row.get("count")).longValue());
      var amlOptions = tags.stream().filter(tag -> tag.area().equals("AML"))
          .sorted(Comparator.comparingLong((CdbRiskTags.Tag tag) -> tag.riskTypeIds().stream()
              .mapToLong(id -> amlCounts.getOrDefault(id,0L)).sum()).reversed()).limit(2).toList();
      var tax = tags.stream().filter(tag -> tag.area().equals("TAX")).findFirst().orElseThrow();
      var amlIds = amlOptions.stream().flatMap(tag -> tag.riskTypeIds().stream()).toList();
      var parameters = new ArrayList<>(amlIds);
      parameters.addAll(tax.riskTypeIds());
      long expected = db.read(session -> session.scalar("""
          SELECT count(*) FROM (
            SELECT account_id FROM individual.risk_assessment WHERE risk_type_id IN (%s)
            INTERSECT
            SELECT account_id FROM individual.tax_risk_assessment WHERE risk_type_id IN (%s)
          ) matches
          """.formatted(markers(amlIds.size()),markers(tax.riskTypeIds().size())),parameters));
      assertTrue(expected > 2, "The live comparison needs more than one page of combined matches");
      String selected = amlOptions.get(0).id()+","+amlOptions.get(1).id()+","+tax.id();
      var seen = new HashSet<>();
      for (int offset : List.of(0, 2)) {
        var page = Json.object(repository.accounts("individual", "", "all", "all", "all", 2, offset, selected, false));
        assertEquals(expected, ((Number) page.get("total")).longValue());
        var items = Json.objects(page.get("items"));
        assertEquals(2, items.size());
        for (var item : items) {
          assertTrue(seen.add(item.get("id")), "An account returned on more than one page");
          var matchAreas = Json.objects(item.get("riskTagMatches")).stream().map(match -> match.get("area"))
              .collect(java.util.stream.Collectors.toSet());
          assertEquals(Set.of("AML","TAX"), matchAreas);
        }
      }
      var none = Json.object(repository.accounts("individual", "SYNTHETIC-MISSING-ACCOUNT", "high", "all", "ACTIVE",
          2, 0, selected, false));
      assertEquals(0L, ((Number) none.get("total")).longValue());
    } finally {
      db.close();
    }
  }
}
