package com.uobkh.workflowplatform.directory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** One configured tenant, server-only credentials, shared by authoring and DMN execution. */
@Service
@ConditionalOnProperty(name = "user-directory.provider", havingValue = "entra")
public class EntraUserDirectory implements UserDirectory {
    private static final String GRAPH = "https://graph.microsoft.com/v1.0";
    private static final String SELECT = "id,displayName,mail,userPrincipalName,accountEnabled";
    private static final String PROFILE_SELECT = SELECT + ",country,department,userType";
    private final String tenant;
    private final String clientId;
    private final String secret;
    private final HttpClient client;
    private final URI tokenUri;
    private final String graph;
    private final ObjectMapper json = new ObjectMapper();
    private String token;
    private Instant expires = Instant.EPOCH;

    @org.springframework.beans.factory.annotation.Autowired
    public EntraUserDirectory(@Value("${user-directory.entra.tenant-id:}") String tenant,
            @Value("${user-directory.entra.client-id:}") String clientId,
            @Value("${user-directory.entra.client-secret:}") String secret) {
        this(tenant, clientId, secret, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build(),
                URI.create("https://login.microsoftonline.com/" + (isUuid(tenant) ? tenant : "organizations")
                        + "/oauth2/v2.0/token"), GRAPH);
    }

    // Package-private transport seam for HTTP tests; production endpoints are fixed.
    EntraUserDirectory(String tenant, String clientId, String secret, HttpClient client, URI tokenUri, String graph) {
        this.tenant = tenant.toLowerCase(Locale.ROOT);
        this.clientId = clientId;
        this.secret = secret;
        this.client = client;
        this.tokenUri = tokenUri;
        this.graph = graph;
    }

    @Override public DirectoryPage search(String search, int page, int size) {
        return search(search, page, size, null);
    }

    @Override public DirectoryPage search(String search, int page, int size, String cursor) {
        requireConfigured();
        if (page < 0 || size < 1 || size > 100 || (search != null && search.length() > 200))
            throw queryError();
        String term = search == null ? "" : search.trim();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("$select", SELECT);
        params.put("$filter", "accountEnabled eq true");
        if (!term.isEmpty()) {
            // Graph supplies word candidates; matchesSearch below enforces the author's name order.
            String name = Arrays.stream(term.split("\\s+"))
                    .map(word -> searchClause("displayName", word))
                    .collect(java.util.stream.Collectors.joining(" AND ", "(", ")"));
            params.put("$search", name + " OR " + searchClause("mail", term)
                    + " OR " + searchClause("userPrincipalName", term));
        }
        params.put("$orderby", "displayName");
        params.put("$count", "true");
        params.put("$top", String.valueOf(size));
        URI uri = URI.create(graph + "/users?" + form(params));
        if (cursor != null && !cursor.isBlank()) uri = cursorUri(cursor, params);
        else if (page != 0) throw queryError();
        JsonNode response = get(uri);
        if (!response.path("value").isArray()) throw unavailable();
        List<DirectoryUser> users = new ArrayList<>();
        for (JsonNode item : response.path("value")) {
            DirectoryUser user = user(item);
            if (user.enabled() && matchesSearch(item, term)) users.add(user);
        }
        String nextLink = response.path("@odata.nextLink").asText("");
        String next = null;
        if (!nextLink.isBlank()) {
            next = Base64.getUrlEncoder().withoutPadding().encodeToString(nextLink.getBytes(StandardCharsets.UTF_8));
            cursorUri(next, params); // Never return a cursor pointing outside this users query.
        }
        // Graph counts word candidates before phrase filtering. Only a single complete page has an exact total.
        long total = page == 0 && next == null ? users.size()
                : response.path("@odata.count").asLong((long) page * size + users.size());
        return new DirectoryPage("entra", users, page, size, total, next);
    }

    @Override public ProfilePage departmentUsers(String department, String search, String cursor) {
        requireConfigured();
        String term = search == null ? "" : search.trim();
        if (department == null || department.isBlank() || department.length() > 200 || term.length() > 200) throw queryError();
        String filter = "department eq '" + department.replace("'", "''") + "'";
        if (!term.isBlank()) filter += " and (startswith(displayName,'" + term.replace("'", "''")
                + "') or startswith(mail,'" + term.replace("'", "''") + "'))";
        Map<String,String> params = new LinkedHashMap<>();
        params.put("$select", PROFILE_SELECT); params.put("$filter", filter);
        params.put("$orderby", "displayName"); params.put("$count", "true"); params.put("$top", "100");
        URI uri = URI.create(graph + "/users?" + form(params));
        if (cursor != null && !cursor.isBlank()) uri = cursorUri(cursor, params);
        JsonNode response = get(uri);
        if (!response.path("value").isArray()) throw unavailable();
        List<DirectoryProfile> people = new ArrayList<>();
        for (JsonNode item : response.path("value")) {
            if (!item.path("accountEnabled").isBoolean()) throw unavailable();
            DirectoryUser user = user(item);
            if (!department.equals(item.path("department").asText(""))) throw unavailable();
            people.add(new DirectoryProfile(user.id(), user.name(), user.email(), user.enabled(),
                    item.path("country").asText(""), department, item.path("userType").asText("")));
        }
        String link = response.path("@odata.nextLink").asText("");
        String next = link.isBlank() ? null : Base64.getUrlEncoder().withoutPadding().encodeToString(link.getBytes(StandardCharsets.UTF_8));
        if (next != null) cursorUri(next, params);
        return new ProfilePage(people, next);
    }

    private static boolean matchesSearch(JsonNode item, String term) {
        String phrase = normalizeSearch(term);
        return phrase.isEmpty() || normalizeSearch(item.path("displayName").asText("")).contains(phrase)
                || normalizeSearch(item.path("mail").asText("")).startsWith(phrase)
                || normalizeSearch(item.path("userPrincipalName").asText("")).startsWith(phrase);
    }

    private static String normalizeSearch(String value) {
        return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    @Override public DirectoryUser requireAvailable(String id) {
        requireConfigured();
        String prefix = "entra-" + tenant + "-";
        if (id == null || !id.startsWith(prefix) || !isUuid(id.substring(prefix.length()))) throw missingUser();
        DirectoryUser user = user(get(URI.create(graph + "/users/" + id.substring(prefix.length())
                + "?$select=" + encode(SELECT))));
        if (!user.id().equals(id) || !user.enabled()) throw missingUser();
        if (user.email() == null || !user.email().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
            throw new ApiException(HttpStatus.BAD_REQUEST, "DIRECTORY_USER_EMAIL_MISSING",
                    "The selected user has no usable email address; select a user with an email");
        return user;
    }

    @Override public DirectoryProfile profile(String id) {
        requireConfigured();
        String prefix = "entra-" + tenant + "-";
        if (id == null || !id.startsWith(prefix) || !isUuid(id.substring(prefix.length()))) throw missingUser();
        JsonNode item = get(URI.create(graph + "/users/" + id.substring(prefix.length()) + "?$select=" + encode(PROFILE_SELECT)));
        DirectoryUser user = user(item);
        if (!item.path("accountEnabled").isBoolean()) throw unavailable();
        return new DirectoryProfile(user.id(), user.name(), user.email(), user.enabled(),
                item.path("country").asText(""), item.path("department").asText(""), item.path("userType").asText(""));
    }

    @Override public List<DirectoryGroup> groups(String userId) {
        requireConfigured();
        String prefix = "entra-" + tenant + "-";
        if (userId == null || !userId.startsWith(prefix) || !isUuid(userId.substring(prefix.length()))) throw missingUser();
        URI base = URI.create(graph + "/users/" + userId.substring(prefix.length()) + "/transitiveMemberOf/microsoft.graph.group");
        URI next = URI.create(base + "?" + form(Map.of("$select", "id,displayName", "$top", "100", "$count", "true")));
        Map<String, DirectoryGroup> groups = new LinkedHashMap<>();
        Set<URI> visited = new HashSet<>();
        while (next != null) {
            if (!visited.add(next) || visited.size() > 100) throw unavailable();
            JsonNode response = get(next);
            if (!response.path("value").isArray()) throw unavailable();
            for (JsonNode item : response.path("value")) {
                String objectId = item.path("id").asText("");
                String name = item.path("displayName").asText("");
                if (!isUuid(objectId) || name.isBlank()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "DIRECTORY_PERMISSION_REQUIRED", "Entra group names and membership must be readable");
                groups.put(objectId, new DirectoryGroup(objectId, name));
            }
            String link = response.path("@odata.nextLink").asText("");
            next = link.isBlank() ? null : URI.create(link);
            if (next != null && (!Objects.equals(next.getScheme(), base.getScheme())
                    || !Objects.equals(next.getRawAuthority(), base.getRawAuthority()) || !next.getPath().equals(base.getPath())
                    || next.getUserInfo() != null || next.getFragment() != null || next.toString().length() > 16000)) throw unavailable();
        }
        return groups.values().stream().sorted(Comparator.comparing(DirectoryGroup::name)).toList();
    }

    @Override public ProfilePage candidates(DirectoryProfile owner, String groupId, String search, String cursor) {
        return candidates(owner,groupId,search,cursor,true);
    }
    @Override public ProfilePage candidates(DirectoryProfile owner, String groupId, String search, String cursor,boolean sameDepartment) {
        requireConfigured();
        if (!isUuid(groupId) || !"Singapore".equals(owner.country()) || owner.department().isBlank()) throw queryError();
        String term = search == null ? "" : search.trim();
        if (term.length() > 100) throw queryError();
        String filter = "accountEnabled eq true and userType eq 'Member' and country eq 'Singapore'";
        if(sameDepartment)filter+=" and department eq '"+owner.department().replace("'", "''")+"'";
        if (!term.isBlank()) filter += " and (startswith(displayName,'" + term.replace("'", "''")
                + "') or startswith(mail,'" + term.replace("'", "''") + "'))";
        Map<String, String> params = new LinkedHashMap<>();
        params.put("$select", PROFILE_SELECT); params.put("$filter", filter); params.put("$top", "25"); params.put("$count", "true");
        params.put("$orderby", "displayName");
        URI base = URI.create(graph + "/groups/" + groupId + "/transitiveMembers/microsoft.graph.user");
        URI next = URI.create(base + "?" + form(params));
        if (cursor != null && !cursor.isBlank()) {
            try {
                if (cursor.length() > 16000) throw queryError();
                URI supplied = URI.create(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
                if (!Objects.equals(supplied.getScheme(), base.getScheme()) || !Objects.equals(supplied.getRawAuthority(), base.getRawAuthority())
                        || !supplied.getPath().equals(base.getPath()) || supplied.getUserInfo() != null || supplied.getFragment() != null
                        || supplied.getRawQuery() == null) throw queryError();
                Map<String, String> actual = new HashMap<>();
                for (String pair : supplied.getRawQuery().split("&")) {
                    String[] parts = pair.split("=", 2);
                    if (parts.length != 2 || actual.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                            URLDecoder.decode(parts[1], StandardCharsets.UTF_8)) != null) throw queryError();
                }
                String skip = actual.remove("$skiptoken");
                if (skip == null || skip.isBlank() || !actual.equals(params)) throw queryError();
                next = supplied;
            } catch (IllegalArgumentException exception) { throw queryError(); }
        }
        JsonNode response = get(next);
        if (!response.path("value").isArray()) throw unavailable();
        List<DirectoryProfile> people = new ArrayList<>();
        for (JsonNode item : response.path("value")) {
            if (!item.path("accountEnabled").isBoolean()) throw unavailable();
            DirectoryUser user = user(item);
            if (user.enabled() && !owner.id().equals(user.id()) && "Singapore".equals(item.path("country").asText())
                    && !item.path("department").asText("").isBlank()
                    && (!sameDepartment||owner.department().equals(item.path("department").asText())) && "Member".equals(item.path("userType").asText()))
                people.add(new DirectoryProfile(user.id(), user.name(), user.email(), true, "Singapore", item.path("department").asText(), "Member"));
        }
        String link = response.path("@odata.nextLink").asText("");
        return new ProfilePage(people, link.isBlank() ? null : Base64.getUrlEncoder().withoutPadding().encodeToString(link.getBytes(StandardCharsets.UTF_8)));
    }

    @Override public List<DirectoryUser> groupMembers(String id) {
        requireConfigured();
        String prefix = "entra-group-" + tenant + "-";
        String objectId = id != null && id.startsWith(prefix) ? id.substring(prefix.length()) : id;
        if (!isUuid(objectId)) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "DIRECTORY_GROUP_UNMAPPED", "Map the workflow candidate group to an Entra group object ID");
        URI base = URI.create(graph + "/groups/" + objectId.toLowerCase(Locale.ROOT) + "/transitiveMembers/microsoft.graph.user");
        URI next = URI.create(base + "?" + form(Map.of("$select", SELECT, "$top", "100", "$count", "true")));
        Map<String,DirectoryUser> members = new LinkedHashMap<>();
        Set<URI> visited = new HashSet<>();
        while (next != null) {
            if (!visited.add(next) || visited.size() > 100) throw unavailable();
            JsonNode response = get(next);
            if (!response.path("value").isArray()) throw unavailable();
            for (JsonNode item : response.path("value")) {
                // Missing accountEnabled is a permission failure, not an empty group.
                if (!item.path("accountEnabled").isBoolean()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "DIRECTORY_PERMISSION_REQUIRED", "Group notifications need Graph user and group membership read permissions");
                DirectoryUser member = user(item);
                if (member.enabled()) members.put(member.id(), member);
            }
            String link = response.path("@odata.nextLink").asText("");
            next = link.isBlank() ? null : URI.create(link);
            if (next != null && (!Objects.equals(next.getScheme(),base.getScheme())
                    || !Objects.equals(next.getRawAuthority(),base.getRawAuthority())
                    || !next.getPath().equals(base.getPath()) || next.getFragment()!=null || next.getUserInfo()!=null
                    || next.toString().length()>16000)) throw unavailable();
        }
        return List.copyOf(members.values());
    }

    private DirectoryUser user(JsonNode item) {
        String id = item.path("id").asText("");
        if (!isUuid(id)) throw unavailable();
        String name = item.path("displayName").asText("");
        if (name.isBlank()) name = id;
        String mail = item.path("mail").asText("").trim();
        if (!mail.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) mail = null;
        return new DirectoryUser("entra-" + tenant + "-" + id.toLowerCase(Locale.ROOT), name, mail,
                item.path("accountEnabled").asBoolean(false));
    }

    private URI cursorUri(String cursor, Map<String, String> expected) {
        try {
            if (cursor.length() > 16000) throw queryError();
            URI uri = URI.create(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            URI base = URI.create(graph + "/users");
            if (!Objects.equals(uri.getScheme(), base.getScheme()) || !Objects.equals(uri.getRawAuthority(), base.getRawAuthority())
                    || !uri.getPath().equals(base.getPath()) || uri.getFragment() != null || uri.getRawQuery() == null) throw queryError();
            Map<String, String> params = new HashMap<>();
            for (String pair : uri.getRawQuery().split("&")) {
                String[] parts = pair.split("=", 2);
                if (parts.length != 2 || params.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        URLDecoder.decode(parts[1], StandardCharsets.UTF_8)) != null) throw queryError();
            }
            String skip = params.remove("$skiptoken");
            if (skip == null || skip.isBlank() || !params.equals(expected)) throw queryError();
            return uri; // Preserve the complete Graph nextLink rather than reconstructing skip tokens.
        } catch (IllegalArgumentException ex) { throw queryError(); }
    }

    private JsonNode get(URI uri) {
        for (int attempt = 0; attempt < 2; attempt++) {
            var response = send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + accessToken()).header("ConsistencyLevel", "eventual").GET().build());
            int status = response.statusCode();
            if (status == 401 && attempt == 0) { invalidateToken(); continue; }
            if (status == 404) throw missingUser();
            if (status == 401 || status == 403) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "DIRECTORY_PERMISSION_REQUIRED", "Entra directory access was denied. Check Microsoft Graph application User.Read.All and admin consent");
            if (status == 429) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_THROTTLED",
                    "Microsoft Graph is busy. Wait a moment and search again");
            if (status != 200) throw unavailable();
            return parse(response.body());
        }
        throw unavailable();
    }

    private synchronized String accessToken() {
        if (token != null && Instant.now().isBefore(expires)) return token;
        var response = send(HttpRequest.newBuilder(tokenUri).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(Map.of("client_id", clientId, "client_secret", secret,
                        "scope", "https://graph.microsoft.com/.default", "grant_type", "client_credentials")))).build());
        if (response.statusCode() != 200) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "DIRECTORY_AUTH_FAILED", "Could not authenticate the Entra directory. Check Tenant ID, Client ID and the unexpired Secret Value");
        JsonNode body = parse(response.body());
        String value = body.path("access_token").asText("");
        long seconds = body.path("expires_in").asLong(0);
        if (value.isBlank() || seconds < 1) throw unavailable();
        token = value;
        expires = Instant.now().plusSeconds(Math.max(0, seconds - 60));
        return token;
    }

    private synchronized void invalidateToken() { token = null; expires = Instant.EPOCH; }

    private HttpResponse<String> send(HttpRequest request) {
        try { return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw unavailable(); }
        catch (java.io.IOException ex) { throw unavailable(); }
    }

    private JsonNode parse(String body) {
        try {
            JsonNode result = json.readTree(body);
            if (result == null || !result.isObject()) throw unavailable();
            return result;
        }
        catch (java.io.IOException ex) { throw unavailable(); }
    }

    private void requireConfigured() {
        if (!isUuid(tenant) || !isUuid(clientId) || secret == null || secret.isBlank())
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_CONFIG_REQUIRED",
                    "Configure USER_DIRECTORY_ENTRA_TENANT_ID, USER_DIRECTORY_ENTRA_CLIENT_ID and USER_DIRECTORY_ENTRA_CLIENT_SECRET on Workflow Service");
    }

    private static boolean isUuid(String value) {
        return value != null && value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static String searchClause(String property, String value) {
        return "\"" + property + ":" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
    private static String form(Map<String, String> values) {
        return values.entrySet().stream().map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(java.util.stream.Collectors.joining("&"));
    }
    private static ApiException queryError() { return new ApiException(HttpStatus.BAD_REQUEST, "DIRECTORY_QUERY_INVALID",
            "Use a nonnegative page, size 1–100 and search up to 200 characters; reopen the search if its continuation is invalid"); }
    private static ApiException missingUser() { return new ApiException(HttpStatus.BAD_REQUEST, "DIRECTORY_USER_UNAVAILABLE",
            "The selected user is unavailable in the configured tenant; select an active directory user"); }
    private static ApiException unavailable() { return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_UNAVAILABLE",
            "Microsoft Graph could not be reached or returned an unexpected response. Try again or check directory connectivity"); }
}
