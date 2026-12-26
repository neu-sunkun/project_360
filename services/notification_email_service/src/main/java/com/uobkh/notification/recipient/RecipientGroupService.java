package com.uobkh.notification.recipient;

import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.common.ConfigurationAuditRepository;
import com.uobkh.notification.recipient.RecipientDtos.Recipient;
import com.uobkh.notification.recipient.RecipientDtos.RecipientGroupResponse;
import com.uobkh.notification.recipient.RecipientDtos.ReplaceRecipientGroupRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Named internal distribution lists (for example {@code pif.trade-ops}). Membership is environment-specific
 * configuration owned by this service; producers refer to a group only by its key.
 */
@Service
public class RecipientGroupService {
    private final RecipientGroupRepository repository;
    private final ConfigurationAuditRepository audit;
    private final Clock clock;

    public RecipientGroupService(RecipientGroupRepository repository, ConfigurationAuditRepository audit, Clock clock) {
        this.repository = repository;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public RecipientGroupResponse replace(String key, ReplaceRecipientGroupRequest request, String actor) {
        repository.upsert(key, request.description(), actor, clock.instant());
        List<String> before = repository.members(key).stream().map(Recipient::email).toList();
        Map<String, Recipient> unique = new LinkedHashMap<>();
        request.members().forEach(member -> {
            String email = normalize(member.email());
            unique.putIfAbsent(email, new Recipient(email, member.name()));
        });
        repository.replaceMembers(key, List.copyOf(unique.values()));
        audit.record("RECIPIENT_GROUP", key, "MEMBERS_REPLACED", actor,
                Map.of("before", before, "after", List.copyOf(unique.keySet())));
        return get(key);
    }

    @Transactional(readOnly = true)
    public List<RecipientGroupResponse> list() {
        return repository.findAll();
    }

    @Transactional(readOnly = true)
    public RecipientGroupResponse get(String key) {
        return repository.findByKey(key)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RECIPIENT_GROUP_NOT_FOUND",
                        "Recipient group " + key + " was not found"));
    }

    /** Members of an existing group; an unknown group is an error so a typo never silently sends to nobody. */
    @Transactional(readOnly = true)
    public List<Recipient> resolve(String key) {
        if (!repository.exists(key)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "RECIPIENT_GROUP_NOT_FOUND",
                    "Recipient group " + key + " was not found");
        }
        return repository.members(key);
    }

    public static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
