package com.workbench.mastersearch;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class EamRepositoryTest {
  @Test
  void exactLookupKeepsLeadingZerosAndOnlyBindsTheAccountNumber() {
    Database db = mock(Database.class);
    when(db.query("mastersearch", EamRepository.SQL, "000123")).thenReturn(List.of(Json.map(
        "accountId", 101, "accountNumber", "000123", "assignedDealerCode", "E001", "dealerCode", "E001",
        "dealerName", "Fixture Dealer", "dealerIsActive", false, "notAResponseField", "private")));
    var result = Json.object(new EamRepository(db).scan(" 000123 "));
    assertEquals(true, result.get("matched"));
    var item = Json.objects(result.get("items")).getFirst();
    assertEquals("101", Json.object(item.get("account")).get("accountId"));
    assertEquals("000123", Json.object(item.get("account")).get("accountNumber"));
    assertEquals("E001", Json.object(item.get("dealer")).get("code"));
    assertEquals(false, Json.object(item.get("dealer")).get("isActive"));
    assertFalse(Json.encode(result).contains("notAResponseField"));
    verify(db).query("mastersearch", EamRepository.SQL, "000123");
    assertTrue(EamRepository.SQL.contains("a.account_number = $1"));
    assertTrue(EamRepository.SQL.contains("d.dealer_code like 'E%'"));
    assertTrue(EamRepository.SQL.contains(Resources.text("sql/clientdata-eligible.sql")));
  }

  @Test
  void missingMatchReturnsTheAgreedMessageWithoutAccountOrDealerData() {
    Database db = mock(Database.class);
    when(db.query(eq("mastersearch"), anyString(), eq("123*"))).thenReturn(List.of());
    var result = Json.object(new EamRepository(db).scan("123*"));
    assertEquals(false, result.get("matched"));
    assertEquals(List.of(), result.get("items"));
    assertEquals(EamRepository.NO_MATCH, result.get("message"));
    verify(db).query("mastersearch", EamRepository.SQL, "123*"); // Literal input, never a LIKE pattern.
  }

  @Test
  void invalidInputsNeverReachTheDatabase() {
    Database db = mock(Database.class);
    EamRepository repository = new EamRepository(db);
    for (String input : Arrays.asList(null, "", "  ", "x".repeat(81), "123\n456"))
      assertEquals(400, assertThrows(ApiException.class, () -> repository.scan(input)).status);
    verifyNoInteractions(db);
  }

  @Test
  void eamRouteBindsItsParameterWithoutWritingSearchHistory() throws Exception {
    EamRepository eam = mock(EamRepository.class);
    SearchRepository search = mock(SearchRepository.class);
    Preferences preferences = mock(Preferences.class);
    when(eam.scan("000123")).thenReturn(Json.map("matched", false, "items", List.of(), "message", EamRepository.NO_MATCH));
    var mvc = MockMvcBuilders.standaloneSetup(new SearchController(search, preferences, eam)).build();
    mvc.perform(get("/api/master-search/eam").param("accountNumber", "000123"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.message").value(EamRepository.NO_MATCH));
    mvc.perform(get("/api/master-search/eam")).andExpect(status().isBadRequest());
    verifyNoInteractions(search, preferences);
  }
}
