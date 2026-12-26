package com.workbench.graph;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class GraphGroupUsersTest {
  final MicrosoftGraphClientTest f = new MicrosoftGraphClientTest();
  final String groupId = MicrosoftGraphClientTest.GROUP1;
  final String childId = MicrosoftGraphClientTest.GROUP2;
  final String userId = "55555555-5555-4555-8555-555555555555";
  final String secondUserId = "66666666-6666-4666-8666-666666666666";

  Map<String, Object> member(String id, String name) {
    return Json.map(
        "id",
        id,
        "displayName",
        name,
        "mail",
        name == null ? null : "fixture@example.test",
        "userPrincipalName",
        name == null ? null : "fixture@example.test",
        "@odata.type",
        "#microsoft.graph.user");
  }

  @Test
  void directUsersAndNestedGroupsArePagedProjectedCachedAndSorted() {
    var service =
        f.client(
            f.env(Map.of()),
            request -> {
              String path = request.uri().getPath();
              if (path.endsWith("/token")) return f.token();
              if (!path.contains("/members/"))
                return f.reply(200, f.group(groupId, "Fixture group"));
              assertEquals("eventual", request.headers().firstValue("ConsistencyLevel").orElse(""));
              if (path.endsWith("microsoft.graph.group"))
                return f.reply(
                    200,
                    Json.map(
                        "value",
                        List.of(
                            Json.map(
                                "id",
                                childId,
                                "displayName",
                                "Child group",
                                "@odata.type",
                                "#microsoft.graph.group"))));
              if (request.uri().getQuery().contains("skiptoken"))
                return f.reply(
                    200,
                    Json.map(
                        "value", List.of(member(userId, "Zulu"), member(secondUserId, "Alpha"))));
              return f.reply(
                  200,
                  Json.map(
                      "value",
                      List.of(member(userId, "Zulu")),
                      "@odata.nextLink",
                      "https://graph.microsoft.com/v1.0/groups/"
                          + groupId
                          + "/members/microsoft.graph.user?$skiptoken=fixture"));
            });
    var data = service.groupUsers(groupId);
    assertEquals(2, data.items().size());
    assertEquals("Alpha", data.items().getFirst().get("displayName"));
    assertEquals(4, data.items().getFirst().size());
    assertEquals(1, data.nestedGroups().size());
    assertEquals("direct", data.json().get("membership"));
    assertFalse(data.cached());
    int calls = f.requests.size();
    assertTrue(service.groupUsers(groupId).cached());
    assertEquals(calls, f.requests.size());
    f.clock.time = f.clock.time.plusSeconds(301);
    assertFalse(service.groupUsers(groupId).cached());
    assertEquals(calls + 4, f.requests.size());
  }

  @Test
  void limitedProfilesRemainRealMembersAndMicrosoft365SkipsUnsupportedGroupCast() {
    var service =
        f.client(
            f.env(Map.of()),
            request -> {
              String path = request.uri().getPath();
              if (path.endsWith("/token")) return f.token();
              if (!path.contains("/members/"))
                return f.reply(
                    200,
                    Json.map(
                        "id",
                        groupId,
                        "displayName",
                        "Unified fixture",
                        "groupTypes",
                        List.of("Unified")));
              assertTrue(path.endsWith("microsoft.graph.user"));
              return f.reply(200, Json.map("value", List.of(member(userId, null))));
            });
    var data = service.groupUsers(groupId);
    assertEquals(1, data.items().size());
    assertEquals(1L, data.json().get("limitedProfileCount"));
    assertTrue(data.nestedGroups().isEmpty());
    assertNull(data.items().getFirst().get("displayName"));
  }

  @Test
  void invalidGroupIdsAreRejectedWithoutAnyNetwork() {
    var service =
        f.client(
            f.env(Map.of()),
            request -> {
              fail("Must not call Graph");
              return f.token();
            });
    for (String id : List.of("invalid", "../users", groupId + "?query=unsafe")) {
      var error = assertThrows(ApiException.class, () -> service.groupUsers(id));
      assertEquals(400, error.status);
      assertEquals("GRAPH_GROUP_ID_INVALID", error.code);
    }
  }

  @Test
  void memberContinuationCannotEscapeTheSelectedGroupOrMemberType() {
    for (String link :
        List.of(
            "https://attacker.invalid/v1.0/groups/" + groupId + "/members/microsoft.graph.user",
            "https://graph.microsoft.com/v1.0/groups/" + childId + "/members/microsoft.graph.user",
            "https://graph.microsoft.com/v1.0/groups/"
                + groupId
                + "/members/microsoft.graph.group")) {
      var service =
          f.client(
              f.env(Map.of()),
              request -> {
                if (request.uri().getPath().endsWith("/token")) return f.token();
                if (!request.uri().getPath().contains("/members/"))
                  return f.reply(200, f.group(groupId, "Fixture"));
                return f.reply(200, Json.map("value", List.of(), "@odata.nextLink", link));
              });
      assertEquals(
          "GRAPH_RESPONSE_INVALID",
          assertThrows(ApiException.class, () -> service.groupUsers(groupId)).code);
    }
  }

  @Test
  void userAndGroupCombinedLimitsRejectPartialMembershipAndFailedListsAreNotCached() {
    var service =
        f.client(
            f.env(Map.of("ENTRA_GRAPH_MAX_MEMBERS", "1")),
            request -> {
              String path = request.uri().getPath();
              if (path.endsWith("/token")) return f.token();
              if (!path.contains("/members/")) return f.reply(200, f.group(groupId, "Fixture"));
              return path.endsWith("microsoft.graph.user")
                  ? f.reply(200, Json.map("value", List.of(member(userId, "Fixture"))))
                  : f.reply(
                      200,
                      Json.map("value", List.of(Json.map("id", childId, "displayName", "Child"))));
            });
    assertEquals(
        "GRAPH_RESULT_LIMIT",
        assertThrows(ApiException.class, () -> service.groupUsers(groupId)).code);
    assertTrue(service.memberCache.isEmpty());
  }

  @Test
  void permissionAndMissingGroupFailuresAreSafeAndDistinctFromEndUserLoginFailures() {
    for (int status : List.of(403, 404)) {
      var service =
          f.client(
              f.env(Map.of()),
              request ->
                  request.uri().getPath().endsWith("/token")
                      ? f.token()
                      : f.reply(status, Json.map("private", "upstream-sensitive-fixture")));
      var error = assertThrows(ApiException.class, () -> service.groupUsers(groupId));
      assertEquals(status == 403 ? 503 : 404, error.status);
      assertEquals(status == 403 ? "GRAPH_PERMISSION_DENIED" : "GRAPH_GROUP_NOT_FOUND", error.code);
      assertFalse(error.getMessage().contains("sensitive"));
    }
  }

  @Test
  void groupMembershipCacheIsBoundedAndEmptyMembershipIsValid() {
    AtomicInteger metadata = new AtomicInteger();
    var service =
        f.client(
            f.env(Map.of("ENTRA_GRAPH_MEMBER_CACHE_GROUPS", "1")),
            request -> {
              String path = request.uri().getPath();
              if (path.endsWith("/token")) return f.token();
              if (path.contains("/members/")) return f.reply(200, Json.map("value", List.of()));
              metadata.incrementAndGet();
              return f.reply(200, f.group(path.endsWith(childId) ? childId : groupId, "Fixture"));
            });
    assertEquals(0, service.groupUsers(groupId).items().size());
    service.groupUsers(childId);
    service.groupUsers(groupId);
    assertEquals(3, metadata.get());
    assertEquals(1, service.memberCache.size());
  }

  @Test
  void controllerMemberEndpointKeepsEntraSupervisorAndOidRestrictions() {
    var settings = f.env(Map.of("ENTRA_GRAPH_ADMIN_OIDS", MicrosoftGraphClientTest.TENANT));
    var service =
        f.client(
            settings,
            request -> {
              fail("Unauthorized users must not query Graph");
              return f.token();
            });
    var controller = new GraphDirectoryController(service, settings);
    for (User user :
        List.of(
            new User(
                "keycloak",
                MicrosoftGraphClientTest.TENANT,
                "Fixture",
                null,
                List.of("superadmin"),
                Map.of(),
                "fixture"),
            new User(
                "entra",
                MicrosoftGraphClientTest.TENANT,
                "Fixture",
                null,
                List.of("user"),
                Map.of(),
                "fixture"),
            new User(
                "entra",
                MicrosoftGraphClientTest.CLIENT,
                "Fixture",
                null,
                List.of("superadmin"),
                Map.of(),
                "fixture"))) {
      var request = new MockHttpServletRequest();
      request.setAttribute("user", user);
      assertEquals(
          403, assertThrows(ApiException.class, () -> controller.users(groupId, request)).status);
    }
  }
}
