package com.workbench.pif;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.workbench.configuration.Database;
import com.workbench.servicebridge.ServiceTokenVerifier;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PifDirectoryControllerTest {
  Database db;
  MockMvc mvc;

  @BeforeEach
  void setup() {
    db = mock(Database.class);
    mvc = MockMvcBuilders.standaloneSetup(new PifDirectoryController(new PifDirectoryRepository(db)))
        .setControllerAdvice(new ApiErrors()).build();
  }

  /** The filter sets this only after the service JWT verified (see ServiceAuthenticationTest). */
  static MockHttpServletRequestBuilder verified(MockHttpServletRequestBuilder request) {
    return request.requestAttr(ServiceTokenVerifier.CALLER, "pif-service");
  }

  @Test
  void dealersReturnCodesKindsAndStatusOnly() throws Exception {
    when(db.query("mastersearch", PifDirectoryRepository.DEALERS_SQL, "Dealer.One@Example.invalid")).thenReturn(List.of(
        Json.map("code", "E001", "active", true, "name", "Never returned"),
        Json.map("code", "T123", "active", false, "email", "dealer.one@example.invalid")));
    var body = mvc.perform(verified(get("/internal/pif/dealers").param("email", " Dealer.One@Example.invalid ")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dealers[0].code").value("E001")).andExpect(jsonPath("$.dealers[0].kind").value("EAM"))
        .andExpect(jsonPath("$.dealers[0].active").value(true))
        .andExpect(jsonPath("$.dealers[1].code").value("T123")).andExpect(jsonPath("$.dealers[1].kind").value("TR"))
        .andExpect(jsonPath("$.dealers[1].active").value(false))
        .andReturn().getResponse().getContentAsString();
    assertEquals(Set.of("dealers"), Json.object(Json.decode(body)).keySet());
    for (var dealer : Json.objects(Json.object(Json.decode(body)).get("dealers")))
      assertEquals(Set.of("code", "kind", "active"), dealer.keySet());
    assertFalse(body.contains("Never returned") || body.contains("example.invalid"));

    when(db.query(eq("mastersearch"), anyString(), eq("nobody@example.invalid"))).thenReturn(List.of());
    mvc.perform(verified(get("/internal/pif/dealers").param("email", "nobody@example.invalid")))
        .andExpect(status().isOk()).andExpect(content().json("{\"dealers\":[]}", true));
  }

  @Test
  void accountReturnsOnlyTheOwningDealerAndKind() throws Exception {
    String sql = PifDirectoryRepository.accountSql();
    when(db.query("mastersearch", sql, "000123")).thenReturn(List.of(Json.map("dealerCode", "T123", "accountName", "Never returned")));
    when(db.query("mastersearch", sql, "000124")).thenReturn(List.of(Json.map("dealerCode", "E001")));
    when(db.query("mastersearch", sql, "000125")).thenReturn(List.of());
    when(db.query("mastersearch", sql, "000126")).thenReturn(List.of(Json.map("dealerCode", "T123"), Json.map("dealerCode", "T456")));
    mvc.perform(verified(get("/internal/pif/accounts/000123"))).andExpect(status().isOk())
        .andExpect(content().json("{\"found\":true,\"dealerCode\":\"T123\",\"kind\":\"TR\"}", true));
    mvc.perform(verified(get("/internal/pif/accounts/000124"))).andExpect(status().isOk())
        .andExpect(content().json("{\"found\":true,\"dealerCode\":\"E001\",\"kind\":\"EAM\"}", true));
    mvc.perform(verified(get("/internal/pif/accounts/000125"))).andExpect(status().isOk())
        .andExpect(content().json("{\"found\":false}", true));
    // Duplicate account numbers with different dealers are ambiguous, never resolved to an arbitrary dealer.
    mvc.perform(verified(get("/internal/pif/accounts/000126"))).andExpect(status().isOk())
        .andExpect(content().json("{\"found\":false}", true));
    assertTrue(sql.contains(Resources.text("sql/clientdata-eligible.sql")));
    assertTrue(sql.contains("a.account_number = $1"));
    assertFalse(sql.toLowerCase(Locale.ROOT).matches("(?s).*\\b(insert|update|delete|alter|create|drop)\\b.*"));
    assertFalse(PifDirectoryRepository.DEALERS_SQL.toLowerCase(Locale.ROOT).contains("d.name"));
  }

  @Test
  void invalidInputsAreRejectedBeforeTheDatabase() throws Exception {
    for (String email : Arrays.asList("", "   ", "no-at-sign", "@example.invalid", "dealer@", "a@b@c",
        "dealer one@example.invalid", "dealer\u0001@example.invalid", "x".repeat(250) + "@example.invalid",
        "fixture.alias.one@uobkh.com@attacker.invalid", "fixture.alias.one@uobkayhian.com@",
        "fixture.alias.one@uobkh.com@", "@uobkh.com"))
      mvc.perform(verified(get("/internal/pif/dealers").param("email", email))).andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.error").value("Enter one email address of up to 254 characters"));
    mvc.perform(verified(get("/internal/pif/dealers"))).andExpect(status().isBadRequest());
    for (String number : List.of("x".repeat(81), "123%0A456", "123%09456", "%20", "%7F1"))
      mvc.perform(verified(get(java.net.URI.create("/internal/pif/accounts/" + number)))).andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.error").value("Enter an account number of 1 to 80 characters"));
    verifyNoInteractions(db);
  }

  @Test
  void trUserIdReturnsEveryAssociatedDealerWithoutDroppingLeadingZeroes() throws Exception {
    when(db.query(eq("mastersearch"), anyString(), eq("000007"))).thenReturn(List.of(
        Json.map("code", "E001", "active", true, "name", "Never returned"),
        Json.map("code", "T123", "active", true, "tr_user_id", "000007")));
    var body = mvc.perform(verified(get("/internal/pif/dealers").param("trUserId", " 000007 ")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dealers[0].code").value("E001"))
        .andExpect(jsonPath("$.dealers[0].kind").value("EAM"))
        .andExpect(jsonPath("$.dealers[1].code").value("T123"))
        .andReturn().getResponse().getContentAsString();
    verify(db).query(eq("mastersearch"), contains("d.tr_user_id"), eq("000007"));
    for (var dealer : Json.objects(Json.object(Json.decode(body)).get("dealers")))
      assertEquals(Set.of("code", "kind", "active"), dealer.keySet());
    assertFalse(body.contains("Never returned") || body.contains("000007"));
  }

  @Test
  void emailAndTrUserIdCannotBothSelectTheSender() throws Exception {
    mvc.perform(verified(get("/internal/pif/dealers")
        .param("email", "dealer@example.invalid").param("trUserId", "000007")))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(db);
  }

  @Test
  void trUserIdsRejectNonNumericAndControlInputsBeforeDatabaseAccess() throws Exception {
    for (String id : List.of("", " ", "person", "000 007", "-000007", "000007\n", "\t000007",
        "1".repeat(33), "000007' OR '1'='1"))
      mvc.perform(verified(get("/internal/pif/dealers").param("trUserId", id)))
          .andExpect(status().isBadRequest());
    verifyNoInteractions(db);
  }

  @Test
  void routesRequireTheVerifiedServiceCaller() throws Exception {
    mvc.perform(get("/internal/pif/dealers").param("email", "dealer@example.invalid")).andExpect(status().isUnauthorized());
    mvc.perform(get("/internal/pif/accounts/000123")).andExpect(status().isUnauthorized());
    mvc.perform(get("/internal/pif/dealers").param("trUserId", "000007")).andExpect(status().isUnauthorized());
    mvc.perform(get("/internal/pif/accounts/000123").requestAttr("user", "feature-key user")).andExpect(status().isUnauthorized());
    verifyNoInteractions(db);
  }
}
