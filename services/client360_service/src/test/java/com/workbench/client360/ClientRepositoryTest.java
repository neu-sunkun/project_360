package com.workbench.client360;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.workbench.configuration.Database;
import com.workbench.shared.Json;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ClientRepositoryTest {
  @Test
  void basePredicateIncludesAllNonNullGroupsWithoutRestrictingTypesOrStatuses() {
    String predicate = ClientRepository.ELIGIBLE.replaceAll("(?m)--[^\\r\\n]*", "").trim();
    assertEquals("a.account_group_code is not null", predicate);
  }

  @Test
  void unfilteredListKeepsPaginationAndAccountIdentifiers() {
    Database db = mock(Database.class);
    when(db.queryValues(eq("gold"), anyString(), anyList()))
        .thenReturn(List.of(Json.map("accountId", 101, "clientId", 201)));
    Map<String, Object> result = Json.object(new ClientRepository(db).list(Map.of()));
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(db).queryValues(eq("gold"), sql.capture(), eq(List.of(51, 0)));
    assertTrue(sql.getValue().contains(" where " + ClientRepository.ELIGIBLE + " order by "));
    assertTrue(sql.getValue().contains("order by latest.observed_at desc nulls last"));
    assertEquals(true, result.get("recencyAvailable"));
    assertTrue(sql.getValue().contains(" limit $1 offset $2"));
    assertFalse(sql.getValue().contains("account_group_code in"));
    Map<String, Object> row = Json.objects(result.get("items")).getFirst();
    assertEquals("101", row.get("accountId"));
    assertEquals("201", row.get("clientId"));
    assertEquals(50, result.get("pageSize"));
  }

  @Test
  void searchCategorySortAndPageRemainParameterized() {
    Database db = mock(Database.class);
    when(db.queryValues(eq("gold"), anyString(), anyList())).thenReturn(List.of());
    new ClientRepository(db).list(Map.of("search", "fixture", "accountCategory", "MARGIN",
        "sort", "accountNumber", "direction", "desc", "page", "1", "size", "2"));
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(db).queryValues(eq("gold"), sql.capture(), eq(List.of(
        "%FIXTURE%", "%FIXTURE%", "%FIXTURE%", "%FIXTURE%", "%FIXTURE%", "MARGIN", 3, 2)));
    assertTrue(sql.getValue().contains(" and (upper(coalesce(c.name, '')) like $1"));
    assertTrue(sql.getValue().contains("customer_category_code") && sql.getValue().contains("end) = $6"));
    assertTrue(sql.getValue().contains(" order by a.account_number desc"));
    assertTrue(sql.getValue().contains(" limit $7 offset $8"));
    assertFalse(sql.getValue().contains("FIXTURE"));
  }

  @Test
  void categoriesUseTheSameUnrestrictedAccountScope() {
    Database db = mock(Database.class);
    when(db.query(eq("gold"), anyString())).thenReturn(List.of(Json.map("category", "MARGIN")));
    assertEquals(List.of("MARGIN"), new ClientRepository(db).categories());
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(db).query(eq("gold"), sql.capture());
    assertTrue(sql.getValue().contains(" where " + ClientRepository.ELIGIBLE + " and "));
    assertFalse(sql.getValue().contains("account_group_code in"));
  }

  static Map<String, Object> detailRow(Object clientId, String name, String email) {
    return Json.map("accountId", 101, "clientId", clientId, "fullName", name, "email", email,
        "idNumber", "Never returned", "mobilePhone", "Never returned", "dealerCode", "T123");
  }

  @Test
  void contactUsesTheDetailQueryUnderTheSharedScopeWithAnExactAccountNumber() {
    Database db = mock(Database.class);
    when(db.query(eq("gold"), anyString(), any())).thenReturn(List.of(detailRow(201, "Fixture Client", "client@example.invalid"),
        detailRow(201, "Fixture Client", "client@example.invalid")));
    assertEquals(Json.map("found", true, "accountNumber", "000123", "clientName", "Fixture Client",
        "email", "client@example.invalid"), new ClientRepository(db).contact(" 000123 "));
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(db).query(eq("gold"), sql.capture(), eq("000123"));
    assertEquals(ClientRepository.CONTACT_DETAIL + " where " + ClientRepository.ELIGIBLE + " and a.account_number = $1", sql.getValue());
    assertFalse(sql.getValue().contains("%s"), "Contact SQL must have its primary customer join expanded");
  }

  @Test
  void contactKeepsANullEmailAndOtherwiseReturnsOnlyFourFields() {
    Database db = mock(Database.class);
    when(db.query(eq("gold"), anyString(), any())).thenReturn(List.of(detailRow(null, "Fixture Account", null)));
    var contact = new ClientRepository(db).contact("000124");
    assertEquals(Json.map("found", true, "accountNumber", "000124", "clientName", "Fixture Account", "email", null), contact);
    assertEquals(List.of("found", "accountNumber", "clientName", "email"), List.copyOf(contact.keySet()));
  }

  @Test
  void contactIsNotFoundWhenMissingOrWhenRowsDisagree() {
    Database db = mock(Database.class);
    var clients = new ClientRepository(db);
    when(db.query(eq("gold"), anyString(), eq("none"))).thenReturn(List.of());
    when(db.query(eq("gold"), anyString(), eq("customer"))).thenReturn(List.of(detailRow(1, "Same", "same@example.invalid"),
        detailRow(2, "Same", "same@example.invalid")));
    when(db.query(eq("gold"), anyString(), eq("name"))).thenReturn(List.of(detailRow(1, "One", "same@example.invalid"),
        detailRow(1, "Two", "same@example.invalid")));
    when(db.query(eq("gold"), anyString(), eq("email"))).thenReturn(List.of(detailRow(1, "Same", "one@example.invalid"),
        detailRow(1, "Same", null)));
    for (String number : List.of("none", "customer", "name", "email"))
      assertEquals(Json.map("found", false), clients.contact(number), number);
  }

  @Test
  void contactRejectsInvalidAccountNumbersBeforeTheDatabase() {
    Database db = mock(Database.class);
    for (String number : Arrays.asList(null, "", "   ", "x".repeat(81), "123\n456", "123\t456", "\u007f1")) {
      var error = assertThrows(com.workbench.shared.ApiException.class, () -> new ClientRepository(db).contact(number));
      assertEquals(400, error.status);
      assertEquals("Enter an account number of 1 to 80 characters", error.getMessage());
    }
    verifyNoInteractions(db);
  }
}
