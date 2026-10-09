package com.campusflow.repository;

import com.campusflow.domain.TeamMember;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeamMemberRepository extends JpaRepository<TeamMember, Long> {
    java.util.Optional<TeamMember> findFirstByTeamIdAndUserIdAndLeftAtIsNull(Long teamId, Long userId);
}
