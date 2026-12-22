package com.eternivity.taskreminder.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ListDto {

    private ListDto() {}

    public static final int MAX_NAME = 60;

    public record ListRequest(@NotBlank @Size(max = MAX_NAME) String name) {}

    public record JoinRequest(@NotBlank @Size(max = 100) String token) {}

    public record MemberView(String userId, String name, boolean owner) {}

    /** role: OWNER or MEMBER, for the user asking. inviteActive: whether a link currently lets people join. */
    public record ListView(UUID id, String name, String ownerId, String role, List<MemberView> members,
                           boolean inviteActive, Instant inviteExpiresAt) {}

    /** The link's secret. It is shown once; the server keeps only its hash. */
    public record InviteView(String token, Instant expiresAt) {}
}
