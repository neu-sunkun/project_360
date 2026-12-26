package com.uobkh.notification.template.authoring;

import com.uobkh.notification.common.Keys;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Structured email drafts use the same saved-revision contract as other authoring modules. */
public final class TemplateAuthoringDtos {
    private TemplateAuthoringDtos() { }

    public record Content(@NotBlank @Pattern(regexp = Keys.PATTERN) String key,
            @Size(max = 500) String description, @NotNull @Size(max = 1000) String subject,
            @NotNull @Size(max = 100000) String textBody, @Size(max = 200000) String htmlBody) { }
    public record OpenRequest(@NotBlank @Pattern(regexp = Keys.PATTERN) String resourceKey,
            @Valid Content content, Boolean forkLegacy) { }
    public record SaveRequest(@Positive long revision, @NotNull @Valid Content content) { }
    public record RevisionRequest(@Positive long revision) { }
    public record Command(@Positive long revision, @Size(max = 500) String note) { }
    public record RestartRequest(@Positive long revision, @PositiveOrZero int publishedVersion) { }
    public record PublishRequest(@Positive long revision, @NotBlank @Pattern(regexp = "[a-f0-9]{64}") String contentSha256,
            @PositiveOrZero int baseVersion, @NotBlank @Size(max = 500) String note) { }
    public record Summary(UUID id, String resourceKey, String owner, long revision, int baseVersion,
            String state, String note, Instant updatedAt, Integer publishedVersion, int latestPublishedVersion,
            boolean staleBase) { }
    public record Snapshot(Summary draft, Content content, String contentSha256, int latestPublishedVersion,
            List<String> contributors, boolean canPublish, boolean staleBase) { }
    public record RevisionSummary(UUID id, String resourceKey, String owner, long revision, int baseVersion,
            String state, String note, Instant updatedAt, Integer publishedVersion, int latestPublishedVersion,
            boolean staleBase, String action, String actor, Instant occurredAt, String contentSha256) { }
    public record Page<T>(List<T> items, int page, int size, long totalElements, int totalPages) { }
    public record Validation(boolean valid, List<String> errors) { }
}
