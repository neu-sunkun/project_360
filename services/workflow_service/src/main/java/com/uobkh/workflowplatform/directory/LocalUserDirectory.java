package com.uobkh.workflowplatform.directory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import java.io.IOException;
import java.util.*;

@Service
@ConditionalOnExpression("'${user-directory.provider:disabled}' != 'entra'")
public class LocalUserDirectory implements UserDirectory {
    private final boolean enabled;
    private final List<DirectoryUser> users;

    public LocalUserDirectory(@Value("${user-directory.provider:disabled}") String provider,
            @Value("${user-directory.local-users:classpath:directory/local-users.json}") Resource resource) throws IOException {
        if (!Set.of("local", "disabled").contains(provider))
            throw new IllegalArgumentException("Unsupported user-directory provider; use local or disabled");
        enabled = "local".equals(provider);
        if (!enabled) { users = List.of(); return; }
        try (var input = resource.getInputStream()) {
            users = new ObjectMapper().readValue(input, new TypeReference<List<DirectoryUser>>() { });
        }
        Set<String> ids = new HashSet<>();
        for (DirectoryUser user : users) {
            if (user.id() == null || !user.id().matches("[A-Za-z0-9@._-]{1,120}")
                    || user.name() == null || user.name().isBlank() || !ids.add(user.id())
                    || (user.email() != null && !user.email().isBlank()
                        && !user.email().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")))
                throw new IllegalArgumentException("Invalid or duplicate local directory user");
        }
    }

    @Override
    public DirectoryPage search(String search, int page, int size) {
        requireEnabled();
        if (page < 0 || size < 1 || size > 100 || (search != null && search.length() > 200))
            throw new ApiException(HttpStatus.BAD_REQUEST, "DIRECTORY_QUERY_INVALID", "Use a nonnegative page, size 1–100 and search up to 200 characters");
        String term = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        List<DirectoryUser> matches = users.stream().filter(DirectoryUser::enabled)
                .filter(user -> (user.name() + " " + user.id() + " " + Objects.toString(user.email(), ""))
                        .toLowerCase(Locale.ROOT).contains(term))
                .sorted(Comparator.comparing(DirectoryUser::name).thenComparing(DirectoryUser::id)).toList();
        int from = (int) Math.min((long) page * size, matches.size());
        return new DirectoryPage("local", matches.subList(from, Math.min(from + size, matches.size())), page, size, matches.size());
    }

    @Override
    public DirectoryUser requireAvailable(String id) {
        requireEnabled();
        DirectoryUser user = users.stream().filter(candidate -> candidate.id().equals(id)).findFirst()
                .filter(DirectoryUser::enabled).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "DIRECTORY_USER_UNAVAILABLE", "The selected directory user is unavailable; select an active user"));
        if (user.email() == null || user.email().isBlank())
            throw new ApiException(HttpStatus.BAD_REQUEST, "DIRECTORY_USER_EMAIL_MISSING", "The selected user has no email address; select a user with an email");
        return user;
    }

    private void requireEnabled() {
        if (!enabled) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_DISABLED", "The user directory is not configured");
    }
}
