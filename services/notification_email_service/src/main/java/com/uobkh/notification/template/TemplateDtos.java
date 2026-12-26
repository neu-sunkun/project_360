package com.uobkh.notification.template;

import com.uobkh.notification.common.Channel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;

public final class TemplateDtos {
    private TemplateDtos() { }

    public record CreateTemplateVersionRequest(
            @Size(max = 500) String description,
            @NotBlank @Size(max = 1000) String subject,
            @NotBlank @Size(max = 100_000) String textBody,
            @Size(max = 200_000) String htmlBody
    ) { }

    public record TemplateVersionResponse(
            String key,
            int version,
            Channel channel,
            String description,
            String subject,
            String textBody,
            String htmlBody,
            String createdBy,
            Instant createdAt
    ) { }

    public record TemplateSummaryResponse(String key, int latestVersion, String description, Instant updatedAt) { }

    public record TemplateAuthoringSummaryResponse(String key, int latestVersion, String description, Instant updatedAt,
                                                   boolean hasDraft) { }

    public record SaveDraftRequest(
            @NotNull @PositiveOrZero Long lockVersion,
            @Positive Integer baseVersion,
            @Size(max = 500) String description,
            @NotNull @Size(max = 1000) String subject,
            @NotNull @Size(max = 100_000) String textBody,
            @Size(max = 200_000) String htmlBody
    ) { }

    public record PublishDraftRequest(@NotNull @Positive Long lockVersion) { }

    public record TemplateDraftResponse(String key, Integer baseVersion, long lockVersion,
            String description, String subject, String textBody, String htmlBody,
            String createdBy, Instant createdAt, String updatedBy, Instant updatedAt) { }

    /** A fully rendered message for one recipient. */
    public record RenderedMessage(String subject, String textBody, String htmlBody) { }
}
