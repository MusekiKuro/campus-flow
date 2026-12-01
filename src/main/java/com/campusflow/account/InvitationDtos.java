package com.campusflow.account;

import com.campusflow.domain.enumeration.GlobalRole;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

/** Invitation API contract; the one-time link exists only in the create/resend responses. */
final class InvitationDtos {

    private InvitationDtos() {}
}

record InvitationCreateRequest(
    @NotBlank @Email @Size(max = 254) String email,
    @NotNull GlobalRole role,
    @NotNull @Pattern(regexp = "kk|ru|en") String preferredLocale
) {}

record InvitationBatchRequest(
    @NotNull @Size(min = 1, max = 200) List<@NotNull @Size(max = 254) String> emails,
    @NotNull GlobalRole role,
    @NotNull @Pattern(regexp = "kk|ru|en") String preferredLocale
) {}

record InvitationDTO(
    long id,
    String email,
    GlobalRole role,
    String preferredLocale,
    String status,
    Instant expiresAt,
    Instant createdAt,
    Long createdByUserId,
    Instant acceptedAt,
    Instant revokedAt,
    long version
) {}

record InvitationIssuedDTO(InvitationDTO invitation, String inviteUrl, boolean emailSent) {
    @Override
    public String toString() {
        return "InvitationIssuedDTO[invitation=" + invitation + ", inviteUrl=<redacted>]";
    }
}

record InvitationBatchItemDTO(String email, boolean created, String reason, InvitationIssuedDTO issued) {}

record InvitationBatchResult(List<InvitationBatchItemDTO> items, int created, int rejected) {}

record InvitationPreviewDTO(String email, GlobalRole role, String preferredLocale) {}

record PageInvitationDTO(List<InvitationDTO> content, int page, int size, long totalElements, int totalPages) {}
