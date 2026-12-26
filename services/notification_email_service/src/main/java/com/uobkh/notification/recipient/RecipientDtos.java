package com.uobkh.notification.recipient;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class RecipientDtos {
    private RecipientDtos() { }

    public record Recipient(
            @NotBlank @Email @Size(max = 320) String email,
            @Size(max = 200) String name
    ) { }

    public record ReplaceRecipientGroupRequest(
            @Size(max = 500) String description,
            @NotNull @Size(max = 500) List<@Valid Recipient> members
    ) { }

    public record RecipientGroupResponse(
            String key,
            String description,
            List<Recipient> members,
            String updatedBy,
            Instant updatedAt
    ) { }
}
