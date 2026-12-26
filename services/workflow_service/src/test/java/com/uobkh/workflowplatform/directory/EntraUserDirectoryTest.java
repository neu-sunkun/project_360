package com.uobkh.workflowplatform.directory;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import com.uobkh.workflowplatform.common.api.ApiException;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class EntraUserDirectoryTest {
    static final String TENANT = "11111111-1111-1111-1111-111111111111";
    static final String APP = "22222222-2222-2222-2222-222222222222";
    static final String OBJECT = "33333333-3333-3333-3333-333333333333";
    static final String ID = "entra-" + TENANT + "-" + OBJECT;
    HttpServer server;
    EntraUserDirectory directory;
    String graph;
    AtomicInteger tokens = new AtomicInteger();
    String tokenBody;
    String query;
    String rawQuery;
    String nextLink;
    String mail = "alice@example.com";
    String name = "Alice";
    String upn = "alice@example.com";
    String nextPageName;
    String department = "Fixture Finance";
    boolean enabled = true;
    int tokenStatus = 200;
    int graphStatus = 200;
    boolean rejectOnce;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        graph = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1.0";
        server.createContext("/token", exchange -> {
            tokens.incrementAndGet();
            tokenBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            respond(exchange, tokenStatus, tokenStatus == 200 ? "{\"access_token\":\"test-token\",\"expires_in\":3600}" : "secret-or-token-must-not-leak");
        });
        server.createContext("/v1.0/users", exchange -> {
            rawQuery = exchange.getRequestURI().getRawQuery();
            query = URLDecoder.decode(rawQuery, StandardCharsets.UTF_8);
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer test-token");
            assertThat(exchange.getRequestHeaders().getFirst("ConsistencyLevel")).isEqualTo("eventual");
            if (rejectOnce) { rejectOnce = false; respond(exchange, 401, "sensitive response"); return; }
            String displayName = nextPageName != null && query.contains("$skiptoken=") ? nextPageName : name;
            String user = "{\"id\":\"" + OBJECT + "\",\"displayName\":\"" + displayName + "\",\"mail\":"
                    + (mail == null ? "null" : "\"" + mail + "\"") + ",\"userPrincipalName\":\"" + upn
                    + "\",\"accountEnabled\":" + enabled + ",\"department\":\"" + department + "\",\"country\":\"Singapore\",\"userType\":\"Member\"}";
            String body = exchange.getRequestURI().getPath().endsWith(OBJECT) ? user
                    : "{\"@odata.count\":2,\"value\":[" + user + "]"
                        + (nextLink == null ? "" : ",\"@odata.nextLink\":\"" + nextLink + "\"") + "}";
            respond(exchange, graphStatus, graphStatus == 200 ? body : "sensitive response");
        });
        server.start();
        directory = new EntraUserDirectory(TENANT, APP, "secret&value=+", HttpClient.newHttpClient(),
                URI.create(graph.replace("/v1.0", "/token")), graph);
    }
    @AfterEach void stop() { server.stop(0); }
    @Test void departmentQueriesFilterBeforePagingAndRejectForeignOrChangedScopeCursors() {
        department="Fixture Finance";
        directory.departmentUsers(department,"Al",null);
        assertThat(query).contains("$filter=department eq 'Fixture Finance' and", "$orderby=displayName", "$top=100");
        nextLink=graph+"/users?"+rawQuery+"&%24skiptoken=next";
        var page=directory.departmentUsers(department,"Al",null);
        directory.departmentUsers(department,"Al",page.nextCursor());
        assertThatThrownBy(()->directory.departmentUsers("Fixture Operations","Al",page.nextCursor())).hasMessageContaining("continuation");
        assertThatThrownBy(()->directory.departmentUsers(department,"Bo",page.nextCursor())).hasMessageContaining("continuation");
        nextLink="https://example.invalid/users?"+rawQuery+"&%24skiptoken=next";
        assertThatThrownBy(()->directory.departmentUsers(department,"Al",null)).isInstanceOf(ApiException.class);
        nextLink=null;department="Fixture Operations";
        assertThatThrownBy(()->directory.departmentUsers("Fixture Finance","",null)).isInstanceOf(ApiException.class);
    }
    @Test void expandsGroupPagesDeduplicatesEnabledUsersAndRejectsUnsafeContinuation() {
        var pages=new AtomicInteger();
        String group="44444444-4444-4444-4444-444444444444";
        String route="/v1.0/groups/"+group+"/transitiveMembers/microsoft.graph.user";
        server.createContext(route, exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer test-token");
            assertThat(exchange.getRequestHeaders().getFirst("ConsistencyLevel")).isEqualTo("eventual");
            int page=pages.incrementAndGet();
            String user="{\"id\":\""+OBJECT+"\",\"accountEnabled\":true}";
            respond(exchange,200,"{\"value\":["+user+",{\"id\":\""+APP+"\",\"accountEnabled\":false}]"+
                (page==1 ? ",\"@odata.nextLink\":\""+graph.replace("/v1.0",route)+"?$skiptoken=next\"" : "")+"}");
        });
        assertThat(directory.groupMembers(group)).containsExactly(new DirectoryUser(ID,OBJECT,null,true));
        assertThat(pages.get()).isEqualTo(2);
        server.removeContext(route);
        server.createContext(route, exchange -> respond(exchange,200,"{\"value\":[],\"@odata.nextLink\":\"https://evil.example/group\"}"));
        assertThatThrownBy(() -> directory.groupMembers(group)).isInstanceOf(ApiException.class);
        server.removeContext(route);
        server.createContext(route, exchange -> respond(exchange,200,"{\"value\":[{\"id\":\""+OBJECT+"\"}]}"));
        assertThatThrownBy(() -> directory.groupMembers(group)).hasMessageContaining("permissions");
        assertThatThrownBy(() -> directory.groupMembers("approvers")).hasMessageContaining("object ID");
    }
    static void respond(HttpExchange exchange, int status, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) { out.write(bytes); }
    }

    @Test void searchesCurrentContactsWithScopedIdentityAndCachesEncodedCredentials() {
        name = "O'Neil";
        var page = directory.search("O'Neil", 0, 10);
        assertThat(page.provider()).isEqualTo("entra");
        assertThat(page.items()).containsExactly(new DirectoryUser(ID, name, mail, true));
        assertThat(query).contains("$filter=accountEnabled eq true", "\"displayName:O'Neil\"", "$top=10")
                .doesNotContain("startswith(displayName");
        assertThat(tokenBody).contains("grant_type=client_credentials", "client_secret=secret%26value%3D%2B",
                "scope=https%3A%2F%2Fgraph.microsoft.com%2F.default");
        mail = "changed@example.com";
        assertThat(directory.requireAvailable(ID).email()).isEqualTo(mail);
        assertThat(tokens.get()).isEqualTo(1);
    }

    @Test void searchesNameWordsInAnyPositionWithLiteralSearchClausesAndBoundContinuation() {
        name = "Tan Sin Hao";
        directory.search("  sin   hao  ", 0, 10);
        assertThat(query).contains("$search=(\"displayName:sin\" AND \"displayName:hao\")",
                "OR \"mail:sin   hao\" OR \"userPrincipalName:sin   hao\"");
        nextLink = graph + "/users?" + rawQuery + "&%24skiptoken=next";
        var page = directory.search("  sin   hao  ", 0, 10);
        directory.search("  sin   hao  ", 1, 10, page.nextCursor());
        assertThat(query).contains("$skiptoken=next", "\"displayName:hao\"");
        assertThatThrownBy(() -> directory.search("tan sin", 1, 10, page.nextCursor()))
                .hasMessageContaining("continuation");
        nextLink = null;
        directory.search("tan sin", 0, 10);
        assertThat(query).contains("(\"displayName:tan\" AND \"displayName:sin\")");
        directory.search("a\"b\\c", 0, 10);
        assertThat(query).contains("\"displayName:a\\\"b\\\\c\"");
        directory.search("sinhao@example.com", 0, 10);
        assertThat(query).contains("\"mail:sinhao@example.com\"");
    }

    @Test void followsBoundedGraphContinuationAndRejectsOtherHostsAndQueryChanges() {
        directory.search("", 0, 1);
        nextLink = graph + "/users?" + URLEncoder.encode("$select", StandardCharsets.UTF_8) + "="
                + URLEncoder.encode("id,displayName,mail,userPrincipalName,accountEnabled", StandardCharsets.UTF_8)
                + "&%24filter=accountEnabled+eq+true&%24orderby=displayName&%24count=true&%24top=1&%24skiptoken=next%2Bpage";
        var page = directory.search("", 0, 1);
        assertThat(page.nextCursor()).isNotBlank();
        directory.search("", 1, 1, page.nextCursor());
        assertThat(query).contains("$skiptoken=next+page");
        assertThatThrownBy(() -> directory.search("different", 1, 1, page.nextCursor())).isInstanceOf(ApiException.class);
        String malicious = Base64.getUrlEncoder().encodeToString("https://evil.example/users?x=1".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> directory.search("", 1, 1, malicious)).hasMessageContaining("continuation");
        assertThatThrownBy(() -> directory.search("", 1, 1)).hasMessageContaining("continuation");
        assertThatThrownBy(() -> directory.search("", 0, 101)).hasMessageContaining("size");
    }

    @Test void preservesContiguousNameOrderCaseAndWhitespaceAndEmailPrefixMatches() {
        name = "Tan Sin Hao";
        assertThat(directory.search("sin hao", 0, 10).items()).hasSize(1);
        assertThat(directory.search("tan sin", 0, 10).items()).hasSize(1);
        assertThat(directory.search("  SIN   HAO  ", 0, 10).items()).hasSize(1);
        var reversed = directory.search("hao sin", 0, 10);
        assertThat(reversed.items()).isEmpty();
        assertThat(reversed.totalElements()).isZero();
        assertThat(directory.search("tan hao", 0, 10).items()).isEmpty();
        assertThat(directory.search("ali", 0, 10).items()).hasSize(1); // actual mail prefix
        mail = null; upn = "sign-in@example.com";
        var user = directory.search("sign-in", 0, 10).items().getFirst();
        assertThat(user.email()).isNull(); // UPN lookup must never fabricate a mail contact.
    }

    @Test void retainsContinuationWhenAnUnorderedCandidatePageHasNoPhraseMatches() {
        name = "Tan Hao Sin";
        directory.search("sin hao", 0, 1);
        nextLink = graph + "/users?" + rawQuery + "&%24skiptoken=next";
        var empty = directory.search("sin hao", 0, 1);
        assertThat(empty.items()).isEmpty();
        assertThat(empty.nextCursor()).isNotBlank();
        nextPageName = "Tan Sin Hao";
        assertThat(directory.search("sin hao", 1, 1, empty.nextCursor()).items()).hasSize(1);
        assertThatThrownBy(() -> directory.search("hao sin", 1, 1, empty.nextCursor()))
                .hasMessageContaining("continuation");
    }

    @Test void rejectsMissingEmailDisabledUsersAndForeignTenantWithoutUpnFallback() {
        assertThatThrownBy(() -> directory.requireAvailable("entra-" + APP + "-" + OBJECT)).hasMessageContaining("configured tenant");
        mail = null;
        assertThat(directory.search("", 0, 10).items().getFirst().email()).isNull();
        assertThatThrownBy(() -> directory.requireAvailable(ID)).hasMessageContaining("email");
        mail = "alice@example.com"; enabled = false;
        assertThat(directory.search("", 0, 10).items()).isEmpty();
        assertThatThrownBy(() -> directory.requireAvailable(ID)).hasMessageContaining("unavailable");
        graphStatus = 404;
        assertThatThrownBy(() -> directory.requireAvailable(ID)).hasMessageContaining("unavailable");
    }

    @Test void refreshesRejectedTokenOnceAndReturnsSafePermissionAndThrottleErrors() {
        rejectOnce = true;
        directory.requireAvailable(ID);
        assertThat(tokens.get()).isEqualTo(2);
        graphStatus = 403;
        assertThatThrownBy(() -> directory.search("", 0, 10)).hasMessageContaining("admin consent").hasMessageNotContaining("sensitive");
        graphStatus = 429;
        assertThatThrownBy(() -> directory.search("", 0, 10)).hasMessageContaining("Wait a moment");
    }

    @Test void returnsSafeConfigurationAndAuthenticationErrors() {
        var empty = new EntraUserDirectory("", "", "");
        assertThatThrownBy(() -> empty.search("", 0, 10)).hasMessageContaining("USER_DIRECTORY_ENTRA_TENANT_ID");
        tokenStatus = 400;
        assertThatThrownBy(() -> directory.search("", 0, 10)).hasMessageContaining("Secret Value")
                .hasMessageNotContaining("secret-or-token").hasMessageNotContaining("secret&value");
    }

    @Test void selectsExactlyOneProviderAndKeepsDisabledDefault() {
        var context = new ApplicationContextRunner().withUserConfiguration(LocalUserDirectory.class, EntraUserDirectory.class);
        context.run(ctx -> assertThat(ctx.getBean(UserDirectory.class)).isInstanceOf(LocalUserDirectory.class));
        context.withPropertyValues("user-directory.provider=entra").run(ctx -> {
            assertThat(ctx).hasSingleBean(UserDirectory.class);
            assertThat(ctx.getBean(UserDirectory.class)).isInstanceOf(EntraUserDirectory.class);
        });
    }
}
