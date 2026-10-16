package com.campusflow.team;

import com.campusflow.domain.enumeration.MembershipRequestKind;
import com.campusflow.domain.enumeration.MembershipRequestStatus;
import com.campusflow.domain.enumeration.TeamRole;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

record TeamDraft(@NotBlank @Size(max = 200) String name, @NotBlank @Size(max = 10000) String description) {}
record TeamUpdateRequest(@NotBlank @Size(max = 200) String name, @NotBlank @Size(max = 10000) String description,
                         @PositiveOrZero long expectedVersion) {}
record TeamDTO(Long id, String name, String description,
               @JsonInclude(JsonInclude.Include.NON_NULL) Long leaderId, int memberCount, Long version,
               Instant createdAt, @JsonInclude(JsonInclude.Include.NON_NULL) Instant closedAt) {}
record UserSummaryDTO(Long id, String firstName, String lastName) {}
record TeamMemberDTO(Long id, Long teamId, UserSummaryDTO user, TeamRole role, Instant joinedAt, Long version) {}
record PageTeamCardDTO(List<TeamCardDTO> content, int page, int size, long totalElements, int totalPages) {}
enum TeamActivity { ACTIVE, COMPLETED }
record InviteRequest(@NotNull @Positive Long userId) {}
enum RequestDecision { ACCEPT, REJECT }
record MembershipDecisionRequest(@NotNull RequestDecision decision, @PositiveOrZero long expectedVersion) {}
record MembershipRequestDTO(Long id, Long teamId, UserSummaryDTO student, UserSummaryDTO initiator,
                            MembershipRequestKind kind, MembershipRequestStatus status, Instant createdAt,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Instant decidedAt, Long version) {}
