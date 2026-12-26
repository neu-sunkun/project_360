package com.workbench.client360;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.servicebridge.*;
import com.workbench.shared.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Internal routes behind the real feature-channel filter (synthetic keys); gold is a mocked Database. */
class AccountScopeControllerTest {
  @TempDir Path temp;
  FeatureTestCredentials fixture;
  Database db;
  MockMvc mvc;

  @BeforeEach
  void setup() throws Exception {
    fixture = new FeatureTestCredentials(temp);
    db = mock(Database.class);
    mvc = MockMvcBuilders.standaloneSetup(new AccountScopeController(new ClientRepository(db)), new BusinessDateController(db))
        .setControllerAdvice(new ApiErrors()).addFilters(new ServiceAuthentication(fixture.channel("client360"))).build();
  }

  /** A request carrying the sender's signed assertion for exactly this method and path. */
  MockHttpServletRequestBuilder signed(String sender, String method, String path, User user) {
    var assertion = fixture.request(sender, "client360", method, path, user).getHeader(ServiceChannel.AUTHORIZATION);
    return request(org.springframework.http.HttpMethod.valueOf(method), path).header(ServiceChannel.AUTHORIZATION, assertion);
  }

  static User user() {
    return new User("entra", "fixture-user", "Fixture User", "fixture@example.invalid", List.of("reviewer"),
        Map.of("tid", "fixture-tenant"), "private-session");
  }

  static String contact(String number) { return "/internal/accounts/" + number + "/contact"; }

  @Test
  void onlyTheGatewayCanReadTheSinglePublishedBusinessDate() throws Exception {
    String path = "/internal/business-date";
    mvc.perform(get(path)).andExpect(status().isUnauthorized());
    assertThrows(ApiException.class, () -> signed("mastersearch", "GET", path, null));
    assertThrows(ApiException.class, () -> signed("gateway", "POST", path, null));
    var friday = Json.map("lbusdt", "2026-12-10");
    var monday = Json.map("lbusdt", "2026-12-11");
    when(db.query("gold", "select lbusdt from ca.subs8_datepf limit 2"))
        .thenReturn(List.of(friday), List.of(monday), List.of(friday, monday));
    mvc.perform(signed("gateway", "GET", path, null))
        .andExpect(content().json("{\"businessDate\":\"2026-12-10\"}", true));
    mvc.perform(signed("gateway", "GET", path, null))
        .andExpect(content().json("{\"businessDate\":\"2026-12-11\"}", true));
    mvc.perform(signed("gateway", "GET", path, null))
        .andExpect(content().json("{\"businessDate\":null}", true));
  }

  @Test
  void thePermittedServiceReadsOnlyTheMinimalContact() throws Exception {
    when(db.query(eq("gold"), anyString(), eq("000123"))).thenReturn(List.of(ClientRepositoryTest.detailRow(201,
        "Fixture Client", "client@example.invalid")));
    when(db.query(eq("gold"), anyString(), eq("000125"))).thenReturn(List.of());
    var body = mvc.perform(signed("pif-service", "GET", contact("000123"), null)).andExpect(status().isOk())
        .andExpect(content().json("{\"found\":true,\"accountNumber\":\"000123\",\"clientName\":\"Fixture Client\","
            + "\"email\":\"client@example.invalid\"}", true))
        .andReturn().getResponse().getContentAsString();
    assertFalse(body.contains("Never returned") || body.contains("T123"));
    mvc.perform(signed("pif-service", "GET", contact("000125"), null)).andExpect(status().isOk())
        .andExpect(content().json("{\"found\":false}", true));
    mvc.perform(signed("pif-service", "GET", contact("x".repeat(81)), null)).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Enter an account number of 1 to 80 characters"));
  }

  @Test
  void theContactRouteRefusesOtherCallersAndUnsignedRequests() throws Exception {
    mvc.perform(get(contact("000123"))).andExpect(status().isUnauthorized());
    // The gateway may not sign for it, so attach a gateway user assertion minted for a browser route.
    var gateway = fixture.request("gateway", "client360", "GET", "/api/client-information/clients", user());
    mvc.perform(get(contact("000123")).header(ServiceChannel.AUTHORIZATION, gateway.getHeader(ServiceChannel.AUTHORIZATION)))
        .andExpect(status().isUnauthorized());
    var mastersearch = fixture.request("mastersearch", "client360", "GET", "/internal/account-scope", null);
    mvc.perform(get(contact("000123")).header(ServiceChannel.AUTHORIZATION, mastersearch.getHeader(ServiceChannel.AUTHORIZATION)))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(db);
  }

  @Test
  void theAccountScopeRouteIsUnchangedAndStillMastersearchOnly() throws Exception {
    mvc.perform(signed("mastersearch", "GET", "/internal/account-scope", null)).andExpect(status().isOk())
        .andExpect(content().json(Json.encode(Json.map("value", ClientRepository.ELIGIBLE)), true));
    mvc.perform(get("/internal/account-scope")).andExpect(status().isUnauthorized());
    // The contact caller's assertion never opens the scope route.
    var caller = fixture.request("pif-service", "client360", "GET", contact("000123"), null);
    mvc.perform(get("/internal/account-scope").header(ServiceChannel.AUTHORIZATION, caller.getHeader(ServiceChannel.AUTHORIZATION)))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(db);
  }
}
