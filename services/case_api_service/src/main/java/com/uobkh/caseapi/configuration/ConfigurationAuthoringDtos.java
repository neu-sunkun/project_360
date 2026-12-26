package com.uobkh.caseapi.configuration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Structured, revision-bound Case Configuration authoring contract. */
public final class ConfigurationAuthoringDtos {
    private ConfigurationAuthoringDtos() { }
    public record NumberingScheme(String prefix, LocalDate effectiveFrom, LocalDate effectiveTo) { }
    public record Content(String code, String name, String description, String workflowDefinitionKey,
                          NumberingScheme numberingScheme, List<String> payloadFields) { }
    public record OpenRequest(@NotBlank @Size(max=40) String resourceKey, Content content) { }
    public record SaveRequest(@Positive long revision, @NotNull Content content) { }
    public record RevisionRequest(@Positive long revision) { }
    public record Command(@Positive long revision, @Size(max=500) String note) { }
    public record RestartRequest(@Positive long revision, @PositiveOrZero int publishedVersion) { }
    public record PublishRequest(@Positive long revision, @NotBlank @Size(max=64) String contentSha256,
                                 @PositiveOrZero int baseVersion, @NotBlank @Size(max=500) String note) { }
    public record Summary(UUID id, String resourceKey, String owner, long revision, int baseVersion,
                          String state, String note, Instant updatedAt, Integer publishedVersion,
                          int latestPublishedVersion, boolean staleBase) { }
    public record Snapshot(Summary draft, Content content, String contentSha256, int latestPublishedVersion,
                           List<String> contributors, boolean canPublish, boolean staleBase) { }
    public record RevisionSummary(UUID id, long revision, int baseVersion, String state, String note,
                                  String action, String actor, Instant occurredAt, String contentSha256) { }
    public record Page<T>(List<T> items, int page, int size, long totalElements, int totalPages) { }
    public record Validation(boolean valid, List<String> errors) { }
}
